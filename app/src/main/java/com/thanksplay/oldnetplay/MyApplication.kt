package com.thanksplay.oldnetplay

import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.util.Log
import androidx.multidex.MultiDex
import org.conscrypt.Conscrypt
import java.lang.reflect.Field
import java.net.URL
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class MyApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // 【重要】在 Crosswalk 初始化之前注入 Chromium 命令行参数
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // 这是最早的时机，必须在 MultiDex.install 之前
        // 因为 Crosswalk 可能在 MultiDex 安装过程中初始化
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        injectChromiumCommandLineFlagsEarly()
        
        disableAssertionsEarly()
        MultiDex.install(this)
    }
    
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 在 Application 启动时注入 Chromium 命令行参数
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 问题：Crosswalk 的 shouldInterceptLoadRequest 没有被调用
    // 原因：可能是 patched 版本的问题
    // 解决：通过 --disable-web-security 禁用 CORS 检查
    // 
    // 注意：必须在 Crosswalk 初始化之前调用
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    private fun injectChromiumCommandLineFlagsEarly() {
        try {
            val clazz = Class.forName("org.chromium.base.CommandLine")
            
            // 尝试获取实例
            val getInstanceMethod = clazz.getDeclaredMethod("getInstance")
            getInstanceMethod.isAccessible = true
            val instance = getInstanceMethod.invoke(null)
            
            if (instance != null) {
                val appendSwitchMethod = clazz.getDeclaredMethod("appendSwitch", String::class.java)
                appendSwitchMethod.isAccessible = true
                
                // 关闭同源策略检查——解决CORS跨域封锁
                appendSwitchMethod.invoke(instance, "disable-web-security")
                Log.w("OldNetPlay", "MyApplication: 已注入--disable-web-security")
                
                // 忽略证书错误
                appendSwitchMethod.invoke(instance, "ignore-certificate-errors")
                Log.w("OldNetPlay", "MyApplication: 已注入--ignore-certificate-errors")
            } else {
                // 如果实例为 null，尝试初始化
                try {
                    val initMethod = clazz.getDeclaredMethod("init")
                    initMethod.isAccessible = true
                    initMethod.invoke(null)
                    
                    // 再次获取实例
                    val newInstance = getInstanceMethod.invoke(null)
                    if (newInstance != null) {
                        val appendSwitchMethod = clazz.getDeclaredMethod("appendSwitch", String::class.java)
                        appendSwitchMethod.isAccessible = true
                        
                        appendSwitchMethod.invoke(newInstance, "disable-web-security")
                        Log.w("OldNetPlay", "MyApplication: 初始化后注入--disable-web-security")
                        
                        appendSwitchMethod.invoke(newInstance, "ignore-certificate-errors")
                        Log.w("OldNetPlay", "MyApplication: 初始化后注入--ignore-certificate-errors")
                    }
                } catch (e: Exception) {
                    Log.w("OldNetPlay", "MyApplication: CommandLine初始化失败: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.w("OldNetPlay", "MyApplication: CommandLine反射失败: ${e.message}")
        }
    }
    
    override fun onCreate() {
        super.onCreate()
        installConscrypt()
        setupCrashHandler()
        
        Thread {
            disableChromiumAssertions()
            trustAllCertificates()
        }.start()
    }
    
    private fun installConscrypt() {
        try {
            if (Build.VERSION.SDK_INT >= 19) {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
                val provider = Security.getProvider("Conscrypt")
                if (provider != null) {
                    Log.d("OldNetPlay", "Conscrypt已安装，版本: ${provider.version}")
                }
            } else {
                Log.d("OldNetPlay", "API < 19，跳过Conscrypt安装，使用TLSSocketFactory")
            }
        } catch (e: Exception) {
            Log.e("OldNetPlay", "安装Conscrypt失败: ${e.message}")
        }
    }
    
    private fun disableAssertionsEarly() {
        try {
            System.setProperty("java.assertions.disabled", "true")
        } catch (e: Exception) {
            Log.e("OldNetPlay", "设置断言禁用属性失败: ${e.message}")
        }
    }
    
    private fun disableChromiumAssertions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            try {
                val clazz = Class.forName("org.chromium.base.ApiCompatibilityUtils")
                
                try {
                    val field: Field = clazz.getDeclaredField("ASSERTIONS_DISABLED")
                    field.isAccessible = true
                    
                    val modifiersField = Field::class.java.getDeclaredField("accessFlags")
                    modifiersField.isAccessible = true
                    modifiersField.setInt(field, field.modifiers and 0xFFFFFFBF.toInt())
                    
                    field.set(null, true)
                    Log.d("OldNetPlay", "已禁用ApiCompatibilityUtils断言")
                } catch (e: NoSuchFieldException) {
                    Log.w("OldNetPlay", "ASSERTIONS_DISABLED 字段不存在")
                } catch (e: Exception) {
                    Log.e("OldNetPlay", "设置ASSERTIONS_DISABLED失败: ${e.message}")
                }
                
            } catch (e: Exception) {
                Log.e("OldNetPlay", "禁用断言失败: ${e.message}")
            }
        }
    }
    
    private fun trustAllCertificates() {
        try {
            val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            })
            
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, trustAllCerts, SecureRandom())
            
            SSLContext.setDefault(sslContext)
            
            HttpsURLConnection.setDefaultSSLSocketFactory(sslContext.socketFactory)
            
            HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
            
            try {
                val defaultSSLSocketFactory = javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory()
                Log.d("OldNetPlay", "默认SSLSocketFactory: $defaultSSLSocketFactory")
            } catch (e: Exception) {
                Log.w("OldNetPlay", "获取默认SSLSocketFactory失败: ${e.message}")
            }
            
            Log.d("OldNetPlay", "已设置信任所有SSL证书")
        } catch (e: Exception) {
            Log.e("OldNetPlay", "设置SSL信任失败: ${e.message}")
        }
        
        try {
            val x509UtilClass = Class.forName("org.chromium.net.X509Util")
            
            try {
                val setDisableMethod = x509UtilClass.getDeclaredMethod("setDisableNativeCodeForTest", Boolean::class.java)
                setDisableMethod.isAccessible = true
                setDisableMethod.invoke(null, true)
                Log.d("OldNetPlay", "MyApplication: 已禁用X509Util原生代码验证")
            } catch (e: Exception) {
                Log.w("OldNetPlay", "MyApplication: setDisableNativeCodeForTest方法调用失败: ${e.message}")
            }
            
            try {
                val disableField = x509UtilClass.getDeclaredField("sDisableNativeCodeForTest")
                disableField.isAccessible = true
                disableField.set(null, true)
                Log.d("OldNetPlay", "MyApplication: 已设置sDisableNativeCodeForTest字段为true")
            } catch (e: Exception) {
                Log.w("OldNetPlay", "MyApplication: 设置sDisableNativeCodeForTest字段失败: ${e.message}")
            }
            
            try {
                val trustManagerField = x509UtilClass.getDeclaredField("sDefaultTrustManager")
                trustManagerField.isAccessible = true
                
                val trustAllCerts = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
                }
                
                trustManagerField.set(null, trustAllCerts)
                Log.d("OldNetPlay", "MyApplication: 已替换sDefaultTrustManager")
            } catch (e: Exception) {
                Log.w("OldNetPlay", "MyApplication: 替换sDefaultTrustManager失败: ${e.message}")
            }
            
            try {
                val sTrustManagerField = x509UtilClass.getDeclaredField("sTrustManager")
                sTrustManagerField.isAccessible = true
                
                val trustAllCerts = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
                }
                
                sTrustManagerField.set(null, trustAllCerts)
                Log.d("OldNetPlay", "MyApplication: 已替换sTrustManager")
            } catch (e: Exception) {
                Log.w("OldNetPlay", "MyApplication: 替换sTrustManager失败: ${e.message}")
            }
            
        } catch (e: Exception) {
            Log.e("OldNetPlay", "MyApplication: 设置X509Util失败: ${e.message}")
            e.printStackTrace()
        }
        
        try {
            val trustManagerFactoryClass = Class.forName("javax.net.ssl.TrustManagerFactory")
            val getDefaultAlgorithmMethod = trustManagerFactoryClass.getDeclaredMethod("getDefaultAlgorithm")
            val defaultAlgorithm = getDefaultAlgorithmMethod.invoke(null) as String
            Log.d("OldNetPlay", "TrustManagerFactory默认算法: $defaultAlgorithm")
            
            val trustManagerFactory = javax.net.ssl.TrustManagerFactory.getInstance(defaultAlgorithm)
            trustManagerFactory.init(null as java.security.KeyStore?)
            Log.d("OldNetPlay", "TrustManagerFactory初始化完成")
        } catch (e: Exception) {
            Log.w("OldNetPlay", "TrustManagerFactory处理失败: ${e.message}")
        }
    }
    
    private fun setupCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e("OldNetPlay", "捕获到未处理异常: ${throwable.javaClass.simpleName}", throwable)
            
            if (throwable is AssertionError) {
                Log.e("OldNetPlay", "捕获到AssertionError，阻止崩溃")
                return@setDefaultUncaughtExceptionHandler
            }
            
            if (throwable is RuntimeException && throwable.message?.contains("AssertionError") == true) {
                Log.e("OldNetPlay", "捕获到包含AssertionError的RuntimeException，阻止崩溃")
                return@setDefaultUncaughtExceptionHandler
            }
            
            val stackTrace = throwable.stackTrace
            if (stackTrace.any { 
                it.className.contains("ApiCompatibilityUtils") || 
                it.className.contains("XWalkUIClientInternal") ||
                it.className.contains("setTaskDescription") ||
                it.className.contains("setStatusBarColor")
            }) {
                Log.e("OldNetPlay", "捕获到Crosswalk内部错误，阻止崩溃")
                return@setDefaultUncaughtExceptionHandler
            }
            
            if (throwable is NoSuchMethodError) {
                Log.e("OldNetPlay", "捕获到NoSuchMethodError: ${throwable.message}")
                return@setDefaultUncaughtExceptionHandler
            }
            
            if (throwable is Resources.NotFoundException) {
                val message = throwable.message ?: ""
                if (message.contains("vector") || message.contains("drawable")) {
                    Log.e("OldNetPlay", "捕获到Vector Drawable资源错误，阻止崩溃: $message")
                    return@setDefaultUncaughtExceptionHandler
                }
            }
            
            val cause = throwable.cause
            if (cause is AssertionError) {
                Log.e("OldNetPlay", "捕获到AssertionError作为原因，阻止崩溃")
                return@setDefaultUncaughtExceptionHandler
            }
            
            if (cause is Resources.NotFoundException) {
                val message = cause.message ?: ""
                if (message.contains("vector") || message.contains("drawable")) {
                    Log.e("OldNetPlay", "捕获到Vector Drawable资源错误(cause)，阻止崩溃: $message")
                    return@setDefaultUncaughtExceptionHandler
                }
            }
            
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
