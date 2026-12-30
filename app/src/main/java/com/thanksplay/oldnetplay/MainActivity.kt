package com.thanksplay.oldnetplay

import android.Manifest
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager

import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.ValueCallback
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.xwalk.core.XWalkActivity
import org.xwalk.core.XWalkDownloadListener
import org.xwalk.core.XWalkPreferences
import org.xwalk.core.XWalkResourceClient
import org.xwalk.core.XWalkUIClient
import org.xwalk.core.XWalkView
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.KeyManagementException
import java.security.NoSuchAlgorithmException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

class MainActivity : XWalkActivity() {

    private lateinit var xWalkView: XWalkView
    private lateinit var urlInput: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var btnBack: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnRefresh: ImageButton
    private lateinit var btnGo: ImageButton
    private lateinit var btnMenuTop: ImageButton
    private lateinit var btnMenu: ImageButton
    private lateinit var btnDownloads: ImageButton
    private lateinit var btnHistory: ImageButton
    private lateinit var btnTabs: ImageButton
    private lateinit var tabsCount: TextView
    private lateinit var webContainer: FrameLayout
    private lateinit var snapshotPreview: android.widget.ImageView
    private lateinit var pullToRefreshLayout: PullToRefreshLayout
    private lateinit var sharedPrefs: android.content.SharedPreferences
    private lateinit var requestInterceptor: RequestInterceptor

    private val homeUrl = "file:///android_asset/homepage.html"
    private val storagePermissionRequestCode = 100
    private val historyList = mutableListOf<HistoryItem>()
    private val downloadList = mutableListOf<DownloadItem>()
    private val bookmarkList = mutableListOf<BookmarkItem>()
    private val tabsList = mutableListOf<TabItem>()
    private var currentTabIndex = 0
    private var currentUrl: String? = null
    private var pageLoadStartTime = 0L
    private var slowLoadPromptShown = false
    private val loadTimeoutHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var loadTimeoutRunnable: Runnable? = null
    private val LOAD_TIMEOUT = 30000L
    private var isLoadingTab = false
    
    private var downloadDialog: AlertDialog? = null
    private var downloadCancelled = false
    private var currentDownloadCall: Call? = null
    
    private val unsupportedDomains = listOf<String>()

    data class HistoryItem(val title: String, val url: String)
    data class DownloadItem(val fileName: String, val url: String, val timestamp: Long)
    data class BookmarkItem(var title: String, var url: String)
    data class TabItem(
        var title: String, 
        var url: String,
        val id: String = BitmapCache.generateTabId(),
        var initialUrl: String = "",
        var redirectChain: MutableList<String> = mutableListOf(),
        var lastAccessTime: Long = System.currentTimeMillis(),
        @Transient var xWalkView: org.xwalk.core.XWalkView? = null,
        var navHistory: MutableList<String> = mutableListOf(),
        var navHistoryIndex: Int = -1,
        var isMainPageLoaded: Boolean = false,
        var mainPageLoadTime: Long = 0L,
        var bingReloadCount: Int = 0
    )

    private var multiTabMode: Boolean = false
    private val activeTabs = mutableMapOf<String, org.xwalk.core.XWalkView>()
    private var maxActiveTabs = 3

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        
        BitmapCache.init(applicationContext)
        
        sharedPrefs = getSharedPreferences("OldNetPlaySettings", Context.MODE_PRIVATE)
        
        // 优化说明：强制重置为手机版UA以避免旧缓存问题
        // 如果之前保存了desktop_ua=true，现在强制设为false
        // 用户仍可通过菜单手动切换到电脑版
        val oldDesktopUa = sharedPrefs.getBoolean("desktop_ua", false)
        if (oldDesktopUa) {
            android.util.Log.w("OldNetPlay", "检测到旧的桌面版UA设置，强制重置为手机版")
            sharedPrefs.edit().putBoolean("desktop_ua", false).apply()
        }
        android.util.Log.d("OldNetPlay", "启动时UA设置: desktop_ua=${sharedPrefs.getBoolean("desktop_ua", false)}")

        initMultiTabMode()
        
        optimizeForOldDevices()
        
        initViews()
        setupListeners()
        checkPermissions()
        
        Thread { 
            loadHistory()
            loadBookmarks()
        }.start()
    }
    
    private fun initMultiTabMode() {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val memoryInfo = android.app.ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val totalMemMB = memoryInfo.totalMem / (1024 * 1024)
        
        if (totalMemMB >= 1536) {
            maxActiveTabs = 5
        } else if (totalMemMB >= 1024) {
            maxActiveTabs = 3
        } else {
            maxActiveTabs = 2
        }
        
        multiTabMode = sharedPrefs.getBoolean("multi_tab_mode", false)
        
        android.util.Log.d("OldNetPlay", "设备内存: ${totalMemMB}MB, 多标签页模式: ${if (multiTabMode) "开启" else "关闭"}")
    }

    override fun onXWalkReady() {
        loadPolyfillScript()
        disableX509Validation()
        initXWalkView()
        registerDownloadCompleteReceiver()
        startMemoryMonitor()
        
        loadTabs()
        
        if (!sharedPrefs.getBoolean("hide_dev_warning", false)) {
            showDevWarningDialog()
        }
        
        val intentData = intent
        val hasSavedTabs = tabsList.isNotEmpty() && currentTabIndex in 0 until tabsList.size
        
        val initialUrl = when {
            intentData != null && Intent.ACTION_VIEW == intentData.action && intentData.data != null -> {
                intentData.data.toString()
            }
            hasSavedTabs -> {
                val tabUrl = tabsList[currentTabIndex].url
                if (!tabUrl.isNullOrEmpty() && tabUrl != "about:blank" && tabUrl != "file:///android_asset/unsupported_page.html") {
                    tabUrl
                } else {
                    homeUrl
                }
            }
            else -> homeUrl
        }
        
        xWalkView.loadUrl(initialUrl)
        
        xWalkView.postDelayed({
            injectPolyfills()
        }, 100)
    }
    
    private fun showDevWarningDialog() {
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(50, 30, 50, 10)
        }
        
        val messageText = android.widget.TextView(this).apply {
            text = "当前浏览器为开发测试版本，仍存在一些未解决的问题和 Bug。\n\n由于 Bilibili 功能大家急于尝试，故提前发布此版本供测试使用。\n\n如有问题请反馈，感谢您的理解与支持！"
            textSize = 14f
            setPadding(0, 0, 0, 30)
        }
        layout.addView(messageText)
        
        val warningText = android.widget.TextView(this).apply {
            text = "⚠️ 安全警告：如果是从\"去咖啡店整点猫条\"和 thanksplay 之外的方式获取此软件，请立即退款！\n\n非官方渠道软件可能存在病毒、信息泄露等安全风险！"
            textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#FF0000"))
            setPadding(20, 15, 20, 15)
            gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        layout.addView(warningText)
        
        val checkBox = android.widget.CheckBox(this).apply {
            text = "不再显示此提示"
            setPadding(0, 20, 0, 0)
        }
        layout.addView(checkBox)
        
        AlertDialog.Builder(this)
            .setTitle("⚠️ 开发测试版提示")
            .setView(layout)
            .setPositiveButton("我知道了") { _, _ ->
                if (checkBox.isChecked) {
                    sharedPrefs.edit().putBoolean("hide_dev_warning", true).apply()
                }
            }
            .setCancelable(false)
            .show()
    }
    
    private fun disableX509Validation() {
        try {
            val x509UtilClass = Class.forName("org.chromium.net.X509Util")
            
            try {
                val setDisableMethod = x509UtilClass.getDeclaredMethod("setDisableNativeCodeForTest", Boolean::class.java)
                setDisableMethod.isAccessible = true
                setDisableMethod.invoke(null, true)
                android.util.Log.d("OldNetPlay", "已禁用X509Util原生代码验证")
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "setDisableNativeCodeForTest方法调用失败: ${e.message}")
            }
            
            try {
                val disableField = x509UtilClass.getDeclaredField("sDisableNativeCodeForTest")
                disableField.isAccessible = true
                disableField.set(null, true)
                android.util.Log.d("OldNetPlay", "已设置sDisableNativeCodeForTest字段为true")
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "设置sDisableNativeCodeForTest字段失败: ${e.message}")
            }
            
            try {
                val clearMethod = x509UtilClass.getDeclaredMethod("clearNativeReference")
                clearMethod.isAccessible = true
                clearMethod.invoke(null)
                android.util.Log.d("OldNetPlay", "已清除X509Util原生引用")
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "clearNativeReference方法调用失败: ${e.message}")
            }
            
            try {
                val trustManagerField = x509UtilClass.getDeclaredField("sDefaultTrustManager")
                trustManagerField.isAccessible = true
                
                val trustAllCerts = object : javax.net.ssl.X509TrustManager {
                    override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                }
                
                trustManagerField.set(null, trustAllCerts)
                android.util.Log.d("OldNetPlay", "已替换TrustManager为信任所有证书")
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "替换TrustManager失败: ${e.message}")
            }
            
            try {
                val sTrustManagerField = x509UtilClass.getDeclaredField("sTrustManager")
                sTrustManagerField.isAccessible = true
                
                val trustAllCerts = object : javax.net.ssl.X509TrustManager {
                    override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                }
                
                sTrustManagerField.set(null, trustAllCerts)
                android.util.Log.d("OldNetPlay", "已替换sTrustManager为信任所有证书")
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "替换sTrustManager失败: ${e.message}")
            }
            
        } catch (e: ClassNotFoundException) {
            android.util.Log.e("OldNetPlay", "X509Util类未找到")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "禁用X509验证失败: ${e.message}")
            e.printStackTrace()
        }
    }

    private var snapshotRetryCount = 0
    private val MAX_SNAPSHOT_RETRY = 3
    private var pendingSnapshotTabId: String? = null

    private fun saveCurrentPageSnapshot() {
        if (!::xWalkView.isInitialized) return
        
        val currentTab = if (currentTabIndex in 0 until tabsList.size) tabsList[currentTabIndex] else null
        if (currentTab == null || currentTab.url.isEmpty() || currentTab.url.startsWith("file://")) return
        
        currentTab.lastAccessTime = System.currentTimeMillis()
        snapshotRetryCount = 0
        pendingSnapshotTabId = currentTab.id
        scheduleSnapshot(500)
        
        android.util.Log.d("OldNetPlay", "计划捕获快照: ${currentTab.url}, tabId: ${currentTab.id}")
    }
    
    private fun captureCurrentPageSnapshotImmediately() {
        if (!::xWalkView.isInitialized) {
            android.util.Log.w("OldNetPlay", "xWalkView 未初始化，跳过快照捕获")
            return
        }
        
        val currentTab = if (currentTabIndex in 0 until tabsList.size) tabsList[currentTabIndex] else null
        if (currentTab == null || currentTab.url.isEmpty() || currentTab.url.startsWith("file://")) {
            android.util.Log.w("OldNetPlay", "当前标签页无效或为主页，跳过快照捕获")
            return
        }
        
        currentTab.lastAccessTime = System.currentTimeMillis()
        snapshotRetryCount = 0
        pendingSnapshotTabId = currentTab.id
        
        android.util.Log.d("OldNetPlay", "立即捕获快照: ${currentTab.url}, tabId: ${currentTab.id}, xWalkView.visibility=${xWalkView.visibility}")
        captureWithRetry()
    }

    private fun scheduleSnapshot(delayMs: Long) {
        xWalkView.postDelayed({ captureWithRetry() }, delayMs)
    }

    private fun captureWithRetry() {
        val targetTabId = pendingSnapshotTabId ?: return
        val tab = tabsList.find { it.id == targetTabId } ?: return

        try {
            android.util.Log.d("OldNetPlay", "开始捕获快照: ${tab.id}, URL: ${tab.url}")
            
            val callback = object : org.xwalk.core.XWalkGetBitmapCallback() {
                override fun onFinishGetBitmap(bitmap: android.graphics.Bitmap?, response: Int) {
                    android.util.Log.d("OldNetPlay", "快照捕获回调: response=$response, bitmap=${if (bitmap != null) "${bitmap.width}x${bitmap.height}" else "null"}")
                    
                    when (response) {
                        0 -> {
                            if (bitmap != null) {
                                Thread {
                                    try {
                                        val thumbnailWidth = 200
                                        val thumbnailHeight = (bitmap.height * thumbnailWidth / bitmap.width.toFloat()).toInt()
                                        val thumbnail = android.graphics.Bitmap.createScaledBitmap(bitmap, thumbnailWidth, thumbnailHeight, true)

                                        BitmapCache.addBitmapToCache(tab.id, thumbnail, saveToDisk = true)

                                        runOnUiThread {
                                            tabGridAdapter?.notifyDataSetChanged()
                                        }

                                        android.util.Log.d("OldNetPlay", "快照已保存: ${tab.id}, size: ${thumbnail.width}x${thumbnail.height}")
                                    } catch (e: Exception) {
                                        android.util.Log.e("OldNetPlay", "创建缩略图失败: ${e.message}")
                                    }
                                }.start()
                            } else {
                                android.util.Log.e("OldNetPlay", "快照捕获失败: bitmap为null")
                            }
                        }
                        1 -> {
                            if (snapshotRetryCount < MAX_SNAPSHOT_RETRY) {
                                snapshotRetryCount++
                                val delay = 1000L * snapshotRetryCount
                                android.util.Log.w("OldNetPlay", "快照捕获暂时失败，${delay}ms后重试 (第${snapshotRetryCount}次)")
                                scheduleSnapshot(delay)
                            } else {
                                android.util.Log.e("OldNetPlay", "快照捕获重试次数已达上限")
                            }
                        }
                        2 -> {
                            android.util.Log.e("OldNetPlay", "快照捕获致命错误")
                        }
                        else -> {
                            android.util.Log.w("OldNetPlay", "快照捕获未知响应: $response")
                        }
                    }
                }
            }
            xWalkView.captureBitmapAsync(callback)
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "captureBitmapAsync 失败: ${e.message}")
        }
    }

    private fun optimizeForOldDevices() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                XWalkPreferences.setValue(XWalkPreferences.REMOTE_DEBUGGING, false)
            }
            XWalkPreferences.setValue(XWalkPreferences.ANIMATABLE_XWALK_VIEW, false)
            XWalkPreferences.setValue(XWalkPreferences.ENABLE_JAVASCRIPT, true)
            XWalkPreferences.setValue(XWalkPreferences.ALLOW_UNIVERSAL_ACCESS_FROM_FILE, true)
            XWalkPreferences.setValue(XWalkPreferences.JAVASCRIPT_CAN_OPEN_WINDOW, false)
            XWalkPreferences.setValue(XWalkPreferences.SUPPORT_MULTIPLE_WINDOWS, false)
            
            XWalkPreferences.setValue(XWalkPreferences.PROFILE_NAME, "oldnetplay")
            
            // 终极狠货：通过Chromium CommandLine反射注入启动参数
            // XWalkPreferences会校验key合法性，非法key直接崩溃(已踩过ignore-gpu-blacklist的坑)
            // CommandLine是Chromium C++层的启动参数解析器，绕过了Java层校验
            injectChromiumCommandLineFlags()
            
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
                XWalkPreferences.setValue(XWalkPreferences.ENABLE_EXTENSIONS, false)
            }
            
            checkMemoryAndOptimize()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
    
    // 优化说明：通过反射向Chromium CommandLine注入底层启动参数
    // 这些参数等同于Chrome浏览器的命令行flag，比XWalkPreferences更底层
    // 1. --disable-web-security: 关闭同源策略，放行r.bing.com等跨域请求
    //    解决CORS阻止移动端核心JS加载的问题
    // 2. --ignore-certificate-errors: C++层无视证书验证
    //    比onReceivedSslError更底层，解决子资源(AJAX)SSL握手失败
    private fun injectChromiumCommandLineFlags() {
        try {
            val clazz = Class.forName("org.chromium.base.CommandLine")
            
            // 获取 CommandLine 实例（可能已经初始化）
            val getInstanceMethod = clazz.getDeclaredMethod("getInstance")
            getInstanceMethod.isAccessible = true
            val instance = getInstanceMethod.invoke(null)
            
            if (instance != null) {
                val appendSwitchMethod = clazz.getDeclaredMethod("appendSwitch", String::class.java)
                appendSwitchMethod.isAccessible = true
                
                // 关闭同源策略检查——解决CORS跨域封锁
                try {
                    appendSwitchMethod.invoke(instance, "disable-web-security")
                    android.util.Log.d("OldNetPlay", "已注入--disable-web-security")
                } catch (e: Exception) {
                    android.util.Log.w("OldNetPlay", "注入disable-web-security失败: ${e.message}")
                }
                
                // 忽略证书错误——解决X509Util底层SSL拦截
                try {
                    appendSwitchMethod.invoke(instance, "ignore-certificate-errors")
                    android.util.Log.d("OldNetPlay", "已注入--ignore-certificate-errors")
                } catch (e: Exception) {
                    android.util.Log.w("OldNetPlay", "注入ignore-certificate-errors失败: ${e.message}")
                }
            } else {
                android.util.Log.w("OldNetPlay", "CommandLine实例为null")
            }
        } catch (e: Exception) {
            android.util.Log.w("OldNetPlay", "CommandLine反射失败: ${e.message}")
        }
    }
    
    private var isLowMemoryMode = false
    
    private fun checkMemoryAndOptimize() {
        try {
            val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val memoryInfo = android.app.ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            
            val availableMB = memoryInfo.availMem / (1024 * 1024)
            val totalMB = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                memoryInfo.totalMem / (1024 * 1024)
            } else {
                Runtime.getRuntime().maxMemory() / (1024 * 1024)
            }
            
            android.util.Log.d("OldNetPlay", "内存状态: 可用=${availableMB}MB, 总计=${totalMB}MB, 低内存=${memoryInfo.lowMemory}")
            
            isLowMemoryMode = availableMB < 100 || memoryInfo.lowMemory
            
            if (isLowMemoryMode) {
                android.util.Log.w("OldNetPlay", "低内存模式已启用")
                sharedPrefs.edit().putBoolean("low_memory_mode", true).apply()
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "检测内存失败: ${e.message}")
        }
    }

    private var memoryCheckHandler: android.os.Handler? = null
    private val MEMORY_CHECK_INTERVAL = 5 * 60 * 1000L
    private var lastAutoRecoveryTime = 0L

    // 后台自动销毁相关
    private var backgroundKillHandler: android.os.Handler? = null
    private var backgroundKillRunnable: Runnable? = null
    private val BACKGROUND_KILL_DELAY = 10 * 60 * 1000L // 10分钟后自动销毁全部
    private var isInBackground = false

    private fun startMemoryMonitor() {
        memoryCheckHandler = android.os.Handler(android.os.Looper.getMainLooper())
        memoryCheckHandler?.postDelayed(object : Runnable {
            override fun run() {
                try {
                    val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                    val memoryInfo = android.app.ActivityManager.MemoryInfo()
                    activityManager.getMemoryInfo(memoryInfo)
                    val availMB = memoryInfo.availMem / (1024 * 1024)
                    val runtime = Runtime.getRuntime()
                    val usedMB = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)

                    android.util.Log.d("OldNetPlay", "内存监控: 可用=${availMB}MB, Java堆=${usedMB}MB, 低内存=${memoryInfo.lowMemory}")

                    if (memoryInfo.lowMemory || availMB < 30) {
                        val now = System.currentTimeMillis()
                        if (now - lastAutoRecoveryTime > 60000) {
                            lastAutoRecoveryTime = now
                            performMemoryRecovery(availMB)
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("OldNetPlay", "内存监控失败: ${e.message}")
                }
                memoryCheckHandler?.postDelayed(this, MEMORY_CHECK_INTERVAL)
            }
        }, MEMORY_CHECK_INTERVAL)
    }

    private fun performMemoryRecovery(availMB: Long) {
        android.util.Log.w("OldNetPlay", "执行自动内存恢复, 可用=${availMB}MB")
        BitmapCache.evictAll()
        requestInterceptor.clearCache()
        if (multiTabMode && activeTabs.size > 1) {
            evictLRUTab()
        }
        downloadDialog?.dismiss()
        System.gc()
        android.util.Log.d("OldNetPlay", "内存恢复完成")
    }

    // 检查当前是否连接了WiFi
    private fun isWifiConnected(): Boolean {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val network = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                return caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            } else {
                @Suppress("DEPRECATION")
                val info = cm.activeNetworkInfo
                @Suppress("DEPRECATION")
                return info != null && info.isConnected && info.type == android.net.ConnectivityManager.TYPE_WIFI
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "检测WiFi失败: ${e.message}")
            return false
        }
    }

    // 停止所有XWalkView后台活动，销毁标签页，主视图暂停并清空
    private fun destroyAllWebViews() {
        android.util.Log.w("OldNetPlay", "后台超时，关闭应用")
        // 清理所有标签页和缓存
        cleanupAllTabViews()
        if (::xWalkView.isInitialized) {
            try {
                xWalkView.pauseTimers()
                xWalkView.onHide()
                xWalkView.clearCache(true)
            } catch (e: Exception) {
                android.util.Log.e("OldNetPlay", "停止主XWalkView失败: ${e.message}")
            }
        }
        BitmapCache.evictAll()
        if (::requestInterceptor.isInitialized) requestInterceptor.clearCache()
        // 清空保存的标签页，下次启动只打开欢迎页
        try {
            sharedPrefs.edit()
                .putString("saved_tabs", null)
                .putString("tabs_json", null)
                .putInt("current_tab_index", 0)
                .apply()
        } catch (e: Exception) { }
        System.gc()
        // 关闭整个Activity
        finish()
    }

    // 启动后台自动销毁定时器
    private fun startBackgroundKillTimer() {
        stopBackgroundKillTimer()
        isInBackground = true
        backgroundKillHandler = android.os.Handler(android.os.Looper.getMainLooper())
        backgroundKillRunnable = Runnable {
            android.util.Log.w("OldNetPlay", "后台已达10分钟，自动销毁全部")
            destroyAllWebViews()
        }
        // 先检查WiFi，无WiFi则立即销毁
        if (!isWifiConnected()) {
            android.util.Log.w("OldNetPlay", "无WiFi连接，立即销毁全部后台活动")
            destroyAllWebViews()
            // 仍然设置定时器，防止后续连接WiFi又产生活动
        }
        backgroundKillHandler?.postDelayed(backgroundKillRunnable!!, BACKGROUND_KILL_DELAY)
        android.util.Log.d("OldNetPlay", "后台自动销毁定时器已启动，10分钟后执行")
    }

    // 停止后台自动销毁定时器
    private fun stopBackgroundKillTimer() {
        isInBackground = false
        backgroundKillRunnable?.let { backgroundKillHandler?.removeCallbacks(it) }
        backgroundKillRunnable = null
        backgroundKillHandler = null
        android.util.Log.d("OldNetPlay", "后台自动销毁定时器已取消")
    }

    private var polyfillScript: String? = null
    private var polyfillInjected = false
    
    private val criticalPolyfills = """
        (function() {
            if (window.__criticalPolyfills) return;
            window.__criticalPolyfills = true;
            
            if (!Object.getOwnPropertyDescriptors) {
                Object.getOwnPropertyDescriptors = function(obj) {
                    if (obj === null || obj === undefined) {
                        throw new TypeError('Cannot convert undefined or null to object');
                    }
                    var descriptors = {};
                    var keys = Object.keys(obj);
                    for (var i = 0; i < keys.length; i++) {
                        var key = keys[i];
                        var descriptor = Object.getOwnPropertyDescriptor(obj, key);
                        if (descriptor) {
                            descriptors[key] = descriptor;
                        }
                    }
                    return descriptors;
                };
            }
            
            if (!Element.prototype.append) {
                Element.prototype.append = function() {
                    for (var i = 0; i < arguments.length; i++) {
                        var arg = arguments[i];
                        if (typeof arg === 'string') {
                            this.appendChild(document.createTextNode(arg));
                        } else if (arg && arg.nodeType) {
                            this.appendChild(arg);
                        }
                    }
                };
            }
            
            if (!Element.prototype.prepend) {
                Element.prototype.prepend = function() {
                    var firstChild = this.firstChild;
                    for (var i = 0; i < arguments.length; i++) {
                        var arg = arguments[i];
                        var node;
                        if (typeof arg === 'string') {
                            node = document.createTextNode(arg);
                        } else if (arg && arg.nodeType) {
                            node = arg;
                        }
                        if (node) {
                            if (firstChild) {
                                this.insertBefore(node, firstChild);
                            } else {
                                this.appendChild(node);
                            }
                        }
                    }
                };
            }
            
            if (!Element.prototype.remove) {
                Element.prototype.remove = function() {
                    if (this.parentNode) {
                        this.parentNode.removeChild(this);
                    }
                };
            }
        })();
    """.trimIndent()
    
    private fun loadPolyfillScript() {
        try {
            polyfillScript = assets.open("polyfill.js").bufferedReader().use { it.readText() }
            android.util.Log.d("OldNetPlay", "Polyfill脚本已加载，长度: ${polyfillScript?.length}")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "加载Polyfill脚本失败: ${e.message}")
        }
    }
    
    private fun injectPolyfills() {
        if (!::xWalkView.isInitialized) return
        
        try {
            xWalkView.evaluateJavascript("""
                (function() {
                    if (window.__polyfillInjected) return;
                    window.__polyfillInjected = true;
                    
                    $criticalPolyfills
                    
                    ${polyfillScript ?: ""}
                })();
            """.trimIndent()) { result ->
                android.util.Log.d("OldNetPlay", "Polyfills注入完成")
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入Polyfills失败: ${e.message}")
        }
    }
    
    private fun injectCriticalPolyfillsSync() {
        if (!::xWalkView.isInitialized) return
        
        try {
            xWalkView.loadUrl("javascript:$criticalPolyfills")
            android.util.Log.d("OldNetPlay", "关键Polyfills已同步注入")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "同步注入Polyfills失败: ${e.message}")
        }
    }
    
    // 优化说明：性能优化只禁用CSS动画/过渡，不影响JS执行
    // 添加__perfOptimized防护标记防止重复注入
    private fun injectPerformanceOptimizations() {
        if (!::xWalkView.isInitialized) return
        
        try {
            val script = """
                (function() {
                    if (window.__perfOptimized) return;
                    window.__perfOptimized = true;
                    
                    try {
                        var style = document.createElement('style');
                        style.textContent = '[style*="animation"], [style*="transition"], [class*="animated"], [class*="animate"] { animation: none !important; transition: none !important; }';
                        var head = document.head || document.getElementsByTagName('head')[0];
                        if (head) {
                            head.appendChild(style);
                        }
                    } catch(e) {}
                    
                    console.log('OldNetPlay: 性能优化已应用');
                })();
            """.trimIndent()
            
            xWalkView.evaluateJavascript(script, null)
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入性能优化失败: ${e.message}")
        }
    }
    
    private fun injectBlockAutoFocus() {
        if (!::xWalkView.isInitialized) return
        
        try {
            val script = """
                (function() {
                    if (window.__blockAutoFocus) return;
                    window.__blockAutoFocus = true;
                    
                    try {
                        var inputs = document.querySelectorAll('input, textarea');
                        for (var i = 0; i < inputs.length; i++) {
                            inputs[i].blur();
                            inputs[i].removeAttribute('autofocus');
                        }
                        
                        document.activeElement.blur();
                        
                        var observer = new MutationObserver(function(mutations) {
                            mutations.forEach(function(mutation) {
                                if (mutation.type === 'childList') {
                                    mutation.addedNodes.forEach(function(node) {
                                        if (node.tagName === 'INPUT' || node.tagName === 'TEXTAREA') {
                                            node.removeAttribute('autofocus');
                                        }
                                    });
                                }
                            });
                        });
                        observer.observe(document.body, { childList: true, subtree: true });
                        
                        console.log('OldNetPlay: 已阻止自动聚焦');
                    } catch(e) {}
                })();
            """.trimIndent()
            
            xWalkView.evaluateJavascript(script, null)
            
            runOnUiThread {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(xWalkView.windowToken, 0)
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入阻止自动聚焦失败: ${e.message}")
        }
    }
    
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // Bing 操作拦截器（进度条100%时注入）
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 在页面加载完成后，拦截Bing的所有可能导致刷新的操作
    // Debug并拒绝所有可能导致无限刷新的操作
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    private fun injectBingOperationBlocker() {
        if (!::xWalkView.isInitialized) return
        
        val script = """
            (function() {
                if (window.__bingOperationBlocker) return;
                window.__bingOperationBlocker = true;
                
                console.log('OldNetPlay[Bing]: 开始拦截所有可能导致刷新的操作');
                
                // 记录当前URL
                var currentUrl = window.location.href;
                
                // 辅助函数：检查是否为原地刷新
                function isSelfRefresh(url) {
                    try {
                        var target = (url || '').toString();
                        if (!target) return false;
                        var cleanTarget = target.split('#')[0].split('?')[0];
                        var cleanCurrent = window.location.href.split('#')[0].split('?')[0];
                        console.log('OldNetPlay[Bing]: 检查URL - target=' + cleanTarget + ', current=' + cleanCurrent);
                        return cleanTarget === cleanCurrent;
                    } catch(e) {
                        console.log('OldNetPlay[Bing]: isSelfRefresh检查出错: ' + e.message);
                        return false;
                    }
                }
                
                // 1. 拦截 location.reload
                var originalReload = window.location.reload;
                window.location.reload = function(forced) {
                    console.log('OldNetPlay[Bing]: 拒绝 location.reload(' + forced + ')');
                    return;
                };
                console.log('OldNetPlay[Bing]: 已拦截 location.reload');
                
                // 2. 拦截 location.replace
                var originalReplace = window.location.replace.bind(window.location);
                window.location.replace = function(url) {
                    if (isSelfRefresh(url)) {
                        console.log('OldNetPlay[Bing]: 拒绝原地 location.replace(' + url + ')');
                        return;
                    }
                    console.log('OldNetPlay[Bing]: 允许 location.replace(' + url + ')');
                    originalReplace(url);
                };
                console.log('OldNetPlay[Bing]: 已拦截 location.replace');
                
                // 3. 拦截 location.href 赋值
                try {
                    Object.defineProperty(window.location, 'href', {
                        get: function() { return currentUrl; },
                        set: function(url) {
                            if (isSelfRefresh(url)) {
                                console.log('OldNetPlay[Bing]: 拒绝原地 location.href=' + url);
                                return currentUrl;
                            }
                            console.log('OldNetPlay[Bing]: 允许 location.href=' + url);
                            originalReplace(url);
                            return url;
                        }
                    });
                    console.log('OldNetPlay[Bing]: 已拦截 location.href');
                } catch(e) {
                    console.log('OldNetPlay[Bing]: 无法拦截 location.href: ' + e.message);
                }
                
                // 4. 拦截 location.assign
                if (window.location.assign) {
                    var originalAssign = window.location.assign.bind(window.location);
                    window.location.assign = function(url) {
                        if (isSelfRefresh(url)) {
                            console.log('OldNetPlay[Bing]: 拒绝原地 location.assign(' + url + ')');
                            return;
                        }
                        console.log('OldNetPlay[Bing]: 允许 location.assign(' + url + ')');
                        originalAssign(url);
                    };
                    console.log('OldNetPlay[Bing]: 已拦截 location.assign');
                }
                
                // 5. 拦截 history.go
                var originalGo = window.history.go.bind(window.history);
                window.history.go = function(delta) {
                    if (delta === 0 || delta === undefined || delta === null) {
                        console.log('OldNetPlay[Bing]: 拒绝 history.go(' + delta + ')');
                        return;
                    }
                    console.log('OldNetPlay[Bing]: 允许 history.go(' + delta + ')');
                    originalGo(delta);
                };
                console.log('OldNetPlay[Bing]: 已拦截 history.go');
                
                // 6. 拦截 history.back 和 history.forward 的组合
                var backCalled = false;
                var originalBack = window.history.back.bind(window.history);
                var originalForward = window.history.forward.bind(window.history);
                
                window.history.back = function() {
                    backCalled = true;
                    setTimeout(function() { backCalled = false; }, 100);
                    originalBack();
                };
                
                window.history.forward = function() {
                    if (backCalled) {
                        console.log('OldNetPlay[Bing]: 拒绝 back+forward 组合刷新');
                        backCalled = false;
                        return;
                    }
                    originalForward();
                };
                console.log('OldNetPlay[Bing]: 已拦截 history.back/forward');
                
                // 7. 移除所有 meta refresh 标签
                try {
                    var metaRefresh = document.querySelectorAll('meta[http-equiv="refresh"]');
                    metaRefresh.forEach(function(tag) {
                        console.log('OldNetPlay[Bing]: 移除 meta refresh 标签');
                        tag.remove();
                    });
                } catch(e) {}
                
                // 8. 监控后续添加的 meta refresh
                try {
                    var observer = new MutationObserver(function(mutations) {
                        mutations.forEach(function(mutation) {
                            mutation.addedNodes.forEach(function(node) {
                                if (node.tagName === 'META' && node.getAttribute('http-equiv') === 'refresh') {
                                    console.log('OldNetPlay[Bing]: 移除动态添加的 meta refresh');
                                    node.remove();
                                }
                            });
                        });
                    });
                    observer.observe(document.head || document.documentElement, { childList: true, subtree: true });
                    console.log('OldNetPlay[Bing]: 已启动 meta refresh 监控');
                } catch(e) {}
                
                // 9. 拦截 window.open（防止弹窗刷新）
                var originalOpen = window.open;
                window.open = function(url, target, features) {
                    if (url && isSelfRefresh(url)) {
                        console.log('OldNetPlay[Bing]: 拒绝 window.open(' + url + ')');
                        return null;
                    }
                    console.log('OldNetPlay[Bing]: 允许 window.open(' + url + ')');
                    return originalOpen.call(window, url, target, features);
                };
                console.log('OldNetPlay[Bing]: 已拦截 window.open');
                
                // 10. 拦截表单提交到当前URL
                try {
                    document.addEventListener('submit', function(e) {
                        var form = e.target;
                        if (form && form.action) {
                            if (isSelfRefresh(form.action)) {
                                console.log('OldNetPlay[Bing]: 拦截原地表单提交');
                                e.preventDefault();
                                e.stopPropagation();
                                return false;
                            }
                        }
                    }, true);
                    console.log('OldNetPlay[Bing]: 已拦截表单提交');
                } catch(e) {}
                
                console.log('OldNetPlay[Bing]: ★★★ 所有操作拦截器已生效 ★★★');
            })();
        """.trimIndent()
        
        try {
            xWalkView.evaluateJavascript(script, null)
            android.util.Log.w("OldNetPlay", "已注入 Bing 操作拦截器")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入操作拦截器失败: ${e.message}")
        }
    }
    
    // 优化说明：低内存模式禁用动画/过渡/video/canvas/iframe以节省资源
    // 但不禁用JS，确保页面交互功能正常
    private fun injectLowMemoryMode() {
        if (!::xWalkView.isInitialized || !isLowMemoryMode) return
        
        try {
            val script = """
                (function() {
                    if (window.__lowMemoryMode) return;
                    window.__lowMemoryMode = true;
                    
                    try {
                        var style = document.createElement('style');
                        style.textContent = '[style*="animation"], [style*="transition"], [class*="animated"], video, canvas, iframe { animation: none !important; transition: none !important; } body, p, span, div, h1, h2, h3, h4, h5, h6, input, textarea, button, a { transition: initial !important; animation: initial !important; }';
                        var head = document.head || document.getElementsByTagName('head')[0];
                        if (head) {
                            head.appendChild(style);
                        }
                    } catch(e) {}
                    
                    console.log('OldNetPlay: 低内存模式已启用');
                })();
            """.trimIndent()
            
            xWalkView.evaluateJavascript(script, null)
            android.util.Log.d("OldNetPlay", "低内存模式JS已注入")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入低内存模式失败: ${e.message}")
        }
    }

    private fun initViews() {
        urlInput = findViewById(R.id.url_input)
        progressBar = findViewById(R.id.progress_bar)
        btnBack = findViewById(R.id.btn_back)
        btnForward = findViewById(R.id.btn_forward)
        btnRefresh = findViewById(R.id.btn_refresh)
        btnGo = findViewById(R.id.btn_go)
        btnMenuTop = findViewById(R.id.btn_menu_top)
        btnMenu = findViewById(R.id.btn_menu)
        btnDownloads = findViewById(R.id.btn_downloads)
        btnHistory = findViewById(R.id.btn_history)
        btnTabs = findViewById(R.id.btn_tabs)
        tabsCount = findViewById(R.id.tabs_count)
        webContainer = findViewById(R.id.web_container)
        snapshotPreview = findViewById(R.id.snapshot_preview)
        pullToRefreshLayout = findViewById(R.id.pull_to_refresh)
        
        pullToRefreshLayout.setOnRefreshListener(object : PullToRefreshLayout.OnRefreshListener {
            override fun onRefresh() {
                if (::xWalkView.isInitialized) {
                    xWalkView.reload(XWalkView.RELOAD_NORMAL)
                } else {
                    pullToRefreshLayout.setRefreshing(false)
                }
            }
        })
        
        pullToRefreshLayout.setRefreshColorHex(getRefreshColor())
    }
    
    private fun updateProgressBarHeight(progress: Int) {
        val params = progressBar.layoutParams
        val density = resources.displayMetrics.density
        
        val heightDp = when {
            progress < 20 -> 3f
            progress in 20..80 -> 6f
            progress in 81..95 -> 4f
            else -> 3f
        }
        
        val heightPx = (heightDp * density).toInt()
        if (params.height != heightPx) {
            params.height = heightPx
            progressBar.layoutParams = params
        }
    }
    
    private fun animateProgressBarToThin() {
        val params = progressBar.layoutParams
        val density = resources.displayMetrics.density
        
        val thinHeight = (2f * density).toInt()
        params.height = thinHeight
        progressBar.layoutParams = params
        
        progressBar.postDelayed({
            progressBar.animate()
                .alpha(0f)
                .setDuration(200)
                .withEndAction {
                    progressBar.visibility = View.GONE
                    progressBar.alpha = 1f
                    progressBar.progress = 0
                    
                    val resetParams = progressBar.layoutParams
                    resetParams.height = (3f * density).toInt()
                    progressBar.layoutParams = resetParams
                }
                .start()
        }, 100)
    }

    private fun initXWalkView() {
        requestInterceptor = RequestInterceptor(this)
        
        val ua = getUserAgent()
        requestInterceptor.setUserAgent(ua)
        
        xWalkView = XWalkView(this)
        
        xWalkView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        
        xWalkView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            allowFileAccessFromFileURLs = true
            allowUniversalAccessFromFileURLs = true
            
            // useWideViewPort=true: 让<meta viewport>标签生效，手机网页靠它声明width=device-width
            // loadWithOverviewMode=true: 让页面内容缩放适应屏幕
            // 这两个必须始终为true，否则viewport宽度会硬编码为980px(桌面宽度)
            // 决定请求手机版/电脑版的是UA字符串，不是viewport设置
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            setSupportZoom(true)
            
            blockNetworkImage = isLowMemoryMode
            
            val ua = getUserAgent()
            userAgentString = ua
            android.util.Log.d("OldNetPlay", "initXWalkView: UA模式=${if (isDesktopUa()) "桌面版" else "手机版"}, User-Agent=$ua")
        }
        
        webContainer.addView(xWalkView)

        xWalkView.setResourceClient(object : XWalkResourceClient(xWalkView) {
            override fun shouldInterceptLoadRequest(view: XWalkView?, url: String?): android.webkit.WebResourceResponse? {
                android.util.Log.w("OldNetPlay", "shouldInterceptLoadRequest(String): ${url?.take(80)}")
                if (url != null && ::requestInterceptor.isInitialized) {
                    val response = requestInterceptor.shouldInterceptLoadRequest(view ?: xWalkView, url)
                    if (response != null) {
                        android.util.Log.w("OldNetPlay", "拦截成功: ${url.take(80)}")
                        return response
                    }
                }
                return super.shouldInterceptLoadRequest(view, url)
            }

            override fun shouldInterceptLoadRequest(view: XWalkView?, request: org.xwalk.core.XWalkWebResourceRequest?): org.xwalk.core.XWalkWebResourceResponse? {
                val url = request?.url?.toString()
                android.util.Log.w("OldNetPlay", "shouldInterceptLoadRequest(Request): ${url?.take(80)}")
                if (request != null && ::requestInterceptor.isInitialized) {
                    val response = requestInterceptor.shouldInterceptLoadRequest(view ?: xWalkView, request)
                    if (response != null) {
                        android.util.Log.w("OldNetPlay", "拦截成功(Request): ${url?.take(80)}")
                        return response
                    }
                }
                return super.shouldInterceptLoadRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(view: XWalkView?, url: String?): Boolean {
                if (url == null) return false
                
                // 优化说明：手机版模式下拦截Bing桌面版重定向
                // Bing内部跳转可能导向桌面版URL，在此拦截并添加移动端参数
                if (!isDesktopUa() && url.lowercase().contains("bing.com")) {
                    val lowerUrl = url.lowercase()
                    // Bing搜索页也需要确保有移动端标记
                    if (!lowerUrl.contains("form=") && !lowerUrl.contains("m=")) {
                        val mobileUrl = if (url.contains("?")) "$url&form=QBLH" else "$url?form=QBLH"
                        view?.loadUrl(mobileUrl)
                        return true
                    }
                }
                
                if (isUnsupportedUrl(url)) {
                    showUnsupportedPage(url)
                    return true
                }
                
                if (currentTabIndex in 0 until tabsList.size) {
                    val currentTab = tabsList[currentTabIndex]
                    
                    if (currentTab.isMainPageLoaded) {
                        val isInternalRedirect = url.contains("/fd/ls/lsp.aspx") ||
                                                url.contains("/fd/auth/") ||
                                                url.contains("/web/xlsc") ||
                                                url.contains("/identity/") ||
                                                url.contains("bugsnag") ||
                                                url.contains("sentry") ||
                                                url.contains("/l?IG=") ||
                                                url.contains("hm.gif") ||
                                                url.contains("h5api.")
                        
                        if (isInternalRedirect) {
                            return true
                        }
                    }
                }
                

                // 拆除injectCriticalPolyfillsSync：覆盖原生API被风控检测为环境异常
                // injectCriticalPolyfillsSync()
                // 拆除injectForceMobileViewport，避免双重Viewport注入
                return false
            }

            override fun onProgressChanged(view: XWalkView?, progressInPercent: Int) {
                try {
                    progressBar.progress = progressInPercent
                    
                    if (progressInPercent == 100) {
                        // 页面加载完成，清除 URL 拦截计数器
                        // 允许下次加载时重新拦截
                        if (::requestInterceptor.isInitialized) {
                            requestInterceptor.clearCache()
                        }
                        
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        // 进度条100%时注入Bing操作拦截器
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        // 在页面加载完成后，拦截Bing的所有可能导致刷新的操作
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        view?.url?.let { currentViewUrl ->
                            if (currentViewUrl.contains("bing.com")) {
                                injectBingOperationBlocker()
                            }
                        }
                        
                        animateProgressBarToThin()
                    } else {
                        progressBar.visibility = View.VISIBLE
                        updateProgressBarHeight(progressInPercent)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onLoadStarted(view: XWalkView?, url: String?) {
                super.onLoadStarted(view, url)
                try {
                    url?.let { startedUrl ->
                        // 过滤资源URL：图片、JS、CSS等子资源不应覆盖标签页主URL
                        // 先去掉查询参数和片段，再判断扩展名（如 image.png?width=200 也应被过滤）
                        val urlPath = try {
                            val uri = android.net.Uri.parse(startedUrl)
                            uri.path ?: startedUrl
                        } catch (e: Exception) {
                            startedUrl
                        }
                        val isResourceUrl = urlPath.endsWith(".png") ||
                                            urlPath.endsWith(".jpg") ||
                                            urlPath.endsWith(".jpeg") ||
                                            urlPath.endsWith(".gif") ||
                                            urlPath.endsWith(".webp") ||
                                            urlPath.endsWith(".svg") ||
                                            urlPath.endsWith(".ico") ||
                                            urlPath.endsWith(".bmp") ||
                                            urlPath.endsWith(".js") ||
                                            urlPath.endsWith(".css") ||
                                            urlPath.endsWith(".woff") ||
                                            urlPath.endsWith(".woff2") ||
                                            urlPath.endsWith(".ttf") ||
                                            urlPath.endsWith(".eot")
                        
                        if (currentTabIndex in 0 until tabsList.size) {
                            val currentTab = tabsList[currentTabIndex]
                            
                            if (!isLoadingTab) {
                                currentTab.bingReloadCount = 0
                                currentTab.isMainPageLoaded = false
                            }
                            
                            if (!isResourceUrl) {
                                if (currentTab.url != startedUrl && !currentTab.redirectChain.contains(startedUrl)) {
                                    currentTab.redirectChain.add(startedUrl)
                                }
                                currentTab.url = startedUrl
                            }
                        }
                        
                        if (!isResourceUrl) {
                            currentUrl = startedUrl
                            urlInput.setText(startedUrl)
                        }
                        
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        // Bing 首页加载次数检测
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        // 问题：Bing 首页会无限刷新
                        // 解决：记录主页面加载次数，从第四次开始停止加载
                        // 区分：只对主页面计数，排除JS/CSS/图片等资源请求
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        val isBingDebug = sharedPrefs.getBoolean("bing_debug", false)
                        if (startedUrl.contains("bing.com") && !startedUrl.contains("/search")) {
                            // 提取基础URL（只保留域名和路径，忽略参数）
                            val baseUrl = startedUrl.split("?")[0].split("#")[0]
                            
                            // 检查是否为主页面（排除资源文件）
                            val isMainPage = !baseUrl.contains("/rp/") && 
                                            !baseUrl.contains("/rb/") && 
                                            !baseUrl.contains("/rs/") &&
                                            !baseUrl.contains("/th") &&  // 缩略图
                                            !baseUrl.endsWith(".js") &&
                                            !baseUrl.endsWith(".css") &&
                                            !baseUrl.endsWith(".png") &&
                                            !baseUrl.endsWith(".jpg") &&
                                            !baseUrl.endsWith(".gif") &&
                                            !baseUrl.endsWith(".webp") &&
                                            !baseUrl.endsWith(".svg") &&
                                            !baseUrl.endsWith(".ico") &&
                                            !baseUrl.contains("/fd/ls/") &&
                                            !baseUrl.contains("/fd/auth/") &&
                                            !baseUrl.contains("/AS/") &&
                                            !baseUrl.contains("/hp/api/") &&
                                            !baseUrl.contains("/notifications/") &&
                                            !baseUrl.contains("/rewardsapp/") &&
                                            !baseUrl.contains("/images/") &&
                                            !baseUrl.contains("/s/hd/")
                            
                            if (isMainPage) {
                                val prefs = getSharedPreferences("bing_load_count", 0)
                                val lastBaseUrl = prefs.getString("last_base_url", "")
                                val loadCount = prefs.getInt("load_count", 0)
                                
                                // 从第二次开始锁死
                                if (lastBaseUrl == baseUrl && loadCount >= 1) {
                                    android.util.Log.w("OldNetPlay", "Bing首页重复加载第${loadCount+1}次，停止加载: $baseUrl")
                                    xWalkView.stopLoading()
                                    
                                    if (isBingDebug) {
                                        Toast.makeText(this@MainActivity, "Bing调试: 检测到第${loadCount+1}次加载，已停止", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    val newCount = if (lastBaseUrl == baseUrl) loadCount + 1 else 1
                                    prefs.edit()
                                        .putString("last_base_url", baseUrl)
                                        .putInt("load_count", newCount)
                                        .apply()
                                    android.util.Log.w("OldNetPlay", "Bing首页加载次数: $newCount (基础URL: $baseUrl)")
                                    
                                    if (isBingDebug) {
                                        Toast.makeText(this@MainActivity, "Bing调试: 第${newCount}次加载", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    }
                    
                    pageLoadStartTime = System.currentTimeMillis()
                    updateNavigationButtons()

                
                // 拆除injectCriticalPolyfillsSync：覆盖原生API被风控检测为环境异常
                    // injectCriticalPolyfillsSync()
                    // 拆除injectForceMobileViewport，避免双重Viewport注入
                    
                    loadTimeoutRunnable?.let { loadTimeoutHandler.removeCallbacks(it) }
                    loadTimeoutRunnable = Runnable {
                        if (::xWalkView.isInitialized) {
                            android.util.Log.w("OldNetPlay", "页面加载超时，停止加载")
                            xWalkView.stopLoading()
                            progressBar.visibility = View.GONE
                            Toast.makeText(this@MainActivity, "加载超时，已停止", Toast.LENGTH_SHORT).show()
                        }
                    }
                    loadTimeoutHandler.postDelayed(loadTimeoutRunnable!!, LOAD_TIMEOUT)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onLoadFinished(view: XWalkView?, url: String?) {
                super.onLoadFinished(view, url)
                try {
                    pullToRefreshLayout.setRefreshing(false)
                    
                    if (snapshotPreview.visibility == android.view.View.VISIBLE) {
                        snapshotPreview.visibility = android.view.View.GONE
                        android.util.Log.d("OldNetPlay", "隐藏快照预览")
                    }
                    
                    loadTimeoutRunnable?.let { loadTimeoutHandler.removeCallbacks(it) }
                    
                    if (xWalkView.visibility != android.view.View.VISIBLE) {
                        xWalkView.postDelayed({
                            xWalkView.visibility = android.view.View.VISIBLE
                        }, 100)
                    }
                    
                    url?.let { loadedUrl ->
                        val isInternalRequest = loadedUrl.contains("/fd/ls/lsp.aspx") ||
                                                loadedUrl.contains("/fd/auth/") ||
                                                loadedUrl.contains("/web/xlsc") ||
                                                loadedUrl.contains("/identity/") ||
                                                loadedUrl.endsWith(".js") ||
                                                loadedUrl.endsWith(".css") ||
                                                loadedUrl.contains("bugsnag") ||
                                                loadedUrl.contains("sentry") ||
                                                loadedUrl.contains("/api/") ||
                                                loadedUrl.contains("/ajax/") ||
                                                loadedUrl.contains("hm.gif") ||
                                                loadedUrl.contains("h5api.") ||
                                                loadedUrl.contains(".json") ||
                                                loadedUrl.contains("/l?IG=")
                        
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        // 修复：标签页列表为空时的保护逻辑
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        // 问题：loadTabs() 加载失败时 tabsList 为空，导致整个 onLoadFinished 逻辑被跳过
                        //       结果：injectBingMuzzle() 等关键脚本不会被注入
                        // 解决：如果 tabsList 为空，创建一个默认标签页
                        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                        if (tabsList.isEmpty()) {
                            android.util.Log.w("OldNetPlay", "onLoadFinished: 标签页列表为空，创建默认标签页")
                            tabsList.add(TabItem("新标签页", loadedUrl))
                            currentTabIndex = 0
                            updateTabsCount()
                        }
                        
                        if (currentTabIndex in 0 until tabsList.size) {
                            val currentTab = tabsList[currentTabIndex]
                            
                            val isInternalLoad = loadedUrl.contains("/fd/ls/") ||
                                                loadedUrl.contains("/fd/auth/") ||
                                                loadedUrl.contains("/web/xlsc") ||
                                                loadedUrl.contains("/identity/") ||
                                                loadedUrl.contains("bugsnag") ||
                                                loadedUrl.contains("sentry") ||
                                                loadedUrl.contains("/l?IG=") ||
                                                loadedUrl.contains("/rp/") ||
                                                loadedUrl.endsWith(".js") ||
                                                loadedUrl.endsWith(".css") ||
                                                loadedUrl.endsWith(".gz.js")
                            
                            if (isInternalLoad && currentTab.isMainPageLoaded) {
                                return@let
                            }
                            
                            val loadTime = System.currentTimeMillis() - pageLoadStartTime
                            
                            if (isLoadingTab) {
                                android.util.Log.d("OldNetPlay", "标签页切换加载完成: $loadedUrl")
                                isLoadingTab = false
                            }
                            
                            if (!currentTab.isMainPageLoaded && !isInternalLoad) {
                                currentTab.isMainPageLoaded = true
                                currentTab.mainPageLoadTime = System.currentTimeMillis()
                                android.util.Log.w("OldNetPlay", "主页面加载完成: $loadedUrl")
                            }
                            
                            if (!isInternalLoad) {
                                currentTab.url = loadedUrl
                            }
                            
                            currentUrl = loadedUrl
                            urlInput.setText(loadedUrl)
                            var title = view?.title ?: ""
                            if (title.isEmpty() || title == loadedUrl || title.startsWith("http")) {
                                title = try {
                                    val uri = android.net.Uri.parse(loadedUrl)
                                    uri.host ?: loadedUrl
                                } catch (e: Exception) {
                                    loadedUrl
                                }
                            }
                            addToHistory(title, loadedUrl)
                            updateCurrentTabTitle(title)
                            updateCurrentTabUrl(loadedUrl)
                            
                            if (!multiTabMode) {
                                addToNavHistory(loadedUrl)
                            }
                            
                            updateNavigationButtons()
                            
                            // 优化说明：注入顺序至关重要
                            // 0. 先注入ES5/ES6 Shim补全基础API（Object.assign, Promise等）
                            // 1. 再注入polyfill补全缺失API（其他优化脚本依赖现代API如Element.prototype.append）
                            // 2. 再注入CSS修复和性能优化（依赖DOM API已就绪）
                            // 3. 最后注入辅助优化（阻止自动聚焦等）
                            // 旧版时序问题：polyfill在onPageLoadStarted中注入，
                            // 但页面内联JS可能在此之前执行，导致API未补全就调用报错
                            injectESShim()
                            injectPolyfill()
                            // 重新启用injectForceMobileViewport，解决部分网站仍显示桌面版的问题
                            injectForceMobileViewport()
                            injectRemoveThemeColor()
                            injectCssFixes()
                            
                            if (isCssDisabled()) {
                                injectDisableCss()
                            }
                            
                            if (isLowMemoryMode) {
                                injectLowMemoryMode()
                            } else {
                                injectPerformanceOptimizations()
                            }
                            
                            // 拆除injectBlockAutoFocus：MutationObserver被风控判定为恶意插件
                            // injectBlockAutoFocus()
                            


                            // Bing 操作拦截器已移至 onProgressChanged(100%) 时注入
                            
                            if (loadTime > 10000 && !slowLoadPromptShown && !isCssDisabled() && !sharedPrefs.getBoolean("hide_slow_prompt", false)) {
                                slowLoadPromptShown = true
                                showSlowLoadDialog()
                            }
                            
                            saveCurrentPageSnapshot()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onReceivedSslError(view: XWalkView?, callback: android.webkit.ValueCallback<Boolean>?, error: android.net.http.SslError?) {
                try {
                    callback?.onReceiveValue(true)
                    android.util.Log.d("OldNetPlay", "SSL错误已忽略: ${error?.primaryError}, URL: ${view?.url}")
                } catch (e: Exception) {
                    android.util.Log.e("OldNetPlay", "处理SSL错误失败: ${e.message}")
                    e.printStackTrace()
                }
            }
            
            override fun onReceivedLoadError(view: XWalkView?, errorCode: Int, description: String?, failingUrl: String?) {
                pullToRefreshLayout.setRefreshing(false)
                android.util.Log.e("OldNetPlay", "加载错误: $errorCode, $description, $failingUrl")
                if (errorCode == ERROR_FAILED_SSL_HANDSHAKE) {
                    android.util.Log.d("OldNetPlay", "SSL握手失败，尝试继续加载")
                }
            }
        })

        xWalkView.setUIClient(object : XWalkUIClient(xWalkView) {
            override fun onJavascriptCloseWindow(view: XWalkView?) {
                try {
                    super.onJavascriptCloseWindow(view)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onPageLoadStarted(view: XWalkView?, url: String?) {
                try {
                    super.onPageLoadStarted(view, url)

                    injectESShim()
                    injectPolyfill()
                    // injectForceMobileViewport在onPageFinished中调用，避免双重注入
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onPageLoadStopped(view: XWalkView?, url: String?, status: XWalkUIClient.LoadStatus?) {
                try {
                    super.onPageLoadStopped(view, url, status)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onScaleChanged(view: XWalkView?, oldScale: Float, newScale: Float) {
                try {
                    super.onScaleChanged(view, oldScale, newScale)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onReceivedTitle(view: XWalkView?, title: String?) {
                try {
                    super.onReceivedTitle(view, title)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onRequestFocus(view: XWalkView?) {
                try {
                    super.onRequestFocus(view)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        })

        xWalkView.setDownloadListener(object : XWalkDownloadListener(this) {
            override fun onDownloadStart(url: String, userAgent: String, contentDisposition: String, mimetype: String, contentLength: Long) {
                val fileName = getFileName(url, contentDisposition)
                val isApk = url.lowercase().endsWith(".apk") ||
                            mimetype.equals("application/vnd.android.package-archive", ignoreCase = true) ||
                            fileName.lowercase().endsWith(".apk")
                if (isApk) {
                    handleApkDownload(url, fileName)
                } else {
                    handleDownload(url, userAgent, contentDisposition, mimetype)
                }
            }
        })
    }

    // 优化说明：强制移动端viewport注入——这是对付"桌面版"的死命令
    // 1. 无论页面是否已有viewport，都强制替换为device-width
    // 2. 检测window.innerWidth，如果大于480认为渲染了桌面版，强制修正
    // 3. 通过CSS设置html宽度为100%，防止横向溢出
    // 这解决了即使UA为Mobile，部分网站仍返回桌面版viewport的问题
    private fun injectForceMobileViewport() {
        if (!::xWalkView.isInitialized) return
        
        // 电脑版模式下注入桌面版viewport
        if (isDesktopUa()) {
            injectDesktopViewport()
            return
        }
        
        try {
            val script = """
                (function() {
                    if (window.__forceMobileViewport) return;
                    window.__forceMobileViewport = true;
                    
                    try {
                        // 死命令：移除所有现有viewport meta，重新注入移动端viewport
                        var existingViewports = document.querySelectorAll('meta[name="viewport"]');
                        for (var i = 0; i < existingViewports.length; i++) {
                            existingViewports[i].parentNode.removeChild(existingViewports[i]);
                        }
                        
                        var meta = document.createElement('meta');
                        meta.name = 'viewport';
                        meta.content = 'width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes';
                        var head = document.head || document.getElementsByTagName('head')[0];
                        if (head) {
                            head.insertBefore(meta, head.firstChild);
                        }
                        
                        // 检测屏幕宽度：如果innerWidth > 480，说明渲染了桌面版
                        // 强制设置html宽度为100%，防止横向溢出
                        var screenWidth = window.innerWidth || document.documentElement.clientWidth;
                        if (screenWidth > 480) {
                            var style = document.createElement('style');
                            style.textContent = 'html { width: 100% !important; overflow-x: hidden !important; } body { width: 100% !important; max-width: 100% !important; overflow-x: hidden !important; }';
                            if (head) head.appendChild(style);
                            console.log('OldNetPlay: 检测到宽屏渲染(screenWidth=' + screenWidth + ')，已强制修正为移动端布局');
                        }
                        
                        console.log('OldNetPlay: 已强制注入移动端Viewport, screenWidth=' + screenWidth + ', UA=' + navigator.userAgent.substring(0, 80));
                    } catch(e) {
                        console.log('OldNetPlay: 注入Viewport失败: ' + e.message);
                    }
                })();
            """.trimIndent()
            
            xWalkView.evaluateJavascript(script, null)
            android.util.Log.d("OldNetPlay", "已注入强制移动端Viewport")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入移动端Viewport失败: ${e.message}")
        }
    }
    
    // 桌面版viewport注入：让页面以宽屏模式渲染
    // 1. 设置width=1280模拟桌面分辨率
    // 2. 允许用户缩放以便在小屏幕上查看桌面版
    // 3. 添加最小字体大小确保可读性
    private fun injectDesktopViewport() {
        if (!::xWalkView.isInitialized) return
        
        try {
            val script = """
                (function() {
                    if (window.__forceDesktopViewport) return;
                    window.__forceDesktopViewport = true;
                    
                    try {
                        // 移除现有viewport meta，注入桌面版viewport
                        var existingViewports = document.querySelectorAll('meta[name="viewport"]');
                        for (var i = 0; i < existingViewports.length; i++) {
                            existingViewports[i].parentNode.removeChild(existingViewports[i]);
                        }
                        
                        var meta = document.createElement('meta');
                        meta.name = 'viewport';
                        meta.content = 'width=1280, initial-scale=0.3, minimum-scale=0.2, maximum-scale=2.0, user-scalable=yes';
                        var head = document.head || document.getElementsByTagName('head')[0];
                        if (head) {
                            head.insertBefore(meta, head.firstChild);
                        }
                        
                        // 添加桌面版优化CSS
                        var style = document.createElement('style');
                        style.textContent = 'html { -webkit-text-size-adjust: 100%; } body { min-width: 1280px; } * { -webkit-text-size-adjust: none; }';
                        if (head) head.appendChild(style);
                        
                        console.log('OldNetPlay: 已注入桌面版Viewport, UA=' + navigator.userAgent.substring(0, 80));
                    } catch(e) {
                        console.log('OldNetPlay: 注入桌面版Viewport失败: ' + e.message);
                    }
                })();
            """.trimIndent()
            
            xWalkView.evaluateJavascript(script, null)
            android.util.Log.d("OldNetPlay", "已注入桌面版Viewport")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入桌面版Viewport失败: ${e.message}")
        }
    }

    // 优化说明：polyfill注入添加防护标记，避免重复注入浪费资源
    // 同时确保__polyfillInjected标记与RequestInterceptor中的标记一致，
    // 防止JS拦截注入的polyfill因标记已存在而跳过
    private fun injectPolyfill() {
        if (!::xWalkView.isInitialized) return
        try {
            val polyfill = assets.open("polyfill.js").bufferedReader().use { it.readText() }
            // 包裹在防护标记中，避免重复执行
            val wrappedScript = "if(!window.__polyfillInjected){(function(){${polyfill}\n})();window.__polyfillInjected=true;}"
            xWalkView.evaluateJavascript(wrappedScript, null)
            android.util.Log.d("OldNetPlay", "Polyfill已注入到页面")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入Polyfill失败: ${e.message}")
        }
    }
    
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // ES5/ES6 Shim 注入
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 为 Chromium 69 提供 ES5/ES6 API 兼容性
    // 包括：Object.assign, Array.prototype.find, Promise, Symbol 等
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    private fun injectESShim() {
        if (!::xWalkView.isInitialized) return
        try {
            // 读取 ES5 shim
            val es5Shim = try {
                assets.open("es5-shim.min.js").bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "读取es5-shim失败: ${e.message}")
                ""
            }
            
            // 读取 ES6 shim
            val es6Shim = try {
                assets.open("es6-shim.min.js").bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "读取es6-shim失败: ${e.message}")
                ""
            }
            
            // 合并并注入
            val combinedShim = """
                (function() {
                    if (window.__esShimInjected) return;
                    window.__esShimInjected = true;
                    
                    console.log('OldNetPlay: 开始注入 ES5/ES6 Shim...');
                    
                    // ES5 Shim
                    $es5Shim
                    
                    // ES6 Shim
                    $es6Shim
                    
                    console.log('OldNetPlay: ES5/ES6 Shim 注入完成');
                })();
            """.trimIndent()
            
            xWalkView.evaluateJavascript(combinedShim) { result ->
                android.util.Log.w("OldNetPlay", "ES5/ES6 Shim已注入")
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "注入ES Shim失败: ${e.message}")
        }
    }

    private fun injectRemoveThemeColor() {
        try {
            val script = """
                (function() {
                    var metaTags = document.querySelectorAll('meta[name="theme-color"], meta[name="msapplication-navbutton-color"], meta[name="apple-mobile-web-app-status-bar-style"]');
                    for (var i = 0; i < metaTags.length; i++) {
                        metaTags[i].parentNode.removeChild(metaTags[i]);
                    }
                })();
            """.trimIndent()
            xWalkView.evaluateJavascript(script, null)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun setupListeners() {
        btnBack.setOnClickListener {
            goBack()
        }

        btnForward.setOnClickListener {
            goForward()
        }

        btnRefresh.setOnClickListener {
            refreshCurrentPage()
        }

        btnGo.setOnClickListener {
            navigateToUrl()
        }

        btnMenuTop.setOnClickListener {
            showTopMenuDialog()
        }

        btnMenu.setOnClickListener {
            showBottomMenuDialog()
        }

        btnDownloads.setOnClickListener {
            openDownloads()
        }

        btnHistory.setOnClickListener {
            showHistoryDialog()
        }

        btnTabs.setOnClickListener {
            showTabsDialog()
        }

        urlInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                urlInput.setText("")
            } else {
                if (urlInput.text.toString().isBlank()) {
                    urlInput.setText(currentUrl)
                }
            }
        }

        urlInput.setOnClickListener {
            urlInput.setText("")
        }

        urlInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                navigateToUrl()
                true
            } else {
                false
            }
        }

        urlInput.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN) {
                navigateToUrl()
                true
            } else {
                false
            }
        }
    }

    private fun navigateToUrl() {
        var url = urlInput.text.toString().trim()
        if (url.isNotEmpty()) {
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                if (url.contains(".") && !url.contains(" ")) {
                    url = "https://$url"
                } else {
                    url = "https://www.bing.com/search?q=${Uri.encode(url)}"
                }
            }
            
            if (::xWalkView.isInitialized && currentTabIndex in 0 until tabsList.size) {
                val currentTab = tabsList[currentTabIndex]
                captureSnapshotBeforeSwitch(currentTab, currentTab.url)
                android.util.Log.d("OldNetPlay", "导航前保存快照: ${currentTab.url}")
            }
            
            loadUrl(url)
        }
        urlInput.clearFocus()
        hideKeyboard()
    }

    private fun loadUrl(url: String) {
        try {
            var finalUrl = url
            
            if (isUnsupportedUrl(finalUrl)) {
                showUnsupportedPage(finalUrl)
                return
            }
            
            // 优化说明：手机版模式下，对Bing所有页面添加移动端参数
            // Bing根据URL参数和Cookie决定返回桌面版还是移动版
            // 即使UA为Mobile，如果没有移动端参数，Bing仍可能返回桌面版
            if (!isDesktopUa()) {
                val lowerUrl = finalUrl.lowercase()
                if (lowerUrl.contains("bing.com")) {
                    // 所有Bing页面：添加移动端标记参数（如果没有的话）
                    if (!finalUrl.contains("form=") && !finalUrl.contains("m=")) {
                        finalUrl = if (finalUrl.contains("?")) {
                            "$finalUrl&form=QBLH"
                        } else {
                            "$finalUrl?form=QBLH"
                        }
                    }
                    // 清除Bing桌面版偏好Cookie
                    try {
                        val cookieManager = android.webkit.CookieManager.getInstance()
                        cookieManager.setCookie(".bing.com", "MUID=; path=/; max-age=0")
                        cookieManager.setCookie(".bing.com", "MUIDB=; path=/; max-age=0")
                    } catch (_: Exception) {}
                }
            }
            

            loadTimeoutRunnable?.let { loadTimeoutHandler.removeCallbacks(it) }
            loadTimeoutRunnable = null
            
            if (currentTabIndex in 0 until tabsList.size) {
                tabsList[currentTabIndex].isMainPageLoaded = false
                tabsList[currentTabIndex].bingReloadCount = 0
            }
            
            urlInput.setText(finalUrl)
            currentUrl = finalUrl
            xWalkView.loadUrl(finalUrl)
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "加载失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    

    private fun refreshCurrentPage() {
        if (!::xWalkView.isInitialized) return
        
        if (currentTabIndex in 0 until tabsList.size) {
            val currentTab = tabsList[currentTabIndex]
            currentTab.lastAccessTime = System.currentTimeMillis()
            
            captureSnapshotBeforeSwitch(currentTab, currentTab.url)
            android.util.Log.d("OldNetPlay", "刷新前保存快照: ${currentTab.url}")
            
            currentTab.isMainPageLoaded = false
            currentTab.bingReloadCount = 0
        }
        
        xWalkView.reload(XWalkView.RELOAD_NORMAL)
    }
    
    private fun isUnsupportedUrl(url: String): Boolean {
        try {
            val uri = Uri.parse(url)
            val host = uri.host ?: return false
            
            for (domain in unsupportedDomains) {
                if (host.contains(domain, ignoreCase = true)) {
                    return true
                }
            }
        } catch (e: Exception) {
            return false
        }
        return false
    }
    
    private fun showUnsupportedPage(originalUrl: String) {
        try {
            val errorPageUrl = "file:///android_asset/unsupported_page.html?url=${Uri.encode(originalUrl)}"
            xWalkView.load(errorPageUrl, null)
            urlInput.setText(originalUrl)
        } catch (e: Exception) {
            e.printStackTrace()
            xWalkView.load(homeUrl, null)
        }
    }

    private fun updateTabsCount() {
        tabsCount.text = tabsList.size.toString()
    }

    private fun addNewTab(url: String = homeUrl) {
        val title = "新标签页"
        val newTab = TabItem(title, url)
        tabsList.add(newTab)
        currentTabIndex = tabsList.size - 1
        updateTabsCount()
        
        if (multiTabMode) {
            switchToTab(currentTabIndex)
        } else {
            newTab.isMainPageLoaded = false
            newTab.bingReloadCount = 0
            isLoadingTab = true
            
            urlInput.setText(url)
            currentUrl = url
            
            xWalkView.postDelayed({
                try {
                    xWalkView.loadUrl(url)
                    android.util.Log.d("OldNetPlay", "新标签页加载: $url")
                } catch (e: Exception) {
                    android.util.Log.e("OldNetPlay", "新标签页加载失败: ${e.message}")
                    isLoadingTab = false
                }
            }, 100)
        }
    }

    private fun switchToTab(index: Int) {
        if (index !in 0 until tabsList.size) return
        if (index == currentTabIndex) return
        
        val previousIndex = currentTabIndex
        
        if (currentTabIndex in 0 until tabsList.size && !multiTabMode) {
            val previousTab = tabsList[currentTabIndex]
            previousTab.lastAccessTime = System.currentTimeMillis()
            
            // 只有在页面正在加载时才删除快照，避免显示乱码
            // 检查 isLoadingTab 标志，而不是 isMainPageLoaded，因为后者会在切换时被重置
            if (isLoadingTab && !previousTab.isMainPageLoaded) {
                android.util.Log.w("OldNetPlay", "页面正在加载中，删除旧快照: ${previousTab.id}")
                BitmapCache.evictBitmap(previousTab.id)
            }
            
            // 总是尝试保存快照，无论URL是否有效
            if (::xWalkView.isInitialized) {
                captureSnapshotBeforeSwitch(previousTab, previousTab.url)
                android.util.Log.w("OldNetPlay", "切换标签页前保存快照: ${previousTab.url}")
            }
            
            // 保存URL逻辑
            if (::xWalkView.isInitialized) {
                val currentWebViewUrl = xWalkView.url ?: ""
                
                val isInternalUrl = currentWebViewUrl.contains("/fd/ls/") ||
                                   currentWebViewUrl.contains("/fd/auth/") ||
                                   currentWebViewUrl.contains("/web/xlsc") ||
                                   currentWebViewUrl.contains("/identity/") ||
                                   currentWebViewUrl.contains("bugsnag") ||
                                   currentWebViewUrl.contains("sentry") ||
                                   currentWebViewUrl.contains("/l?IG=") ||
                                   currentWebViewUrl.contains("/rp/") ||
                                   currentWebViewUrl.endsWith(".js") ||
                                   currentWebViewUrl.endsWith(".css") ||
                                   currentWebViewUrl.endsWith(".gz.js")
                
                if (currentWebViewUrl.isNotEmpty() && 
                    !currentWebViewUrl.startsWith("file://") && 
                    !currentWebViewUrl.startsWith("data:") &&
                    currentWebViewUrl != "about:blank" &&
                    !isInternalUrl) {
                    
                    if (previousTab.initialUrl.isEmpty()) {
                        previousTab.initialUrl = currentWebViewUrl
                    }
                    
                    previousTab.url = currentWebViewUrl
                    android.util.Log.d("OldNetPlay", "切换前保存URL: ${previousTab.url}")
                } else if (previousTab.initialUrl.isNotEmpty()) {
                    previousTab.url = previousTab.initialUrl
                    android.util.Log.d("OldNetPlay", "恢复初始URL: ${previousTab.url}")
                }
            }
        }
        
        // 延迟切换标签页，确保快照已经保存到内存缓存
        xWalkView.postDelayed({
            if (multiTabMode) {
                switchToTabMultiInstance(index, previousIndex)
            } else {
                switchToTabSingleInstance(index, previousIndex)
            }
        }, 100)
    }
    
    private fun captureSnapshotBeforeSwitch(tab: TabItem, expectedUrl: String) {
        if (!::xWalkView.isInitialized) return
        
        // 如果页面正在加载，跳过快照捕获，避免捕获到乱码或不完整的内容
        if (!tab.isMainPageLoaded) {
            android.util.Log.w("OldNetPlay", "页面正在加载，跳过快照捕获: ${tab.id}, URL: $expectedUrl")
            return
        }
        
        android.util.Log.w("OldNetPlay", "切换前捕获快照: ${tab.id}, URL: $expectedUrl")
        
        try {
            xWalkView.captureBitmapAsync(object : org.xwalk.core.XWalkGetBitmapCallback() {
                override fun onFinishGetBitmap(bitmap: android.graphics.Bitmap?, response: Int) {
                    android.util.Log.w("OldNetPlay", "切换前快照回调: response=$response, bitmap=${if (bitmap != null) "${bitmap.width}x${bitmap.height}" else "null"}")
                    
                    if (response == 0 && bitmap != null) {
                        val thumbnailWidth = 200
                        val thumbnailHeight = (bitmap.height * thumbnailWidth / bitmap.width.toFloat()).toInt()
                        val thumbnail = android.graphics.Bitmap.createScaledBitmap(bitmap, thumbnailWidth, thumbnailHeight, true)
                        
                        // 立即保存到内存缓存，确保切换标签页时可以获取到快照
                        BitmapCache.addBitmapToCache(tab.id, thumbnail, saveToDisk = false)
                        android.util.Log.w("OldNetPlay", "切换前快照已保存到内存: ${tab.id}, URL: $expectedUrl")
                        
                        // 异步保存到磁盘
                        Thread {
                            try {
                                BitmapCache.addBitmapToCache(tab.id, thumbnail, saveToDisk = true)
                                runOnUiThread {
                                    tabGridAdapter?.notifyDataSetChanged()
                                }
                                android.util.Log.w("OldNetPlay", "切换前快照已保存到磁盘: ${tab.id}, URL: $expectedUrl")
                            } catch (e: Exception) {
                                android.util.Log.e("OldNetPlay", "保存快照到磁盘失败: ${e.message}")
                            }
                        }.start()
                    } else if (response != 0) {
                        android.util.Log.w("OldNetPlay", "切换前快照捕获失败: response=$response")
                    } else {
                        android.util.Log.w("OldNetPlay", "切换前快照捕获失败: bitmap为null")
                    }
                }
            })
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "捕获快照失败: ${e.message}")
        }
    }
    
    private fun switchToTabSingleInstance(index: Int, previousIndex: Int) {
        if (::xWalkView.isInitialized) {
            xWalkView.stopLoading()
        }
        
        pendingSnapshotTabId = null
        isLoadingTab = true
        
        currentTabIndex = index
        val tab = tabsList[index]
        tab.isMainPageLoaded = false
        tab.bingReloadCount = 0
        
        android.util.Log.w("OldNetPlay", "切换标签页(单实例): $previousIndex -> $index, URL: ${tab.url}")
        
        val snapshot = BitmapCache.getBitmapFromMemCache(tab.id) ?: BitmapCache.getBitmapFromDiskCache(tab.id)
        if (snapshot != null) {
            snapshotPreview.setImageBitmap(snapshot)
            snapshotPreview.visibility = android.view.View.VISIBLE
            android.util.Log.d("OldNetPlay", "显示快照预览: ${tab.id}")
        }
        
        if (tab.navHistory.isEmpty() && tab.url.isNotEmpty() && tab.url != "about:blank") {
            tab.navHistory.add(tab.url)
            tab.navHistoryIndex = 0
        }
        
        val urlToLoad = if (tab.url.isNotEmpty() && tab.url != "about:blank") tab.url else homeUrl
        
        loadTimeoutRunnable?.let { loadTimeoutHandler.removeCallbacks(it) }
        loadTimeoutRunnable = null
        
        urlInput.setText(urlToLoad)
        currentUrl = urlToLoad
        
        xWalkView.postDelayed({
            try {
                xWalkView.loadUrl(urlToLoad)
                android.util.Log.d("OldNetPlay", "开始加载标签页: $urlToLoad")
            } catch (e: Exception) {
                android.util.Log.e("OldNetPlay", "加载标签页失败: ${e.message}")
                isLoadingTab = false
            }
        }, 150)
        
        updateNavigationButtons()
    }
    
    private fun switchToTabMultiInstance(index: Int, previousIndex: Int) {
        val tab = tabsList[index]
        tab.lastAccessTime = System.currentTimeMillis()
        
        if (tab.xWalkView == null) {
            if (activeTabs.size >= maxActiveTabs) {
                evictLRUTab()
            }
            createTabView(tab)
        }
        
        if (tab.xWalkView == null) {
            android.util.Log.e("OldNetPlay", "无法创建标签页视图，回退到单实例模式")
            switchToTabSingleInstance(index, previousIndex)
            return
        }
        
        tabsList.forEachIndexed { i, t ->
            t.xWalkView?.visibility = if (i == index) android.view.View.VISIBLE else android.view.View.GONE
        }
        
        currentTabIndex = index
        xWalkView = tab.xWalkView!!
        
        updateNavigationButtons()
        
        android.util.Log.d("OldNetPlay", "切换标签页(多实例): $previousIndex -> $index, 活跃标签数: ${activeTabs.size}")
    }
    
    private fun createTabView(tab: TabItem) {
        try {
            if (activeTabs.containsKey(tab.id)) {
                android.util.Log.w("OldNetPlay", "标签页 ${tab.id} 已存在于 activeTabs 中，跳过创建")
                val existingView = activeTabs[tab.id]
                if (existingView != null && existingView.parent == null) {
                    tab.xWalkView = existingView
                    return
                } else if (existingView != null) {
                    webContainer.removeView(existingView)
                    activeTabs.remove(tab.id)
                }
            }
            
            tab.isMainPageLoaded = false
            tab.bingReloadCount = 0
            
            val newView = org.xwalk.core.XWalkView(this)
            // 新标签页必须同步主WebView的设置
            newView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                allowFileAccessFromFileURLs = true
                allowUniversalAccessFromFileURLs = true
                // 始终为true，让viewport meta标签生效，UA决定手机版/电脑版
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                setSupportZoom(true)
                blockNetworkImage = isLowMemoryMode
                userAgentString = getUserAgent()
            }
            newView.setResourceClient(createResourceClient(newView))
            newView.setUIClient(createUIClient(newView))
            newView.setDownloadListener(createDownloadListener())
            
            webContainer.addView(newView, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            ))
            
            tab.xWalkView = newView
            activeTabs[tab.id] = newView
            
            if (tab.url.isNotEmpty() && tab.url != "about:blank") {
                newView.load(tab.url, null)
            } else {
                newView.load(homeUrl, null)
            }
            
            android.util.Log.d("OldNetPlay", "创建标签页视图: ${tab.id}, 当前活跃标签数: ${activeTabs.size}")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "创建标签页视图失败: ${e.javaClass.simpleName}: ${e.message}")
            e.printStackTrace()
        }
    }
    
    private fun evictLRUTab() {
        val lruTab = tabsList.filter { it.xWalkView != null && it.id != tabsList[currentTabIndex].id }
            .minByOrNull { it.lastAccessTime }
        
        if (lruTab != null) {
            android.util.Log.d("OldNetPlay", "LRU 清理标签页: ${lruTab.id}")
            destroyTabView(lruTab)
        }
    }
    
    private fun destroyTabView(tab: TabItem) {
        try {
            tab.xWalkView?.let { view ->
                webContainer.removeView(view)
                view.onDestroy()
            }
            tab.xWalkView = null
            activeTabs.remove(tab.id)
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "销毁标签页视图失败: ${e.message}")
        }
    }
    
    private fun createResourceClient(view: org.xwalk.core.XWalkView): org.xwalk.core.XWalkResourceClient {
        return object : org.xwalk.core.XWalkResourceClient(view) {
            
            // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
            // 【重要】拦截请求 - 解决 CORS 跨域问题
            // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
            // 必须在这里也实现拦截，否则新标签页的请求不会被拦截
            // 这会导致 .gz.js 文件无法解压，出现语法错误
            // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
            override fun shouldInterceptLoadRequest(view: org.xwalk.core.XWalkView?, url: String?): android.webkit.WebResourceResponse? {
                if (url != null && ::requestInterceptor.isInitialized) {
                    val response = requestInterceptor.shouldInterceptLoadRequest(view ?: this@MainActivity.xWalkView, url)
                    if (response != null) return response
                }
                return super.shouldInterceptLoadRequest(view, url)
            }

            override fun shouldInterceptLoadRequest(view: org.xwalk.core.XWalkView?, request: org.xwalk.core.XWalkWebResourceRequest?): org.xwalk.core.XWalkWebResourceResponse? {
                if (request != null && ::requestInterceptor.isInitialized) {
                    val response = requestInterceptor.shouldInterceptLoadRequest(view ?: this@MainActivity.xWalkView, request)
                    if (response != null) return response
                }
                return super.shouldInterceptLoadRequest(view, request)
            }

            override fun onLoadStarted(view: org.xwalk.core.XWalkView?, url: String?) {
                super.onLoadStarted(view, url)
            }
            
            override fun onLoadFinished(view: org.xwalk.core.XWalkView?, url: String?) {
                super.onLoadFinished(view, url)
                url?.let { loadedUrl ->
                    val tab = tabsList.find { it.xWalkView == view }
                    tab?.let {
                        val isInternalRequest = loadedUrl.contains("/fd/ls/") ||
                                                loadedUrl.contains("/fd/auth/") ||
                                                loadedUrl.contains("/web/xlsc") ||
                                                loadedUrl.contains("/identity/") ||
                                                loadedUrl.endsWith(".js") ||
                                                loadedUrl.endsWith(".css") ||
                                                loadedUrl.endsWith(".gz.js") ||
                                                loadedUrl.contains("bugsnag") ||
                                                loadedUrl.contains("sentry") ||
                                                loadedUrl.contains("/api/") ||
                                                loadedUrl.contains("/ajax/") ||
                                                loadedUrl.contains("hm.gif") ||
                                                loadedUrl.contains("h5api.") ||
                                                loadedUrl.contains(".json") ||
                                                loadedUrl.contains("/l?IG=") ||
                                                loadedUrl.contains("/rp/")
                        
                        if (isInternalRequest) {
                            android.util.Log.d("OldNetPlay", "忽略内部请求URL更新: $loadedUrl")
                            return@let
                        }
                        
                        if (!it.isMainPageLoaded) {
                            it.isMainPageLoaded = true
                            it.mainPageLoadTime = System.currentTimeMillis()
                            android.util.Log.d("OldNetPlay", "多实例标签页加载完成: $loadedUrl")
                        }
                        
                        it.url = loadedUrl
                        it.title = view?.title ?: loadedUrl
                    }
                }
            }
        }
    }
    
    private fun createUIClient(view: org.xwalk.core.XWalkView): org.xwalk.core.XWalkUIClient {
        return object : org.xwalk.core.XWalkUIClient(view) {}
    }

    private fun createDownloadListener(): XWalkDownloadListener {
        return object : XWalkDownloadListener(this) {
            override fun onDownloadStart(url: String, userAgent: String, contentDisposition: String, mimetype: String, contentLength: Long) {
                val fileName = getFileName(url, contentDisposition)
                val isApk = url.lowercase().endsWith(".apk") ||
                            mimetype.equals("application/vnd.android.package-archive", ignoreCase = true) ||
                            fileName.lowercase().endsWith(".apk")
                if (isApk) {
                    handleApkDownload(url, fileName)
                } else {
                    handleDownload(url, userAgent, contentDisposition, mimetype)
                }
            }
        }
    }

    private fun closeTab(index: Int) {
        if (tabsList.size <= 1) {
            Toast.makeText(this, "至少保留一个标签页", Toast.LENGTH_SHORT).show()
            return
        }
        
        val tab = tabsList[index]
        
        if (multiTabMode && tab.xWalkView != null) {
            destroyTabView(tab)
        }
        
        BitmapCache.evictBitmap(tab.id)
        tab.redirectChain.clear()
        tab.navHistory.clear()
        tab.navHistoryIndex = -1
        tab.initialUrl = ""
        
        tabsList.removeAt(index)
        
        if (currentTabIndex >= tabsList.size) {
            currentTabIndex = tabsList.size - 1
        }
        
        updateTabsCount()
        switchToTab(currentTabIndex)
    }

    private fun updateCurrentTabTitle(title: String) {
        if (currentTabIndex in 0 until tabsList.size) {
            tabsList[currentTabIndex].title = title
        }
    }
    
    private fun updateCurrentTabUrl(url: String) {
        if (currentTabIndex !in 0 until tabsList.size) return
        
        val tab = tabsList[currentTabIndex]
        
        val isInternalRequest = url.contains("/fd/ls/") ||
                                url.contains("/fd/auth/") ||
                                url.contains("/web/xlsc") ||
                                url.contains("/identity/") ||
                                url.endsWith(".js") ||
                                url.endsWith(".css") ||
                                url.contains("bugsnag") ||
                                url.contains("sentry") ||
                                url.contains("/api/") ||
                                url.contains("/ajax/") ||
                                url.contains("/_") && url.contains(".json")
        
        if (isInternalRequest) {
            android.util.Log.d("OldNetPlay", "忽略内部请求URL: $url")
            return
        }
        
        if (tab.initialUrl.isEmpty()) {
            tab.initialUrl = url
            tab.redirectChain.clear()
            tab.redirectChain.add(url)
        } else if (tab.redirectChain.isEmpty() || url != tab.redirectChain.last()) {
            if (tab.redirectChain.size >= 2) {
                tab.redirectChain.removeAt(1)
            }
            tab.redirectChain.add(url)
        }
        
        tab.url = url
    }

    private fun showTabsDialog() {
        if (tabsList.isEmpty()) {
            tabsList.add(TabItem("新标签页", homeUrl))
            updateTabsCount()
        }
        
        if (::xWalkView.isInitialized && currentTabIndex in 0 until tabsList.size) {
            captureCurrentPageSnapshotImmediately()
            android.util.Log.d("OldNetPlay", "打开标签页列表时立即捕获当前页面快照")
        }
        
        val dialogView = layoutInflater.inflate(R.layout.tabs_grid_dialog, null)
        val gridView = dialogView.findViewById<android.widget.GridView>(R.id.tabs_grid)
        val tabCountText = dialogView.findViewById<android.widget.TextView>(R.id.tab_count)
        val btnNewTab = dialogView.findViewById<android.widget.Button>(R.id.btn_new_tab)
        val btnCloseAll = dialogView.findViewById<android.widget.Button>(R.id.btn_close_all)
        
        tabCountText.text = "${tabsList.size} 个标签页"
        
        var dialogRef: AlertDialog? = null
        
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = tabsList.size
            override fun getItem(position: Int) = tabsList[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
                val view: android.view.View
                val holder: TabViewHolder
                
                if (convertView == null) {
                    view = layoutInflater.inflate(R.layout.item_tab_grid, parent, false)
                    holder = TabViewHolder(view)
                    view.tag = holder
                } else {
                    view = convertView
                    holder = view.tag as TabViewHolder
                    holder.snapshotView.setImageDrawable(null)
                }
                
                val item = tabsList[position]
                
                holder.titleView.text = if (item.title.isNotEmpty()) item.title else "新标签页"
                holder.urlView.text = item.url
                
                var snapshot = BitmapCache.getBitmapFromMemCache(item.id)
                if (snapshot != null && !snapshot.isRecycled) {
                    holder.snapshotView.setImageBitmap(snapshot)
                    holder.snapshotView.setBackgroundColor(0xFF1A1A1A.toInt())
                } else {
                    holder.snapshotView.setImageResource(android.R.drawable.ic_menu_report_image)
                    holder.snapshotView.setBackgroundColor(0xFF2A2A2A.toInt())
                    loadBitmapFromDiskAsync(item.id, holder.snapshotView, position)
                }
                
                if (position == currentTabIndex) {
                    holder.selectedOverlay.visibility = android.view.View.VISIBLE
                    holder.borderView.isSelected = true
                } else {
                    holder.selectedOverlay.visibility = android.view.View.GONE
                    holder.borderView.isSelected = false
                }
                
                holder.closeButton.setOnClickListener {
                    if (tabsList.size > 1) {
                        BitmapCache.evictBitmap(item.id)
                        closeTab(position)
                        notifyDataSetChanged()
                        tabCountText.text = "${tabsList.size} 个标签页"
                    } else {
                        Toast.makeText(this@MainActivity, "至少保留一个标签页", Toast.LENGTH_SHORT).show()
                    }
                }
                
                holder.menuButton.setOnClickListener {
                    val options = arrayOf("打开", "在新标签页打开", "添加到书签", "复制链接", "刷新此页", "关闭其他标签页", "关闭此标签页")
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(item.title)
                        .setItems(options) { _, which ->
                            when (which) {
                                0 -> {
                                    switchToTab(position)
                                    dialogRef?.dismiss()
                                }
                                1 -> {
                                    addNewTab(item.url)
                                    notifyDataSetChanged()
                                    tabCountText.text = "${tabsList.size} 个标签页"
                                }
                                2 -> {
                                    bookmarkList.add(BookmarkItem(item.title, item.url))
                                    Toast.makeText(this@MainActivity, "已添加到书签", Toast.LENGTH_SHORT).show()
                                }
                                3 -> {
                                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.text.ClipboardManager
                                    clipboard.text = item.url
                                    Toast.makeText(this@MainActivity, "链接已复制", Toast.LENGTH_SHORT).show()
                                }
                                4 -> {
                                    switchToTab(position)
                                    xWalkView.reload(XWalkView.RELOAD_NORMAL)
                                    dialogRef?.dismiss()
                                }
                                5 -> {
                                    val currentTab = tabsList[position]
                                    
                                    tabsList.forEach { tab ->
                                        if (tab.id != currentTab.id) {
                                            BitmapCache.evictBitmap(tab.id)
                                            tab.navHistory.clear()
                                            if (multiTabMode && tab.xWalkView != null) {
                                                destroyTabView(tab)
                                            }
                                        }
                                    }
                                    
                                    tabsList.clear()
                                    tabsList.add(currentTab)
                                    currentTabIndex = 0
                                    
                                    if (multiTabMode && currentTab.xWalkView != null) {
                                        xWalkView = currentTab.xWalkView!!
                                    }
                                    
                                    updateNavigationButtons()
                                    notifyDataSetChanged()
                                    tabCountText.text = "${tabsList.size} 个标签页"
                                    Toast.makeText(this@MainActivity, "已关闭其他标签页", Toast.LENGTH_SHORT).show()
                                }
                                6 -> {
                                    if (tabsList.size > 1) {
                                        BitmapCache.evictBitmap(item.id)
                                        closeTab(position)
                                        notifyDataSetChanged()
                                        tabCountText.text = "${tabsList.size} 个标签页"
                                    } else {
                                        Toast.makeText(this@MainActivity, "至少保留一个标签页", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                        .show()
                }
                
                view.setOnClickListener {
                    switchToTab(position)
                    dialogRef?.dismiss()
                }
                
                return view
            }
        }
        
        tabGridAdapter = adapter

        gridView.adapter = adapter

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        dialogRef = dialog
        
        dialog.setOnShowListener {
            val window = dialog.window
            window?.setLayout(
                android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.MATCH_PARENT
            )
            window?.setBackgroundDrawableResource(android.R.color.black)
        }
        
        btnNewTab.setOnClickListener {
            addNewTab()
            adapter.notifyDataSetChanged()
            tabCountText.text = "${tabsList.size} 个标签页"
        }
        
        btnCloseAll.setOnClickListener {
            if (tabsList.size > 1) {
                AlertDialog.Builder(this)
                    .setTitle("关闭所有标签页")
                    .setMessage("确定要关闭所有标签页吗？")
                    .setPositiveButton("确定") { _, _ ->
                        clearAllTabs()
                        adapter.notifyDataSetChanged()
                        tabCountText.text = "${tabsList.size} 个标签页"
                    }
                    .setNegativeButton("取消", null)
                    .show()
            } else {
                Toast.makeText(this, "至少保留一个标签页", Toast.LENGTH_SHORT).show()
            }
        }

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }
    
    private var tabGridAdapter: android.widget.BaseAdapter? = null
    
    private inner class TabViewHolder(view: android.view.View) {
        val snapshotView: android.widget.ImageView = view.findViewById(R.id.tab_snapshot)
        val titleView: android.widget.TextView = view.findViewById(R.id.tab_title)
        val urlView: android.widget.TextView = view.findViewById(R.id.tab_url)
        val closeButton: android.widget.ImageButton = view.findViewById(R.id.btn_close_tab)
        val menuButton: android.widget.ImageButton = view.findViewById(R.id.btn_tab_menu)
        val selectedOverlay: android.view.View = view.findViewById(R.id.tab_selected_overlay)
        val borderView: android.view.View = view.findViewById(R.id.tab_border)
    }
    
    private val loadingTabs = mutableSetOf<String>()
    
    private fun loadBitmapFromDiskAsync(tabId: String, imageView: android.widget.ImageView, position: Int) {
        if (loadingTabs.contains(tabId)) return
        loadingTabs.add(tabId)
        
        Thread {
            try {
                val bitmap = BitmapCache.getBitmapFromDiskCache(tabId)
                if (bitmap != null && !bitmap.isRecycled) {
                    BitmapCache.addBitmapToCache(tabId, bitmap, saveToDisk = false)
                    runOnUiThread {
                        if (position < tabsList.size && tabsList[position].id == tabId) {
                            imageView.setImageBitmap(bitmap)
                            imageView.setBackgroundColor(0xFF1A1A1A.toInt())
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("OldNetPlay", "Error loading bitmap from disk: ${e.message}")
            } finally {
                loadingTabs.remove(tabId)
            }
        }.start()
    }
    
    private fun clearSnapshotCache() {
        try {
            BitmapCache.evictAll()
            Toast.makeText(this, "快照缓存已清空", Toast.LENGTH_SHORT).show()
            android.util.Log.d("OldNetPlay", "快照缓存已清空")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "清空快照缓存失败: ${e.message}")
        }
    }
    
    private fun clearAllData() {
        try {
            BitmapCache.evictAll()
            
            val snapshotsDir = File(filesDir, "tab_snapshots")
            if (snapshotsDir.exists()) {
                snapshotsDir.listFiles()?.forEach { it.delete() }
                snapshotsDir.delete()
            }
            
            tabsList.clear()
            tabsList.add(TabItem("新标签页", homeUrl))
            currentTabIndex = 0
            
            val editor = sharedPrefs.edit()
            editor.remove("tabs")
            editor.remove("currentTabIndex")
            editor.apply()
            
            updateTabsCount()
            loadUrl(homeUrl)
            
            Toast.makeText(this, "所有数据已清空，请重新开始使用", Toast.LENGTH_LONG).show()
            android.util.Log.d("OldNetPlay", "所有数据已清空")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "清空所有数据失败: ${e.message}")
            Toast.makeText(this, "清空失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun clearAllTabs() {
        tabsList.forEach { tab ->
            tab.redirectChain.clear()
            tab.initialUrl = ""
        }
        tabsList.clear()
        tabsList.add(TabItem("新标签页", homeUrl))
        currentTabIndex = 0
        updateTabsCount()
        loadUrl(homeUrl)
        Toast.makeText(this, "已清空所有标签页", Toast.LENGTH_SHORT).show()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(urlInput.windowToken, 0)
    }

    private fun goBack() {
        if (currentTabIndex !in 0 until tabsList.size) return
        val currentTab = tabsList[currentTabIndex]
        
        if (::xWalkView.isInitialized) {
            captureSnapshotBeforeSwitch(currentTab, currentTab.url)
            android.util.Log.d("OldNetPlay", "后退前保存快照: ${currentTab.url}")
        }
        
        if (multiTabMode && currentTab.xWalkView != null) {
            if (currentTab.xWalkView!!.navigationHistory.canGoBack()) {
                currentTab.isMainPageLoaded = false
                currentTab.bingReloadCount = 0
                currentTab.xWalkView!!.navigationHistory.navigate(org.xwalk.core.XWalkNavigationHistory.Direction.BACKWARD, 1)
            } else {
                Toast.makeText(this, "无法后退", Toast.LENGTH_SHORT).show()
            }
        } else {
            if (currentTab.navHistoryIndex > 0) {
                currentTab.navHistoryIndex--
                val targetUrl = currentTab.navHistory[currentTab.navHistoryIndex]
                currentTab.url = targetUrl
                currentTab.isMainPageLoaded = false
                currentTab.bingReloadCount = 0
                xWalkView.load(targetUrl, null)
                urlInput.setText(targetUrl)
            } else {
                Toast.makeText(this, "无法后退", Toast.LENGTH_SHORT).show()
            }
        }
        updateNavigationButtons()
    }
    
    private fun goForward() {
        if (currentTabIndex !in 0 until tabsList.size) return
        val currentTab = tabsList[currentTabIndex]
        
        if (::xWalkView.isInitialized) {
            captureSnapshotBeforeSwitch(currentTab, currentTab.url)
            android.util.Log.d("OldNetPlay", "前进前保存快照: ${currentTab.url}")
        }
        
        if (multiTabMode && currentTab.xWalkView != null) {
            if (currentTab.xWalkView!!.navigationHistory.canGoForward()) {
                currentTab.isMainPageLoaded = false
                currentTab.bingReloadCount = 0
                currentTab.xWalkView!!.navigationHistory.navigate(org.xwalk.core.XWalkNavigationHistory.Direction.FORWARD, 1)
            } else {
                Toast.makeText(this, "无法前进", Toast.LENGTH_SHORT).show()
            }
        } else {
            if (currentTab.navHistoryIndex < currentTab.navHistory.size - 1) {
                currentTab.navHistoryIndex++
                val targetUrl = currentTab.navHistory[currentTab.navHistoryIndex]
                currentTab.url = targetUrl
                currentTab.isMainPageLoaded = false
                currentTab.bingReloadCount = 0
                xWalkView.load(targetUrl, null)
                urlInput.setText(targetUrl)
            } else {
                Toast.makeText(this, "无法前进", Toast.LENGTH_SHORT).show()
            }
        }
        updateNavigationButtons()
    }
    
    private fun addToNavHistory(url: String) {
        if (currentTabIndex !in 0 until tabsList.size) return
        val currentTab = tabsList[currentTabIndex]
        
        if (currentTab.navHistory.isEmpty() || currentTab.navHistoryIndex < 0) {
            currentTab.navHistory.add(url)
            currentTab.navHistoryIndex = 0
        } else if (currentTab.navHistory[currentTab.navHistoryIndex] != url) {
            if (currentTab.navHistoryIndex < currentTab.navHistory.size - 1) {
                currentTab.navHistory = currentTab.navHistory.subList(0, currentTab.navHistoryIndex + 1).toMutableList()
            }
            currentTab.navHistory.add(url)
            currentTab.navHistoryIndex = currentTab.navHistory.size - 1
        }
        
        android.util.Log.d("OldNetPlay", "导航历史更新: ${currentTab.navHistory}, 当前索引: ${currentTab.navHistoryIndex}")
    }

    private fun updateNavigationButtons() {
        if (currentTabIndex !in 0 until tabsList.size) return
        val currentTab = tabsList[currentTabIndex]
        
        if (multiTabMode && currentTab.xWalkView != null) {
            btnBack.isEnabled = currentTab.xWalkView!!.navigationHistory.canGoBack()
            btnForward.isEnabled = currentTab.xWalkView!!.navigationHistory.canGoForward()
        } else {
            btnBack.isEnabled = currentTab.navHistoryIndex > 0
            btnForward.isEnabled = currentTab.navHistoryIndex < currentTab.navHistory.size - 1
        }
        btnBack.alpha = if (btnBack.isEnabled) 1.0f else 0.5f
        btnForward.alpha = if (btnForward.isEnabled) 1.0f else 0.5f
    }

    private fun handleApkDownload(url: String, fileName: String) {
        if (!checkStoragePermission()) {
            requestStoragePermission()
            return
        }

        val isOldDevice = Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP
        val isHttps = url.startsWith("https://", ignoreCase = true)

        if (isHttps && isOldDevice) {
            AlertDialog.Builder(this)
                .setTitle("下载并安装 APK")
                .setMessage("检测到 APK 下载请求：\n$fileName\n\n老旧设备推荐使用内置下载（支持 TLS 1.2）")
                .setPositiveButton("内置下载(推荐)") { _, _ ->
                    startOkHttpDownload(url, fileName)
                }
                .setNeutralButton("系统下载") { _, _ ->
                    startSystemDownload(url, xWalkView.settings.userAgentString, "application/vnd.android.package-archive", fileName)
                }
                .setNegativeButton("取消", null)
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle("下载并安装 APK")
                .setMessage("文件：$fileName\n\n下载完成后将自动弹出安装界面")
                .setPositiveButton("开始下载") { _, _ ->
                    startOkHttpDownload(url, fileName)
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun handleDownload(url: String, userAgent: String, contentDisposition: String, mimetype: String) {
        if (!checkStoragePermission()) {
            requestStoragePermission()
            return
        }

        val fileName = getFileName(url, contentDisposition)
        
        val isHttps = url.startsWith("https://", ignoreCase = true)
        val isOldDevice = Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP
        
        val options = if (isHttps && isOldDevice) {
            arrayOf("内置下载(推荐)", "系统下载")
        } else {
            arrayOf("系统下载(推荐)", "内置下载")
        }

        AlertDialog.Builder(this)
            .setTitle("选择下载方式")
            .setMessage("文件：$fileName")
            .setItems(options) { _, which ->
                if (isHttps && isOldDevice) {
                    if (which == 0) startOkHttpDownload(url, fileName) else startSystemDownload(url, userAgent, mimetype, fileName)
                } else {
                    if (which == 0) startSystemDownload(url, userAgent, mimetype, fileName) else startOkHttpDownload(url, fileName)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun getFileName(url: String, contentDisposition: String): String {
        var fileName = ""
        if (contentDisposition.isNotEmpty()) {
            val parts = contentDisposition.split(";")
            for (part in parts) {
                val trimmed = part.trim()
                if (trimmed.startsWith("filename=")) {
                    fileName = trimmed.substring(9).replace("\"", "")
                    break
                }
            }
        }
        if (fileName.isEmpty()) {
            fileName = url.substringAfterLast('/', "downloaded_file")
            if (fileName.contains("?")) {
                fileName = fileName.substringBefore("?")
            }
            if (fileName.isEmpty()) {
                fileName = "downloaded_file"
            }
        }
        return fileName
    }

    private fun startSystemDownload(url: String, userAgent: String, mimetype: String, fileName: String) {
        try {
            if (!isExternalStorageWritable()) {
                Toast.makeText(this, "存储不可用，无法下载", Toast.LENGTH_SHORT).show()
                return
            }
            
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            
            val finalMimeType = if (fileName.lowercase().endsWith(".apk")) {
                "application/vnd.android.package-archive"
            } else {
                if (mimetype.isNullOrEmpty()) "*/*" else mimetype
            }
            
            val request = DownloadManager.Request(Uri.parse(url))
            request.setMimeType(finalMimeType)
            request.addRequestHeader("User-Agent", userAgent)
            request.setDescription("正在下载文件...")
            request.setTitle(fileName)
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            request.setAllowedOverMetered(true)
            request.setAllowedOverRoaming(true)
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
                request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE)
            }

            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = dm.enqueue(request)
            
            if (downloadId == -1L) {
                Toast.makeText(this, "系统下载失败，请尝试内置下载", Toast.LENGTH_SHORT).show()
                return
            }

            downloadList.add(0, DownloadItem(fileName, url, System.currentTimeMillis()))
            
            val msg = if (fileName.lowercase().endsWith(".apk")) {
                "开始下载 APK：$fileName\n下载完成后可点击安装"
            } else {
                "开始下载：$fileName"
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            
            android.util.Log.d("OldNetPlay", "系统下载已开始: $fileName, ID: $downloadId")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "系统下载失败: ${e.message}", e)
            Toast.makeText(this, "下载失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    
    private var okHttpClient: OkHttpClient? = null
    
    private fun getOkHttpClient(): OkHttpClient {
        if (okHttpClient == null) {
            val builder = OkHttpClient.Builder()
            
            val trustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            }
            
            try {
                if (Build.VERSION.SDK_INT >= 19) {
                    val sslContext = javax.net.ssl.SSLContext.getInstance("TLSv1.2")
                    sslContext.init(null, arrayOf(trustManager), java.security.SecureRandom())
                    builder.sslSocketFactory(sslContext.socketFactory, trustManager)
                    android.util.Log.d("OldNetPlay", "OkHttp TLS 1.2 (Conscrypt)")
                } else {
                    builder.sslSocketFactory(TLSSocketFactory(trustManager), trustManager)
                    android.util.Log.d("OldNetPlay", "OkHttp TLS 1.2 (TLSSocketFactory)")
                }
            } catch (e: Exception) {
                android.util.Log.e("OldNetPlay", "TLS配置失败: ${e.message}")
            }
            
            builder.hostnameVerifier { _, _ -> true }
            okHttpClient = builder.build()
        }
        return okHttpClient!!
    }
    
    private fun startOkHttpDownload(url: String, fileName: String) {
        if (!isExternalStorageWritable()) {
            Toast.makeText(this, "存储不可用，无法下载", Toast.LENGTH_SHORT).show()
            return
        }

        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        
        val outFile = File(dir, fileName)
        
        downloadCancelled = false
        
        showDownloadDialog(fileName)
        
        val client = getOkHttpClient()
        val request = Request.Builder().url(url).build()
        
        downloadList.add(0, DownloadItem(fileName, url, System.currentTimeMillis()))
        
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: java.io.IOException) {
                runOnUiThread {
                    downloadDialog?.dismiss()
                    if (!downloadCancelled) {
                        Toast.makeText(this@MainActivity, "下载失败：${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
                android.util.Log.e("OldNetPlay", "OkHttp下载失败: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    runOnUiThread {
                        downloadDialog?.dismiss()
                        Toast.makeText(this@MainActivity, "下载失败：${response.code()}", Toast.LENGTH_SHORT).show()
                    }
                    return
                }

                val body = response.body() ?: return
                val contentLength = body.contentLength()
                val inputStream = body.byteStream()
                saveFileWithProgress(inputStream, outFile, contentLength, fileName)
            }
        })
    }
    
    private fun showDownloadDialog(fileName: String) {
        val view = layoutInflater.inflate(R.layout.download_progress_dialog, null)
        
        val filenameText = view.findViewById<android.widget.TextView>(R.id.download_filename)
        val progressText = view.findViewById<android.widget.TextView>(R.id.download_progress_text)
        val sizeText = view.findViewById<android.widget.TextView>(R.id.download_size_text)
        val speedText = view.findViewById<android.widget.TextView>(R.id.download_speed_text)
        val remainingText = view.findViewById<android.widget.TextView>(R.id.download_remaining_text)
        val progressBar = view.findViewById<android.widget.ProgressBar>(R.id.download_progress_bar)
        val cancelBtn = view.findViewById<android.widget.Button>(R.id.download_cancel_btn)
        
        filenameText.text = fileName
        progressText.text = "0%"
        sizeText.text = "0 KB / 计算中..."
        speedText.text = "速度: 计算中..."
        remainingText.text = "剩余: 计算中..."
        
        downloadDialog = AlertDialog.Builder(this)
            .setView(view)
            .setCancelable(false)
            .create()
        
        cancelBtn.setOnClickListener {
            downloadCancelled = true
            currentDownloadCall?.cancel()
            downloadDialog?.dismiss()
            Toast.makeText(this, "下载已取消", Toast.LENGTH_SHORT).show()
        }
        
        downloadDialog?.window?.setBackgroundDrawableResource(android.R.color.transparent)
        downloadDialog?.show()
    }
    
    private fun updateDownloadProgress(downloaded: Long, total: Long, speed: Long, fileName: String) {
        runOnUiThread {
            if (downloadDialog?.isShowing != true) return@runOnUiThread
            
            val view = downloadDialog?.findViewById<View>(android.R.id.content) ?: return@runOnUiThread
            
            val progressText = downloadDialog?.findViewById<android.widget.TextView>(R.id.download_progress_text)
            val sizeText = downloadDialog?.findViewById<android.widget.TextView>(R.id.download_size_text)
            val speedText = downloadDialog?.findViewById<android.widget.TextView>(R.id.download_speed_text)
            val remainingText = downloadDialog?.findViewById<android.widget.TextView>(R.id.download_remaining_text)
            val progressBar = downloadDialog?.findViewById<android.widget.ProgressBar>(R.id.download_progress_bar)
            
            val progress = if (total > 0) ((downloaded * 100) / total).toInt() else 0
            progressBar?.progress = progress
            progressText?.text = "$progress%"
            
            sizeText?.text = "${formatFileSize(downloaded)} / ${if (total > 0) formatFileSize(total) else "未知"}"
            speedText?.text = "速度: ${formatFileSize(speed)}/s"
            
            if (speed > 0 && total > 0) {
                val remaining = (total - downloaded) / speed
                remainingText?.text = "剩余: ${formatTime(remaining)}"
            } else {
                remainingText?.text = "剩余: 计算中..."
            }
        }
    }
    
    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
            bytes < 1024 * 1024 * 1024 -> String.format("%.1f MB", bytes / (1024.0 * 1024))
            else -> String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024))
        }
    }
    
    private fun formatTime(seconds: Long): String {
        return when {
            seconds < 60 -> "${seconds}秒"
            seconds < 3600 -> "${seconds / 60}分${seconds % 60}秒"
            else -> "${seconds / 3600}时${(seconds % 3600) / 60}分"
        }
    }
    
    private fun saveFileWithProgress(input: InputStream, outFile: File, totalBytes: Long, fileName: String) {
        try {
            val output = FileOutputStream(outFile)
            val buffer = ByteArray(8 * 1024)
            var bytesRead: Int
            var downloaded = 0L
            var lastUpdateTime = System.currentTimeMillis()
            var lastDownloaded = 0L
            var currentSpeed = 0L

            while (input.read(buffer).also { bytesRead = it } != -1) {
                if (downloadCancelled) {
                    output.close()
                    input.close()
                    outFile.delete()
                    return
                }
                
                output.write(buffer, 0, bytesRead)
                downloaded += bytesRead
                
                val currentTime = System.currentTimeMillis()
                val timeDiff = currentTime - lastUpdateTime
                
                if (timeDiff >= 500) {
                    currentSpeed = ((downloaded - lastDownloaded) * 1000) / timeDiff
                    lastDownloaded = downloaded
                    lastUpdateTime = currentTime
                    updateDownloadProgress(downloaded, totalBytes, currentSpeed, fileName)
                }
            }
            
            output.flush()
            output.close()
            input.close()

            runOnUiThread {
                downloadDialog?.dismiss()
                val isApk = fileName.lowercase().endsWith(".apk")
                if (isApk) {
                    Toast.makeText(this, "$fileName 下载完成，正在准备安装...", Toast.LENGTH_LONG).show()
                    android.util.Log.d("OldNetPlay", "APK下载完成，自动触发安装: $fileName")
                    installApk(fileName)
                } else {
                    Toast.makeText(this, "$fileName 下载完成", Toast.LENGTH_SHORT).show()
                }
            }
            
            val builder = NotificationCompat.Builder(this, "download_channel")
                .setContentTitle("下载完成")
                .setContentText(fileName)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
            NotificationManagerCompat.from(this).notify(fileName.hashCode(), builder.build())
            
            android.util.Log.d("OldNetPlay", "OkHttp下载完成: $fileName")

        } catch (e: Exception) {
            runOnUiThread {
                downloadDialog?.dismiss()
                if (!downloadCancelled) {
                    Toast.makeText(this, "下载失败：${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
            android.util.Log.e("OldNetPlay", "保存文件失败: ${e.message}")
        }
    }
    
    private fun isExternalStorageWritable(): Boolean {
        val state = Environment.getExternalStorageState()
        return Environment.MEDIA_MOUNTED == state
    }

    private fun openDownloads() {
        if (downloadList.isEmpty()) {
            Toast.makeText(this, "暂无下载记录", Toast.LENGTH_SHORT).show()
            return
        }

        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = downloadList.size
            override fun getItem(position: Int) = downloadList[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
                val view = convertView ?: layoutInflater.inflate(R.layout.download_item, parent, false)
                val item = downloadList[position]
                
                view.findViewById<android.widget.TextView>(R.id.download_filename).text = item.fileName
                
                val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                val timeStr = dateFormat.format(java.util.Date(item.timestamp))
                view.findViewById<android.widget.TextView>(R.id.download_time).text = timeStr
                
                return view
            }
        }

        val listView = android.widget.ListView(this)
        listView.adapter = adapter
        listView.divider = null

        val dialog = AlertDialog.Builder(this)
            .setTitle("下载记录")
            .setView(listView)
            .setNegativeButton("关闭", null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val item = downloadList[position]
            val isApk = item.fileName.lowercase().endsWith(".apk")
            
            if (isApk) {
                val options = arrayOf("安装 APK", "查看详情", "删除记录")
                AlertDialog.Builder(this)
                    .setTitle(item.fileName)
                    .setItems(options) { _, which ->
                        when (which) {
                            0 -> installApk(item.fileName)
                            1 -> showDownloadDetails(item)
                            2 -> {
                                downloadList.removeAt(position)
                                adapter.notifyDataSetChanged()
                                Toast.makeText(this, "已删除记录", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .show()
            } else {
                AlertDialog.Builder(this)
                    .setTitle("下载详情")
                    .setMessage("文件名：${item.fileName}\n\n下载地址：${item.url}")
                    .setPositiveButton("确定", null)
                    .setNegativeButton("删除记录") { _, _ ->
                        downloadList.removeAt(position)
                        adapter.notifyDataSetChanged()
                        Toast.makeText(this, "已删除记录", Toast.LENGTH_SHORT).show()
                    }
                    .show()
            }
        }

        dialog.show()
    }
    
    private fun showDownloadDetails(item: DownloadItem) {
        AlertDialog.Builder(this)
            .setTitle("下载详情")
            .setMessage("文件名：${item.fileName}\n\n下载地址：${item.url}")
            .setPositiveButton("确定", null)
            .show()
    }
    
    private fun installApk(fileName: String) {
        try {
            val apkFile = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName)
            
            if (!apkFile.exists()) {
                Toast.makeText(this, "APK 文件不存在，请重新下载", Toast.LENGTH_LONG).show()
                return
            }
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!packageManager.canRequestPackageInstalls()) {
                    AlertDialog.Builder(this)
                        .setTitle("需要权限")
                        .setMessage("需要允许安装未知来源应用才能安装 APK。是否前往设置？")
                        .setPositiveButton("去设置") { _, _ ->
                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                            intent.data = Uri.parse("package:$packageName")
                            startActivity(intent)
                        }
                        .setNegativeButton("取消", null)
                        .show()
                    return
                }
            }
            
            val intent = Intent(Intent.ACTION_VIEW)
            val apkUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
            } else {
                Uri.fromFile(apkFile)
            }
            
            intent.setDataAndType(apkUri, "application/vnd.android.package-archive")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "安装 APK 失败: ${e.message}")
            Toast.makeText(this, "安装失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private var downloadCompleteReceiver: BroadcastReceiver? = null

    private fun registerDownloadCompleteReceiver() {
        if (downloadCompleteReceiver != null) return
        downloadCompleteReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = intent.action
                if (DownloadManager.ACTION_DOWNLOAD_COMPLETE != action) return

                val downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                if (downloadId == -1L) return

                try {
                    val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val query = DownloadManager.Query().setFilterById(downloadId)
                    val cursor = dm.query(query) ?: return

                    if (cursor.moveToFirst()) {
                        val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        val uriIndex = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                        val titleIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                        val descIndex = cursor.getColumnIndex(DownloadManager.COLUMN_DESCRIPTION)

                        val status = cursor.getInt(statusIndex)
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            val localUri = if (uriIndex >= 0) cursor.getString(uriIndex) else null
                            val title = if (titleIndex >= 0) cursor.getString(titleIndex) else ""
                            val description = if (descIndex >= 0) cursor.getString(descIndex) else ""

                            val isApk = title.lowercase().endsWith(".apk") ||
                                        description.lowercase().endsWith(".apk") ||
                                        description.contains("application/vnd.android.package-archive", ignoreCase = true) ||
                                        (localUri != null && localUri.lowercase().endsWith(".apk"))

                            if (isApk) {
                                android.util.Log.d("OldNetPlay", "系统下载APK完成: $title, URI: $localUri")
                                if (localUri != null) {
                                    val apkFile = File(Uri.parse(localUri).path ?: "")
                                    if (apkFile.exists()) {
                                        installApkFile(apkFile)
                                    } else {
                                        installApk(title)
                                    }
                                } else {
                                    installApk(title)
                                }
                            }
                        }
                    }
                    cursor.close()
                } catch (e: Exception) {
                    android.util.Log.e("OldNetPlay", "处理系统下载完成广播失败: ${e.message}")
                }
            }
        }
        registerReceiver(downloadCompleteReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        android.util.Log.d("OldNetPlay", "已注册系统下载完成广播监听器")
    }

    private fun unregisterDownloadCompleteReceiver() {
        if (downloadCompleteReceiver != null) {
            try {
                unregisterReceiver(downloadCompleteReceiver)
            } catch (e: Exception) {
                android.util.Log.w("OldNetPlay", "注销下载广播监听器失败: ${e.message}")
            }
            downloadCompleteReceiver = null
        }
    }

    private fun installApkFile(apkFile: File) {
        try {
            if (!apkFile.exists()) {
                Toast.makeText(this, "APK 文件不存在", Toast.LENGTH_LONG).show()
                return
            }

            android.util.Log.d("OldNetPlay", "安装APK: ${apkFile.absolutePath}, 大小: ${apkFile.length()}, 存在: ${apkFile.exists()}")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!packageManager.canRequestPackageInstalls()) {
                    AlertDialog.Builder(this)
                        .setTitle("需要权限")
                        .setMessage("需要允许安装未知来源应用才能安装 APK。是否前往设置？")
                        .setPositiveButton("去设置") { _, _ ->
                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                            intent.data = Uri.parse("package:$packageName")
                            startActivity(intent)
                        }
                        .setNegativeButton("取消", null)
                        .show()
                    return
                }
            }

            val intent = Intent(Intent.ACTION_VIEW)
            val apkUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
            } else {
                Uri.fromFile(apkFile)
            }

            intent.setDataAndType(apkUri, "application/vnd.android.package-archive")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)

        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "安装 APK 失败: ${e.message}")
            Toast.makeText(this, "安装失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTopMenuDialog() {
        val options = arrayOf("添加书签", "分享网址", "回到主页", "关于", "退出浏览器")
        AlertDialog.Builder(this)
            .setTitle("菜单")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> addBookmark()
                    1 -> shareUrl()
                    2 -> loadUrl(homeUrl)
                    3 -> showAboutDialog()
                    4 -> finish()
                }
            }
            .show()
    }

    private fun showBottomMenuDialog() {
        val options = arrayOf("刷新", "主页", "书签", "设置", "关于", "退出")
        AlertDialog.Builder(this)
            .setTitle("菜单")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> xWalkView.reload(XWalkView.RELOAD_NORMAL)
                    1 -> loadUrl(homeUrl)
                    2 -> showBookmarksDialog()
                    3 -> showSettingsDialog()
                    4 -> showAboutDialog()
                    5 -> finish()
                }
            }
            .show()
    }

    private fun shareUrl() {
        val url = urlInput.text.toString()
        val intent = Intent(Intent.ACTION_SEND)
        intent.type = "text/plain"
        intent.putExtra(Intent.EXTRA_TEXT, url)
        intent.putExtra(Intent.EXTRA_SUBJECT, "分享网址")
        startActivity(Intent.createChooser(intent, "分享网址"))
    }

    private fun addBookmark() {
        val url = urlInput.text.toString()
        if (url.isEmpty() || url == homeUrl) {
            Toast.makeText(this, "当前页面无法添加到书签", Toast.LENGTH_SHORT).show()
            return
        }
        
        val title = xWalkView.title ?: url
        
        if (bookmarkList.any { it.url == url }) {
            Toast.makeText(this, "该书签已存在", Toast.LENGTH_SHORT).show()
            return
        }
        
        bookmarkList.add(0, BookmarkItem(title, url))
        Toast.makeText(this, "已添加到书签", Toast.LENGTH_SHORT).show()
    }

    private fun showBookmarksDialog() {
        if (bookmarkList.isEmpty()) {
            Toast.makeText(this, "暂无书签", Toast.LENGTH_SHORT).show()
            return
        }

        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = bookmarkList.size
            override fun getItem(position: Int) = bookmarkList[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
                val view = convertView ?: layoutInflater.inflate(R.layout.history_item, parent, false)
                val item = bookmarkList[position]
                
                view.findViewById<android.widget.TextView>(R.id.history_title).text = item.title
                view.findViewById<android.widget.TextView>(R.id.history_url).text = item.url
                
                return view
            }
        }

        val listView = android.widget.ListView(this)
        listView.adapter = adapter
        listView.divider = android.graphics.drawable.ColorDrawable(0xFF333333.toInt())
        listView.dividerHeight = 1

        val dialog = AlertDialog.Builder(this)
            .setTitle("书签 (长按可编辑/移动)")
            .setView(listView)
            .setNegativeButton("关闭", null)
            .setNeutralButton("清空") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("清空书签")
                    .setMessage("确定要清空所有书签吗？")
                    .setPositiveButton("确定") { _, _ ->
                        bookmarkList.clear()
                        Toast.makeText(this, "书签已清空", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val item = bookmarkList[position]
            AlertDialog.Builder(this)
                .setTitle("打开方式")
                .setItems(arrayOf("在新页面打开", "在此页面打开", "删除书签")) { _, openType ->
                    when (openType) {
                        0 -> {
                            addNewTab(item.url)
                        }
                        1 -> {
                            loadUrl(item.url)
                            dialog.dismiss()
                        }
                        2 -> {
                            bookmarkList.removeAt(position)
                            adapter.notifyDataSetChanged()
                            Toast.makeText(this, "书签已删除", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .show()
        }

        listView.setOnItemLongClickListener { _, _, position, _ ->
            val item = bookmarkList[position]
            val options = mutableListOf<String>()
            options.add("编辑书签")
            if (position > 0) options.add("上移")
            if (position < bookmarkList.size - 1) options.add("下移")
            options.add("删除书签")
            
            AlertDialog.Builder(this)
                .setTitle("更多操作")
                .setItems(options.toTypedArray()) { _, which ->
                    when (options[which]) {
                        "编辑书签" -> editBookmark(position, adapter)
                        "上移" -> moveBookmark(position, -1, adapter)
                        "下移" -> moveBookmark(position, 1, adapter)
                        "删除书签" -> {
                            bookmarkList.removeAt(position)
                            adapter.notifyDataSetChanged()
                            Toast.makeText(this, "书签已删除", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .show()
            true
        }

        dialog.show()
    }
    
    private fun editBookmark(position: Int, adapter: android.widget.BaseAdapter) {
        val item = bookmarkList[position]
        
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(50, 20, 50, 20)
        }

        val titleEdit = android.widget.EditText(this).apply {
            hint = "标题"
            setText(item.title)
        }
        val urlEdit = android.widget.EditText(this).apply {
            hint = "URL"
            setText(item.url)
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
        }

        layout.addView(titleEdit)
        layout.addView(urlEdit)

        AlertDialog.Builder(this)
            .setTitle("编辑书签")
            .setView(layout)
            .setPositiveButton("保存") { _, _ ->
                val newTitle = titleEdit.text.toString().trim()
                val newUrl = urlEdit.text.toString().trim()
                
                if (newTitle.isNotEmpty() && newUrl.isNotEmpty()) {
                    item.title = newTitle
                    item.url = newUrl
                    adapter.notifyDataSetChanged()
                    Toast.makeText(this, "书签已更新", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "标题和URL不能为空", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }
    
    private fun moveBookmark(position: Int, offset: Int, adapter: android.widget.BaseAdapter) {
        val newPos = position + offset
        if (newPos in 0 until bookmarkList.size) {
            val item = bookmarkList.removeAt(position)
            bookmarkList.add(newPos, item)
            adapter.notifyDataSetChanged()
            Toast.makeText(this, if (offset < 0) "已上移" else "已下移", Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearHistory() {
        xWalkView.navigationHistory.clear()
        Toast.makeText(this, "历史记录已清除", Toast.LENGTH_SHORT).show()
    }

    private fun showSettingsDialog() {
        val cssDisabled = isCssDisabled()
        val uaMode = if (isDesktopUa()) "电脑版" else "手机版"
        val bingDebug = sharedPrefs.getBoolean("bing_debug", false)
        val bingDebugText = if (bingDebug) "开启" else "关闭"
        val options = arrayOf(
            "请求页面版本 (当前: $uaMode)",
            if (cssDisabled) "启用CSS样式" else "禁用CSS样式",
            "刷新指示器颜色",
            "Bing调试 (当前: $bingDebugText)",
            "优化说明",
            "清除历史记录",
            "清除缓存",
            "清除快照缓存",
            "清空所有数据（修复旧版本问题）",
            "举报有奖",
            "关于 OldNetPlay"
        )
        AlertDialog.Builder(this)
            .setTitle("设置")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> toggleUserAgent()
                    1 -> toggleCssSetting()
                    2 -> showRefreshColorDialog()
                    3 -> toggleBingDebug()
                    4 -> showOptimizationInfo()
                    5 -> {
                        AlertDialog.Builder(this)
                            .setTitle("清除历史记录")
                            .setMessage("确定要清除所有历史记录吗？")
                            .setPositiveButton("确定") { _, _ ->
                                clearHistory()
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    }
                    6 -> {
                        AlertDialog.Builder(this)
                            .setTitle("清除缓存")
                            .setMessage("确定要清除所有缓存吗？")
                            .setPositiveButton("确定") { _, _ ->
                                clearCache()
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    }
                    7 -> {
                        AlertDialog.Builder(this)
                            .setTitle("清除快照缓存")
                            .setMessage("确定要清除所有标签页快照吗？")
                            .setPositiveButton("确定") { _, _ ->
                                clearSnapshotCache()
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    }
                    8 -> {
                        AlertDialog.Builder(this)
                            .setTitle("清空所有数据")
                            .setMessage("这将清空所有标签页和快照数据，用于修复旧版本的问题。\n\n确定要清空吗？")
                            .setPositiveButton("确定") { _, _ ->
                                clearAllData()
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    }
                    9 -> showReportRewardInfo()
                    10 -> showAboutDialog()
                }
            }
            .show()
    }
    
    private fun showReportRewardInfo() {
        val message = """
【举报有奖】

如果您发现有人在售卖盗版 OldNetPlay，
请协助提供售卖盗版的供应商信息！

协助组织官司，最高可以获得 
2000元 赔偿奖金！

注意：请保存好收据证据单。

━━━━━━━━━━━━━━━━━━━━━━━━

【公益平台声明】

如果您是公益平台，大可放心上架！
只需要署名 thanksplay 原作者信息，
即可安心上架！

━━━━━━━━━━━━━━━━━━━━━━━━

【联系方式】
邮箱：2489742701@qq.com

OldNetPlay 开发组织
2026-2040
        """.trimIndent()
        
        AlertDialog.Builder(this)
            .setTitle("🏆 举报有奖")
            .setMessage(message)
            .setPositiveButton("我知道了", null)
            .show()
    }
    
    private fun toggleBingDebug() {
        val currentValue = sharedPrefs.getBoolean("bing_debug", false)
        sharedPrefs.edit().putBoolean("bing_debug", !currentValue).apply()
        val status = if (!currentValue) "已开启" else "已关闭"
        Toast.makeText(this, "Bing调试$status\n将显示加载次数和拦截信息", Toast.LENGTH_SHORT).show()
    }
    
    private fun toggleBackgroundMode() {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val memoryInfo = android.app.ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val totalMemMB = memoryInfo.totalMem / (1024 * 1024)
        
        if (!multiTabMode && totalMemMB < 512) {
            AlertDialog.Builder(this)
                .setTitle("内存不足")
                .setMessage("您的设备内存较低 (${totalMemMB}MB)，开启后台活动可能导致应用不稳定。\n\n是否仍要开启？")
                .setPositiveButton("仍然开启") { _, _ ->
                    enableBackgroundMode()
                }
                .setNegativeButton("取消", null)
                .show()
        } else {
            multiTabMode = !multiTabMode
            sharedPrefs.edit().putBoolean("multi_tab_mode", multiTabMode).apply()
            
            if (!multiTabMode) {
                cleanupAllTabViews()
            }
            
            Toast.makeText(this, 
                if (multiTabMode) "已开启标签页后台活动" 
                else "已关闭标签页后台活动（节省内存）", 
                Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun enableBackgroundMode() {
        multiTabMode = true
        sharedPrefs.edit().putBoolean("multi_tab_mode", true).apply()
        Toast.makeText(this, "已开启标签页后台活动", Toast.LENGTH_SHORT).show()
    }
    
    private fun cleanupAllTabViews() {
        activeTabs.forEach { (_, view) ->
            try {
                view.onDestroy()
            } catch (e: Exception) {
                android.util.Log.e("OldNetPlay", "清理标签页视图失败: ${e.message}")
            }
        }
        activeTabs.clear()
        tabsList.forEach { it.xWalkView = null }
    }
    
    private fun showRefreshColorDialog() {
        val colors = arrayOf(
            "绿色 (默认)" to "#4CAF50",
            "蓝色" to "#2196F3",
            "红色" to "#F44336",
            "橙色" to "#FF9800",
            "紫色" to "#9C27B0",
            "青色" to "#00BCD4",
            "粉色" to "#E91E63",
            "深灰" to "#607D8B"
        )
        
        val currentColor = getRefreshColor()
        val colorNames = colors.map { it.first }.toTypedArray()
        
        var selectedIndex = colors.indexOfFirst { it.second == currentColor }
        if (selectedIndex < 0) selectedIndex = 0
        
        AlertDialog.Builder(this)
            .setTitle("选择刷新指示器颜色")
            .setSingleChoiceItems(colorNames, selectedIndex) { dialog, which ->
                val selectedColor = colors[which].second
                saveRefreshColor(selectedColor)
                pullToRefreshLayout.setRefreshColorHex(selectedColor)
                Toast.makeText(this, "颜色已更改", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }
    
    private fun getRefreshColor(): String {
        return sharedPrefs.getString("refresh_color", "#4CAF50") ?: "#4CAF50"
    }
    
    private fun saveRefreshColor(color: String) {
        sharedPrefs.edit().putString("refresh_color", color).apply()
    }
    
    private fun clearCache() {
        try {
            if (::xWalkView.isInitialized) {
                xWalkView.clearCache(true)
            }
            deleteDatabase("webview.db")
            deleteDatabase("webviewCache.db")
            cacheDir.deleteRecursively()
            
            val appCacheDir = File(filesDir, "app_cache")
            if (appCacheDir.exists()) {
                appCacheDir.deleteRecursively()
            }
            
            Toast.makeText(this, "缓存已清除", Toast.LENGTH_SHORT).show()
            android.util.Log.d("OldNetPlay", "缓存已清除")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "清除缓存失败: ${e.message}")
            Toast.makeText(this, "清除缓存失败", Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun isCssDisabled(): Boolean {
        return sharedPrefs.getBoolean("css_disabled", false)
    }
    
    // 优化说明：使用更现代的UA避免风控
    // 问题：Chrome/69太旧(2018年)，wv标记被部分网站识别为WebView而区别对待
    // 解决：使用Chrome/120版本号(2023年)，移除wv标记，保留Mobile关键字
    // 注意：Crosswalk实际引擎是Chrome 69，但UA伪装不会影响JS引擎执行
    // 手机版：Android版本 + 现代Chrome版本 + Mobile标记
    private val UA_MOBILE = "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}; ${Build.MODEL}) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    // 电脑版UA：使用相同现代版本
    private val UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    
    private fun getUserAgent(): String {
        val useDesktop = sharedPrefs.getBoolean("desktop_ua", false)
        val ua = if (useDesktop) UA_DESKTOP else UA_MOBILE
        android.util.Log.d("OldNetPlay", "当前UA模式: ${if (useDesktop) "桌面版" else "手机版"} -> $ua")
        return ua
    }
    
    private fun isDesktopUa(): Boolean {
        val useDesktop = sharedPrefs.getBoolean("desktop_ua", false)
        android.util.Log.d("OldNetPlay", "isDesktopUa = $useDesktop")
        return useDesktop
    }
    
    // 优化说明：添加"强制重置为手机版"选项，用于修复缓存导致的桌面版问题
    private fun toggleUserAgent() {
        val options = arrayOf(
            "手机版 (推荐)", "电脑版", "强制重置为手机版并清空Cookie"
        )
        val currentIndex = if (isDesktopUa()) 1 else 0
        AlertDialog.Builder(this)
            .setTitle("请求页面版本")
            .setSingleChoiceItems(options, currentIndex) { dialog, which ->
                when (which) {
                    0, 1 -> {
                        // 正常切换：0=手机版，1=电脑版
                        val useDesktop = (which == 1)
                        setUserAgent(useDesktop)
                        dialog.dismiss()
                    }
                    2 -> {
                        // 强制重置：设置为手机版并清空相关Cookie
                        setUserAgent(false)
                        clearDesktopCookies()
                        Toast.makeText(this, 
                            "已强制重置为手机版并清除Cookie缓存，请重启浏览器生效", 
                            Toast.LENGTH_LONG).show()
                        dialog.dismiss()
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }
    
    private fun setUserAgent(useDesktop: Boolean) {
        sharedPrefs.edit().putBoolean("desktop_ua", useDesktop).apply()
        val ua = if (useDesktop) UA_DESKTOP else UA_MOBILE
        android.util.Log.d("OldNetPlay", "设置UA模式: ${if (useDesktop) "桌面版" else "手机版"} -> $ua")
        
        // 更新RequestInterceptor的UA
        if (::requestInterceptor.isInitialized) {
            requestInterceptor.setUserAgent(ua)
        }
        
        // 只更新UA字符串，viewport设置始终为true让meta viewport生效
        if (::xWalkView.isInitialized) {
            xWalkView.settings.userAgentString = ua
        }
        activeTabs.values.forEach { view ->
            try {
                view.settings.userAgentString = ua
            } catch (_: Exception) {}
        }
        
        // 清除viewport注入标记，让页面刷新后重新注入正确的viewport
        if (::xWalkView.isInitialized) {
            xWalkView.evaluateJavascript(
                "window.__forceMobileViewport = false; window.__forceDesktopViewport = false;",
                null
            )
            // 自动刷新当前页面
            xWalkView.reload(org.xwalk.core.XWalkView.RELOAD_NORMAL)
        }
        
        Toast.makeText(this, 
            if (useDesktop) "已切换为电脑版，正在刷新..." 
            else "已切换为手机版，正在刷新...", 
            Toast.LENGTH_SHORT).show()
    }
    

    private fun clearDesktopCookies() {
        try {
            val cookieManager = android.webkit.CookieManager.getInstance()
            // 清除可能影响UA判断的Cookie
            cookieManager.setCookie(".bing.com", "MUID=; path=/; max-age=0")
            cookieManager.setCookie(".bing.com", "MUIDB=; path=/; max-age=0")
            cookieManager.setCookie("bing.com", "MUID=; path=/; max-age=0")
            cookieManager.setCookie("bing.com", "MUIDB=; path=/; max-age=0")
            cookieManager.setCookie("www.bing.com", "MUID=; path=/; max-age=0")
            cookieManager.setCookie("www.bing.com", "MUIDB=; path=/; max-age=0")
            
            // 清除其他常见网站可能记录桌面偏好的Cookie
            val domains = listOf(
                ".google.com", ".google.com.hk", "google.com",
                ".baidu.com", "baidu.com",
                ".qq.com", "qq.com",
                ".taobao.com", "taobao.com",
                ".alibaba.com", "alibaba.com"
            )
            domains.forEach { domain ->
                cookieManager.setCookie(domain, "m=0; path=/; max-age=0")
                cookieManager.setCookie(domain, "mobile=0; path=/; max-age=0")
                cookieManager.setCookie(domain, "desktop=1; path=/; max-age=0")
            }
            android.util.Log.d("OldNetPlay", "已清除桌面版偏好Cookie")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "清除Cookie失败: ${e.message}")
        }
    }
    
    private fun showOptimizationInfo() {
        val info = """
当前优化状态：

• TLS 1.2 强制启用 — 解决老旧系统无法访问HTTPS站点
• Polyfill 自动注入 — 为旧浏览器补充现代JS API
• CSS 可${if (isCssDisabled()) "禁" else "启"}用 — 控制页面样式加载
• 页面版本 — ${if (isDesktopUa()) "电脑版" else "手机版"}UA
• 内存模式 — ${if (isLowMemoryMode) "低内存(省资源)" else "标准"}
• 网络拦截 — 自动跳过追踪/广告域名加速加载
• 连接池 — 限制5个连接，5分钟空闲回收

优化说明：
老设备(4.1/4.4)的浏览器引擎较旧，许多现代网站使用的JS API(如Promise、fetch、Object.assign等)不被支持。本应用通过OkHttp拦截网络请求，在JS文件加载前自动注入polyfill补丁代码，使老旧引擎也能运行现代网页。同时强制启用TLS 1.2解决老系统HTTPS兼容问题。
        """.trimIndent()
        AlertDialog.Builder(this)
            .setTitle("优化说明")
            .setMessage(info)
            .setPositiveButton("确定", null)
            .show()
    }
    
    private fun toggleCssSetting() {
        val currentValue = isCssDisabled()
        val newValue = !currentValue
        sharedPrefs.edit().putBoolean("css_disabled", newValue).apply()
        
        if (newValue) {
            Toast.makeText(this, "CSS样式已禁用，刷新页面生效", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "CSS样式已启用，刷新页面生效", Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun showSlowLoadDialog() {
        AlertDialog.Builder(this)
            .setTitle("页面加载缓慢")
            .setMessage("检测到页面加载时间较长，可能是由于CSS样式或JavaScript导致。\n\n是否禁用CSS样式以提升性能？")
            .setPositiveButton("禁用CSS") { _, _ ->
                sharedPrefs.edit().putBoolean("css_disabled", true).apply()
                Toast.makeText(this, "CSS已禁用，正在刷新页面...", Toast.LENGTH_SHORT).show()
                xWalkView.reload(XWalkView.RELOAD_NORMAL)
            }
            .setNegativeButton("继续使用") { _, _ ->
            }
            .setNeutralButton("不再提示") { _, _ ->
                sharedPrefs.edit().putBoolean("hide_slow_prompt", true).apply()
            }
            .show()
    }
    
    private fun injectDisableCss() {
        try {
            val script = """
                (function() {
                    try {
                        var styles = document.querySelectorAll('style, link[rel="stylesheet"]');
                        for (var i = 0; i < styles.length; i++) {
                            styles[i].parentNode.removeChild(styles[i]);
                        }
                        var style = document.createElement('style');
                        style.textContent = '* { background: #fff !important; color: #000 !important; font-family: sans-serif !important; } a { color: #00e !important; text-decoration: underline !important; }';
                        var head = document.head || document.getElementsByTagName('head')[0];
                        if (head) {
                            head.appendChild(style);
                        }
                    } catch(e) {}
                })();
            """.trimIndent()
            xWalkView.evaluateJavascript(script, null)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun showAboutDialog() {
        val options = arrayOf("程序信息", "开源信息", "技术特性", "联系方式")
        
        AlertDialog.Builder(this)
            .setTitle("关于 OldNetPlay")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showProgramInfo()
                    1 -> showOpenSourceInfo()
                    2 -> showTechFeatures()
                    3 -> showContactInfo()
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }
    
    private fun showProgramInfo() {
        val message = """
OldNetPlay - 老浏览器互动

版本：1.0.0 (前沿测试版)
开发者：ThanksPlay

【开发初衷】
致力于拯救老手机，
让老手机再能上网一次。

【主要功能】
• 多标签页浏览
• 书签管理
• 历史记录
• 文件下载
• 主页导航

【适配工作】
• 支持 Android 4.1-5.1
• 兼容 TLS 1.2 HTTPS
• JavaScript 语法降级
• Polyfill 兼容层
• 老设备内存优化

【前沿测试版说明】
本版本为测试版本，
可能存在不稳定因素。
如有问题请反馈，感谢！

感谢使用本应用！
        """.trimIndent()
        
        AlertDialog.Builder(this)
            .setTitle("程序信息")
            .setMessage(message)
            .setPositiveButton("确定", null)
            .show()
    }
    
    private fun showOpenSourceInfo() {
        val message = """
【Crosswalk 内核】
版本：23.53.589.4
基于：Chromium 69
许可：BSD 3-Clause
来源：Intel Corporation

【OkHttp】
版本：3.12.13
许可：Apache 2.0
来源：Square Inc.
用途：网络请求拦截、CORS处理

【AndroidX】
许可：Apache 2.0
来源：Google

【Material Components】
版本：1.2.1
许可：Apache 2.0
来源：Google

【Kotlin】
许可：Apache 2.0
来源：JetBrains

【Gson】
许可：Apache 2.0
来源：Google
用途：JSON数据解析

感谢以上开源项目！
        """.trimIndent()
        
        AlertDialog.Builder(this)
            .setTitle("开源信息")
            .setMessage(message)
            .setPositiveButton("确定", null)
            .show()
    }
    
    private fun showTechFeatures() {
        val message = """
【浏览器内核】
Crosswalk 23 (Chromium 69)
支持 ES6+ JavaScript
支持 HTML5 大部分特性

【网络兼容】
• TLS 1.2 强制启用
• HTTPS 证书信任
• HTTP 明文传输支持
• CORS 跨域请求处理
• Cookie 同步管理

【JavaScript 兼容】
• ES6+ 语法自动降级
• Promise/Fetch Polyfill
• 现代数组方法兼容

【网站兼容工作】
• CSS Flexbox 兼容注入
• viewport 视口适配
• 触摸事件优化
• 图片响应式加载
• 文字自动换行处理
• DOM API 兼容补丁
• localStorage 持久化
• sessionStorage 支持
• requestAnimationFrame
• Object.assign/entries
• Array.prototype.includes
• String.prototype.includes
• String.prototype.startsWith
• String.prototype.endsWith
• String.prototype.repeat
• Array.prototype.find
• Array.prototype.findIndex
• Array.prototype.fill
• Object.values/keys

【User-Agent 切换】
• 手机版/电脑版切换
• 自定义 UA 支持
• 网站适配优化

【特殊网站处理】
• Bing 首页刷新拦截
• 加载次数限制保护
• 移动端参数自动添加
• 桌面版 Cookie 清理

【下载模块】
• 系统 DownloadManager
• OkHttp 内置下载
• 断点续传支持
• 进度实时显示

【界面适配】
• Material Design
• 深色主题
• 老设备性能优化
• 低内存模式支持
        """.trimIndent()
        
        AlertDialog.Builder(this)
            .setTitle("技术特性")
            .setMessage(message)
            .setPositiveButton("确定", null)
            .show()
    }
    
    private fun showContactInfo() {
        val message = """
【联系方式】
邮箱：2489742701@qq.com

【反馈建议】
如有 BUG 或建议，
请通过邮箱留言，感谢！

【特别感谢】
感谢所有测试用户的反馈！
感谢开源社区的支持！
        """.trimIndent()
        
        AlertDialog.Builder(this)
            .setTitle("联系方式")
            .setMessage(message)
            .setPositiveButton("确定", null)
            .show()
    }
    
    // 优化说明：CSS修复注入包含flexbox兼容、响应式图片、文字适配
    // 拆除viewport修正——交给WebView设置层处理，避免双重注入导致DOM抖动
    private fun injectCssFixes() {
        try {
            val cssFix = """
                (function() {
                    if (window.__cssFixesInjected) return;
                    window.__cssFixesInjected = true;
                    
                    var style = document.createElement('style');
                    style.textContent = `
                        [style*="flex"] { display: -webkit-box; display: -webkit-flex; display: flex; }
                        [style*="flex-direction: column"] { -webkit-box-orient: vertical; -webkit-flex-direction: column; flex-direction: column; }
                        [style*="flex-direction: row"] { -webkit-box-orient: horizontal; -webkit-flex-direction: row; flex-direction: row; }
                        [style*="justify-content: center"] { -webkit-box-pack: center; -webkit-justify-content: center; justify-content: center; }
                        [style*="justify-content: space-between"] { -webkit-box-pack: justify; -webkit-justify-content: space-between; justify-content: space-between; }
                        [style*="align-items: center"] { -webkit-box-align: center; -webkit-align-items: center; align-items: center; }
                        * { box-sizing: border-box; }
                        img { max-width: 100%; height: auto; }
                        body { word-wrap: break-word; -webkit-text-size-adjust: 100%; }
                    `;
                    document.head.appendChild(style);
                })();
            """
            xWalkView.evaluateJavascript(cssFix, null)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun addToHistory(title: String, url: String) {
        if (url.isNotEmpty() && !historyList.any { it.url == url }) {
            historyList.add(0, HistoryItem(title, url))
            if (historyList.size > 50) {
                historyList.removeAt(historyList.size - 1)
            }
        }
    }

    private fun showHistoryDialog() {
        if (historyList.isEmpty()) {
            Toast.makeText(this, "暂无历史记录", Toast.LENGTH_SHORT).show()
            return
        }

        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = historyList.size
            override fun getItem(position: Int) = historyList[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
                val view = convertView ?: layoutInflater.inflate(R.layout.history_item, parent, false)
                val item = historyList[position]
                
                view.findViewById<android.widget.TextView>(R.id.history_title).text = item.title
                view.findViewById<android.widget.TextView>(R.id.history_url).text = item.url
                
                return view
            }
        }

        val listView = android.widget.ListView(this)
        listView.adapter = adapter
        listView.divider = android.graphics.drawable.ColorDrawable(0xFF333333.toInt())
        listView.dividerHeight = 1

        val dialog = AlertDialog.Builder(this)
            .setTitle("历史记录")
            .setView(listView)
            .setNegativeButton("关闭", null)
            .setNeutralButton("清空") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("清空历史记录")
                    .setMessage("确定要清空所有历史记录吗？")
                    .setPositiveButton("确定") { _, _ ->
                        historyList.clear()
                        Toast.makeText(this, "历史记录已清空", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val item = historyList[position]
            AlertDialog.Builder(this)
                .setTitle("打开方式")
                .setItems(arrayOf("在新页面打开", "在此页面打开")) { _, openType ->
                    when (openType) {
                        0 -> {
                            addNewTab(item.url)
                        }
                        1 -> {
                            loadUrl(item.url)
                            dialog.dismiss()
                        }
                    }
                }
                .show()
        }

        dialog.show()
    }

    private fun checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!checkStoragePermission()) {
                requestStoragePermission()
            }
        }
    }

    private fun checkStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ),
                storagePermissionRequestCode
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == storagePermissionRequestCode) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "存储权限已授予", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "存储权限被拒绝，下载功能可能无法使用。", Toast.LENGTH_LONG).show()
            }
        }
    }

    private var backPressCount = 0
    private var lastBackPressTime = 0L
    private val backPressTimeout = 2000L

    override fun onBackPressed() {
        val currentTime = System.currentTimeMillis()
        
        if (currentTabIndex in 0 until tabsList.size) {
            val currentTab = tabsList[currentTabIndex]
            val canGoBack = if (multiTabMode && currentTab.xWalkView != null) {
                currentTab.xWalkView!!.navigationHistory.canGoBack()
            } else {
                currentTab.navHistoryIndex > 0
            }
            
            if (canGoBack) {
                goBack()
                return
            }
        }
        
        if (currentTime - lastBackPressTime > backPressTimeout) {
            backPressCount = 0
        }
        
        lastBackPressTime = currentTime
        backPressCount++
        
        when (backPressCount) {
            1 -> {
                Toast.makeText(this, "再按两次关闭程序", Toast.LENGTH_SHORT).show()
            }
            2 -> {
                Toast.makeText(this, "再按一次关闭程序", Toast.LENGTH_SHORT).show()
            }
            else -> {
                backPressCount = 0
                super.onBackPressed()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        // 暂停主 XWalkView
        if (::xWalkView.isInitialized) {
            xWalkView.pauseTimers()
            xWalkView.onHide()
        }
        // 暂停所有后台标签页的 XWalkView，停止 JavaScript 定时器和渲染
        activeTabs.forEach { (_, view) ->
            try {
                view.pauseTimers()
                view.onHide()
            } catch (e: Exception) {
                android.util.Log.e("OldNetPlay", "暂停标签页失败: ${e.message}")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 回到前台，取消后台自动销毁定时器
        stopBackgroundKillTimer()
        // 恢复主 XWalkView
        if (::xWalkView.isInitialized) {
            try {
                xWalkView.resumeTimers()
                xWalkView.onShow()

            } catch (e: Exception) {
                android.util.Log.e("OldNetPlay", "恢复主XWalkView失败: ${e.message}")
            }
        }
    }

    override fun onStop() {
        super.onStop()
        
        // 启动后台自动销毁定时器：无WiFi立即销毁，否则10分钟后销毁
        startBackgroundKillTimer()
        
        // 应用退到后台时，销毁所有非当前标签页的 XWalkView 以停止后台活动
        if (multiTabMode && ::xWalkView.isInitialized) {
            val currentTabId = if (currentTabIndex in 0 until tabsList.size) tabsList[currentTabIndex].id else null
            val viewsToRemove = activeTabs.filter { it.key != currentTabId }.keys.toList()
            viewsToRemove.forEach { tabId ->
                activeTabs.remove(tabId)?.let { view ->
                    try {
                        view.onDestroy()
                        android.util.Log.d("OldNetPlay", "后台停止：销毁标签页 $tabId")
                    } catch (e: Exception) {
                        android.util.Log.e("OldNetPlay", "后台停止：销毁标签页失败: ${e.message}")
                    }
                }
            }
            // 清除 tabsList 中对应标签页的 xWalkView 引用
            tabsList.forEach { tab ->
                if (tab.id != currentTabId && tab.id in viewsToRemove) {
                    tab.xWalkView = null
                }
            }
        }
        
        if (::xWalkView.isInitialized && currentTabIndex in 0 until tabsList.size) {
            val currentTab = tabsList[currentTabIndex]
            captureSnapshotBeforeSwitch(currentTab, currentTab.url)
            android.util.Log.d("OldNetPlay", "应用退出前保存快照: ${currentTab.url}")
        }
        
        saveHistory()
        saveBookmarks()
        saveTabs()
    }

    override fun onDestroy() {
        stopBackgroundKillTimer()
        memoryCheckHandler?.removeCallbacksAndMessages(null)
        unregisterDownloadCompleteReceiver()
        // 销毁所有标签页的 XWalkView，彻底释放 Chromium 内核资源
        cleanupAllTabViews()
        if (::xWalkView.isInitialized) {
            xWalkView.onDestroy()
        }
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        android.util.Log.w("OldNetPlay", "onTrimMemory: level=$level")
        when (level) {
            android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                BitmapCache.evictAll()
                requestInterceptor.clearCache()
            }
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                BitmapCache.evictAll()
                requestInterceptor.clearCache()
                if (multiTabMode) {
                    cleanupAllTabViews()
                }
                if (::xWalkView.isInitialized) {
                    xWalkView.clearCache(true)
                }
                System.gc()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (::xWalkView.isInitialized) {
            xWalkView.onActivityResult(requestCode, resultCode, data)
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null && Intent.ACTION_VIEW == intent.action && intent.data != null) {
            loadUrl(intent.data.toString())
        }
    }
    
    private fun saveHistory() {
        try {
            val editor = sharedPrefs.edit()
            val historySet = historyList.map { "${it.title}|||${it.url}" }.toSet()
            editor.putStringSet("history", historySet)
            editor.apply()
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "保存历史记录失败: ${e.message}")
        }
    }
    
    private fun loadHistory() {
        try {
            val historySet = sharedPrefs.getStringSet("history", emptySet()) ?: emptySet()
            historyList.clear()
            historySet.forEach { item ->
                val parts = item.split("|||")
                if (parts.size == 2) {
                    historyList.add(HistoryItem(parts[0], parts[1]))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "加载历史记录失败: ${e.message}")
        }
    }
    
    private fun saveBookmarks() {
        try {
            val editor = sharedPrefs.edit()
            val bookmarkSet = bookmarkList.map { "${it.title}|||${it.url}" }.toSet()
            editor.putStringSet("bookmarks", bookmarkSet)
            editor.apply()
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "保存书签失败: ${e.message}")
        }
    }
    
    private fun loadBookmarks() {
        try {
            val bookmarkSet = sharedPrefs.getStringSet("bookmarks", emptySet()) ?: emptySet()
            bookmarkList.clear()
            bookmarkSet.forEach { item ->
                val parts = item.split("|||")
                if (parts.size == 2) {
                    bookmarkList.add(BookmarkItem(parts[0], parts[1]))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "加载书签失败: ${e.message}")
        }
    }
    
    private fun saveTabs() {
        try {
            val tabsFile = File(filesDir, "tabs_data.json")
            val jsonArray = org.json.JSONArray()
            
            tabsList.forEachIndexed { index, tab ->
                val jsonObj = org.json.JSONObject()
                jsonObj.put("index", index)
                jsonObj.put("id", tab.id)
                jsonObj.put("title", tab.title)
                jsonObj.put("url", tab.url)
                jsonObj.put("initialUrl", tab.initialUrl)
                jsonObj.put("lastAccessTime", tab.lastAccessTime)
                jsonArray.put(jsonObj)
            }
            
            val rootObj = org.json.JSONObject()
            rootObj.put("tabs", jsonArray)
            rootObj.put("currentTabIndex", currentTabIndex)
            rootObj.put("version", 2)
            
            val tempFile = File(filesDir, "tabs_data.json.tmp")
            tempFile.writeText(rootObj.toString())
            
            if (tabsFile.exists()) {
                tabsFile.delete()
            }
            tempFile.renameTo(tabsFile)
            
            android.util.Log.d("OldNetPlay", "标签页已保存: ${tabsList.size} 个, IDs: ${tabsList.map { it.id }}")
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "保存标签页失败: ${e.message}")
        }
    }
    
    private fun loadTabs() {
        try {
            val tabsFile = File(filesDir, "tabs_data.json")
            
            if (!tabsFile.exists()) {
                loadTabsFromLegacyFormat()
                return
            }
            
            val content = tabsFile.readText()
            if (content.isBlank()) {
                android.util.Log.w("OldNetPlay", "标签页文件为空")
                return
            }
            
            val rootObj = org.json.JSONObject(content)
            val jsonArray = rootObj.optJSONArray("tabs")
            
            if (jsonArray == null || jsonArray.length() == 0) {
                android.util.Log.w("OldNetPlay", "标签页数据为空")
                return
            }
            
            tabsList.clear()
            
            for (i in 0 until jsonArray.length()) {
                val jsonObj = jsonArray.getJSONObject(i)
                val id = jsonObj.optString("id", "")
                val title = jsonObj.optString("title", "新标签页")
                val url = jsonObj.optString("url", "")
                val initialUrl = jsonObj.optString("initialUrl", "")
                val lastAccessTime = jsonObj.optLong("lastAccessTime", System.currentTimeMillis())
                
                val validId = if (id.isNotEmpty() && !id.contains("/") && !id.contains(":") && id.length <= 32) {
                    id
                } else {
                    BitmapCache.generateTabId()
                }
                
                val tab = TabItem(
                    title = title,
                    url = url,
                    id = validId,
                    initialUrl = initialUrl,
                    lastAccessTime = lastAccessTime
                )
                tabsList.add(tab)
            }
            
            currentTabIndex = rootObj.optInt("currentTabIndex", 0)
            if (currentTabIndex >= tabsList.size) {
                currentTabIndex = 0
            }
            
            updateTabsCount()
            android.util.Log.d("OldNetPlay", "标签页已加载: ${tabsList.size} 个, 当前: $currentTabIndex, IDs: ${tabsList.map { it.id }}")
            
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "加载标签页失败: ${e.message}")
            loadTabsFromLegacyFormat()
        }
    }
    
    private fun loadTabsFromLegacyFormat() {
        try {
            val tabsSet = sharedPrefs.getStringSet("tabs", emptySet()) ?: emptySet()
            if (tabsSet.isNotEmpty()) {
                tabsList.clear()
                val sortedTabs = tabsSet.mapNotNull { item ->
                    val parts = item.split("|||")
                    when {
                        parts.size >= 4 -> {
                            val index = parts[0].toIntOrNull() ?: return@mapNotNull null
                            var id = parts[1]
                            val title = parts[2]
                            val url = parts[3]
                            
                            if (id.contains("/") || id.contains(":") || id.length > 32) {
                                android.util.Log.w("OldNetPlay", "检测到旧格式ID，生成新ID: $id")
                                id = BitmapCache.generateTabId()
                            }
                            
                            val tab = TabItem(title = title, url = url, id = id)
                            Pair(index, tab)
                        }
                        parts.size >= 3 -> {
                            val index = parts[0].toIntOrNull() ?: return@mapNotNull null
                            var id = parts[1]
                            val title = parts[2]
                            
                            if (id.contains("/") || id.contains(":") || id.length > 32) {
                                id = BitmapCache.generateTabId()
                            }
                            
                            Pair(index, TabItem(title = title, url = "", id = id))
                        }
                        parts.size >= 2 -> {
                            Pair(tabsList.size, TabItem(title = parts[0], url = parts[1]))
                        }
                        else -> null
                    }
                }.sortedBy { it.first }
                
                sortedTabs.forEach { (_, tab) ->
                    tabsList.add(tab)
                }
                
                currentTabIndex = sharedPrefs.getInt("currentTabIndex", 0)
                if (currentTabIndex >= tabsList.size) {
                    currentTabIndex = 0
                }
                updateTabsCount()
                android.util.Log.d("OldNetPlay", "标签页已从旧格式加载: ${tabsList.size} 个, 当前: $currentTabIndex")
                
                saveTabs()
                
                val editor = sharedPrefs.edit()
                editor.remove("tabs")
                editor.remove("currentTabIndex")
                editor.apply()
            }
        } catch (e: Exception) {
            android.util.Log.e("OldNetPlay", "加载旧格式标签页失败: ${e.message}")
        }
    }
}
