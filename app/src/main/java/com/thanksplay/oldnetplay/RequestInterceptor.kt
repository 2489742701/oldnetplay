package com.thanksplay.oldnetplay

import android.content.Context
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xwalk.core.XWalkResourceClient
import org.xwalk.core.XWalkView
import org.xwalk.core.XWalkWebResourceRequest
import org.xwalk.core.XWalkWebResourceResponse
import java.io.ByteArrayInputStream
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * 请求拦截器 - 解决 Crosswalk 内核的 CORS 跨域问题
 * 
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 【问题背景】
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * Crosswalk (Chromium 69) 内核在加载某些网站时，会遇到 CORS 跨域限制。
 * 例如：bing.com 页面会加载 r.bing.com 的 JS/CSS 资源，由于跨域被浏览器阻止。
 * 
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 【解决方案】
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 通过 OkHttp 代理加载这些跨域资源，绑过浏览器的 CORS 检查。
 * 浏览器认为这些资源是"同源"的，就不会阻止加载。
 * 
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 【无限刷新 Bug 修复记录】
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 日期：2026-05-01
 * 问题：Bing 页面无限刷新
 * 原因：OkHttp 代理请求时没有带上 WebView 的 Cookie
 *       - 现代 SPA 网站（如 Bing）有严格的状态同步机制
 *       - OkHttp 发起的请求默认不带 WebView 里的 Cookie
 *       - 服务器收到无 Cookie 的请求，判定为"未登录/非法会话"，返回错误
 *       - 前端脚本收到错误后执行 location.reload() 刷新页面
 *       - 刷新后 OkHttp 又不带 Cookie，服务器又报错，形成死循环
 * 
 * 修复：
 *   1. 请求前：从 WebView 取出 Cookie 喂给 OkHttp（同步身份状态）
 *   2. 响应后：把服务器的 Set-Cookie 塞回给 WebView（同步新状态）
 * 
 * 比喻：
 *   - WebView = 你自己（有餐厅 VIP 卡）
 *   - OkHttp = 你雇的跑腿（之前没带 VIP 卡）
 *   - 服务器 = 餐厅（需要验证身份）
 *   - Cookie = VIP 卡（身份凭证）
 *   - 修复前：跑腿没带卡，被餐厅轰出来，你让他重试，又被轰出来...
 *   - 修复后：把你的卡交给跑腿，餐厅认了，给你上菜
 * 
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 【性能优化】
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 1. 只拦截白名单域名的 JS/CSS，避免不必要的网络请求
 * 2. 跳过非核心资源（通知、分析、广告等），减少性能开销
 * 3. 不拦截 HTML，因为 HTML 拦截开销大且无实际作用
 * 4. 设置每分钟拦截上限，防止过度拦截导致卡顿
 * 
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 【Gzip 预压缩文件修复记录】
 * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 * 日期：2026-05-01
 * 问题：.gz.js 文件报语法错误 "Uncaught SyntaxError: Unexpected token ("
 * 原因：Bing 使用预压缩的 .gz.js / .gz.css 文件
 *       - 这些文件本身就是 Gzip 格式，不是通过 Content-Encoding 传输的
 *       - OkHttp 只会自动解压 Content-Encoding: gzip 的响应
 *       - 预压缩文件没有被解压，二进制数据被当作 JS 执行
 * 
 * 修复：
 *   1. 检测 Gzip 魔术数字（前两个字节 0x1f 0x8b）
 *   2. 如果是 Gzip，使用 GZIPInputStream 手动解压
 *   3. 从 SKIP_PATHS 中移除 "/rp/"，因为 Bing 的预压缩资源在这个路径下
 * 
 * 注意：不要手动设置 Accept-Encoding 头！
 *       OkHttp 会自动处理，手动设置会导致传输压缩无法自动解压
 */
class RequestInterceptor(private val context: Context) {

    private val TAG = "RequestInterceptor"

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 常量配置
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    
    // 最大拦截文件大小：1MB
    // Bing 的核心 JS 文件（如 vmMejd4hqYlY3v3JLTeBdY9HzYY.gz.js）约 565KB
    // 需要设置足够大才能拦截这些核心文件
    private val MAX_INTERCEPT_SIZE = 1024 * 1024
    
    // 同一 URL 最大拦截次数：1次
    // 超过此次数后直接拒绝，防止无限重试
    private val MAX_INTERCEPT_COUNT_PER_URL = 1
    
    // URL 拦截计数器：记录每个 URL 被拦截的次数
    private val urlInterceptCount = mutableMapOf<String, Int>()
    
    // 拦截计数器：用于限制每分钟的拦截次数
    private var interceptCount = 0
    private var lastResetTime = System.currentTimeMillis()
    
    // 每分钟最大拦截次数：300次
    // 原因：防止页面加载时大量拦截请求导致卡顿
    private val MAX_INTERCEPTS_PER_MINUTE = 300
    
    // 当前 User-Agent：用于在拦截请求时保持 UA 一致
    private var currentUserAgent: String = ""
    
    /**
     * 设置 User-Agent
     * 在 MainActivity 切换 UA 模式时调用，确保拦截请求使用相同的 UA
     */
    fun setUserAgent(ua: String) {
        currentUserAgent = ua
    }
    
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 跳过拦截的路径模式列表
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 这些路径的资源不需要拦截，原因：
    // 1. 非核心功能：通知、账户、小部件等
    // 2. 数据格式：JSON、XML 等不是 JS/CSS
    // 3. 字体文件：woff/woff2/ttf 不受 CORS 影响显示
    // 4. 追踪/分析：拦截这些没有意义，反而增加开销
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    private val SKIP_PATHS = listOf(
        // Bing 非核心路径
        "/notifications/",   // 通知服务
        "/identity/",        // 身份认证
        "/account/",         // 账户管理
        "/fd/",              // 反馈
        // 注意：移除了 "/rp/"，因为 Bing 的 .gz.js/.gz.css 预压缩资源在这个路径下
        // 这些资源需要拦截并解压，否则会出现语法错误
        "/browser/",         // 浏览器检测
        "/safe/",            // 安全检测
        "/widget/",          // 小部件
        "/preview/",         // 预览
        "/images/search?",   // 图片搜索
        "/videos/search?",   // 视频搜索
        "/news/search?",     // 新闻搜索
        
        // 请求参数标识
        "bnptrigger=",       // Bing 通知触发器
        "iid=",              // 实例 ID
        
        // 数据格式
        "ajax",              // AJAX 请求
        "json",              // JSON 数据
        "api/",              // API 接口
        
        // 追踪/分析
        "ping",              // 心跳检测
        "beacon",            // 数据上报
        "telemetry",         // 遥测
        "analytics",         // 分析
        "tracker",           // 追踪器
        "pixel",             // 追踪像素
        
        // 文件格式
        ".json?",            // JSON 文件
        ".xml?",             // XML 文件
        ".woff",             // Web 字体
        ".woff2",            // Web 字体
        ".ttf",              // TrueType 字体
        ".eot",              // EOT 字体
        
        // 第三方追踪服务
        "google-analytics",      // Google 分析
        "googletagmanager",      // Google 标签管理
        "googlesyndication",     // Google 广告
        "doubleclick",           // DoubleClick 广告
        "facebook.net",          // Facebook SDK
        "sentry.io",             // 错误追踪
        "hotjar"                 // 用户行为分析
    )
    
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // CORS 白名单域名列表
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 只拦截这些域名的 JS/CSS 资源，原因：
    // 1. 这些域名经常有跨域资源加载需求
    // 2. 拦截其他域名没有意义，只会增加开销
    // 
    // 例如：bing.com 会加载 r.bing.com 的 JS/CSS
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    private val CORS_WHITELIST = listOf(
        // Bing 系列
        "bing.com",          // Bing 主站
        "r.bing.com",        // Bing 资源服务器（主要 CORS 问题来源）
        
        // Google 系列
        "google.com",        // Google 主站
        "googleapis.com",    // Google API
        "gstatic.com",       // Google 静态资源
        
        // 百度系列
        "baidu.com",         // 百度主站
        "bdstatic.com",      // 百度静态资源
        
        // 腾讯系列
        "qq.com",            // QQ 主站
        "tencent.com",       // 腾讯主站
        
        // 阿里系列
        "taobao.com",        // 淘宝主站
        "alicdn.com",        // 阿里 CDN
        
        // GitHub
        "github.com",            // GitHub 主站
        "githubusercontent.com", // GitHub 资源
        
        // AGE动漫系列
        "agedm.io",              // AGE动漫主站
        "age-dm.com",            // AGE动漫镜像
        "aiqingyu1314.com",      // AGE动漫CDN
        "aqdstatic.com",         // AGE动漫静态资源
        "ejtsyc.com",            // AGE动漫解析接口
        
        // 字节跳动系列（AGE动漫使用的CDN）
        "byteimg.com",           // 字节跳动图片CDN
        "pstatp.com",            // 字节跳动静态资源
        "toutiaoimg.com",        // 头条图片
        "bdxiguaimg.com"         // 西瓜视频图片
    )

    /**
     * 检查 URL 是否应该跳过拦截
     * @param url 请求的 URL
     * @return true 表示跳过拦截，false 表示可以拦截
     */
    private fun shouldSkipIntercept(url: String): Boolean {
        val lower = url.lowercase()
        // 检查 URL 是否包含任何跳过路径
        if (SKIP_PATHS.any { lower.contains(it) }) return true
        return false
    }
    
    /**
     * 检查 URL 是否在 CORS 白名单中
     * @param url 请求的 URL
     * @return true 表示在白名单中，需要拦截代理
     */
    private fun isCorsWhitelisted(url: String): Boolean {
        val lower = url.lowercase()
        return CORS_WHITELIST.any { lower.contains(it) }
    }

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // OkHttp 客户端配置
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    
    /**
     * OkHttp 客户端（懒加载）
     * 
     * 配置说明：
     * - 连接超时：5秒
     * - 读取超时：10秒
     * - 写入超时：5秒
     * - 连接池：3个连接，保持5分钟
     * - TLS 1.2：解决 Android 4.x 的 HTTPS 兼容问题
     * - 信任所有证书：解决证书验证问题
     */
    private val okHttpClient: OkHttpClient by lazy {
        buildOkHttpClient()
    }

    /**
     * 构建 OkHttp 客户端
     * 
     * 关键配置：
     * 1. TLS 1.2 支持：Android 4.x 默认只支持 TLS 1.0，需要手动启用 TLS 1.2
     * 2. 信任所有证书：避免证书验证失败导致的请求失败
     * 3. 超时设置：避免请求卡住影响页面加载
     */
    private fun buildOkHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(okhttp3.ConnectionPool(3, 5, java.util.concurrent.TimeUnit.MINUTES))
            .cache(null)  // 不使用缓存，避免缓存问题

        try {
            // 创建信任所有证书的 TrustManager
            val trustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            }

            // Android 4.4+ 使用 Conscrypt 提供 TLS 1.2
            if (android.os.Build.VERSION.SDK_INT >= 19) {
                try {
                    val sslContext = SSLContext.getInstance("TLSv1.2")
                    sslContext.init(null, arrayOf(trustManager), SecureRandom())
                    builder.sslSocketFactory(sslContext.socketFactory, trustManager)
                    Log.d(TAG, "OkHttp TLS 1.2 (Conscrypt)")
                } catch (e: Exception) {
                    // Conscrypt 失败，使用自定义 TLSSocketFactory
                    Log.e(TAG, "Conscrypt TLS失败，回退TLSSocketFactory", e)
                    builder.sslSocketFactory(TLSSocketFactory(trustManager), trustManager)
                }
            } else {
                // Android 4.4 以下使用自定义 TLSSocketFactory
                try {
                    builder.sslSocketFactory(TLSSocketFactory(trustManager), trustManager)
                    Log.d(TAG, "OkHttp TLS 1.2 (TLSSocketFactory)")
                } catch (e: Exception) {
                    Log.e(TAG, "TLS配置失败", e)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "TLS配置失败", e)
        }

        // 信任所有主机名
        builder.hostnameVerifier { _, _ -> true }

        return builder.build()
    }

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 拦截请求入口
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

    /**
     * 拦截请求入口（字符串 URL 版本）
     * 
     * 工作流程：
     * 1. 检查是否应该跳过拦截（非核心资源）
     * 2. 检查是否在 CORS 白名单中
     * 3. 根据 URL 后缀判断资源类型
     * 4. 调用对应的拦截方法
     * 
     * @param view XWalkView 实例
     * @param url 请求的 URL
     * @return 拦截后的响应，null 表示不拦截
     */
    fun shouldInterceptLoadRequest(view: XWalkView, url: String): android.webkit.WebResourceResponse? {
        // 快速跳过非核心资源
        if (shouldSkipIntercept(url)) {
            Log.d(TAG, "跳过非核心资源: ${url.take(80)}")
            return null
        }
        
        val lowerUrl = url.lowercase()

        // 只拦截白名单域名的 JS/CSS（解决 CORS 问题）
        if (!isCorsWhitelisted(url)) {
            Log.d(TAG, "不在白名单: ${url.take(80)}")
            return null
        }

        // 检查是否为 JS 文件
        if (lowerUrl.endsWith(".js") || lowerUrl.contains(".js?") || lowerUrl.endsWith(".mjs")) {
            Log.w(TAG, "拦截JS: ${url.take(80)}")
            return interceptResource(view, url, "application/javascript")
        }

        // 检查是否为 CSS 文件
        if (lowerUrl.endsWith(".css") || lowerUrl.contains(".css?")) {
            Log.w(TAG, "拦截CSS: ${url.take(80)}")
            return interceptResource(view, url, "text/css")
        }

        // 不拦截 HTML，性能开销太大且无实际作用
        // HTML 的 CORS 问题不影响页面显示
        return null
    }

    /**
     * 拦截请求入口（XWalkWebResourceRequest 版本）
     * 
     * 与字符串版本功能相同，但返回 XWalkWebResourceResponse 类型
     * 用于 XWalkView 的资源拦截回调
     */
    fun shouldInterceptLoadRequest(view: XWalkView, request: XWalkWebResourceRequest): XWalkWebResourceResponse? {
        val url = request.url?.toString() ?: return null
        
        // 快速跳过非核心资源
        if (shouldSkipIntercept(url)) return null
        
        // 只拦截白名单域名的 JS/CSS
        if (!isCorsWhitelisted(url)) return null
        
        val lowerUrl = url.lowercase()

        // 拦截 JS 文件
        if (lowerUrl.endsWith(".js") || lowerUrl.contains(".js?") || lowerUrl.endsWith(".mjs")) {
            val webResponse = interceptResource(view, url, "application/javascript") ?: return null
            return XWalkResourceClient(view).createXWalkWebResourceResponse(
                webResponse.mimeType ?: "application/javascript",
                webResponse.encoding ?: "UTF-8",
                webResponse.data
            )
        }

        // 拦截 CSS 文件
        if (lowerUrl.endsWith(".css") || lowerUrl.contains(".css?")) {
            val webResponse = interceptResource(view, url, "text/css") ?: return null
            return XWalkResourceClient(view).createXWalkWebResourceResponse(
                webResponse.mimeType ?: "text/css",
                webResponse.encoding ?: "UTF-8",
                webResponse.data
            )
        }

        return null
    }

    /**
     * 检查是否应该限流
     * 
     * 限流机制：
     * - 每分钟最多拦截 300 次请求
     * - 超过限制后，后续请求直接跳过拦截
     * - 每分钟重置计数器
     * 
     * @return true 表示应该限流，false 表示可以继续拦截
     */
    private fun shouldThrottle(): Boolean {
        val now = System.currentTimeMillis()
        // 每分钟重置计数器
        if (now - lastResetTime > 60000) {
            interceptCount = 0
            lastResetTime = now
        }
        // 检查是否超过限制
        if (interceptCount >= MAX_INTERCEPTS_PER_MINUTE) return true
        interceptCount++
        return false
    }

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // 核心代理方法 - 带 Cookie 同步
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

    /**
     * 统一资源拦截代理（带 Cookie 同步）
     * 
     * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
     * 【核心修复：Cookie 同步 - 解决无限刷新问题】
     * ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
     * 
     * 问题：OkHttp 代理请求时没有带上 WebView 的 Cookie
     * 
     * 流程图：
     * ┌─────────────────────────────────────────────────────────────────────────┐
     * │                    修复前（无限刷新死循环）                               │
     * ├─────────────────────────────────────────────────────────────────────────┤
     * │  WebView ──请求──> OkHttp ──无Cookie请求──> 服务器                        │
     * │                                        ↓                                │
     * │                                   服务器返回错误                          │
     * │                                        ↓                                │
     * │  前端脚本执行 location.reload()                                         │
     * │                                        ↓                                │
     * │  WebView ──请求──> OkHttp ──无Cookie请求──> 服务器                        │
     * │                                        ↓                                │
     * │                                   服务器返回错误                          │
     * │                                        ↓                                │
     * │                                   无限循环...                            │
     * └─────────────────────────────────────────────────────────────────────────┘
     * 
     * ┌─────────────────────────────────────────────────────────────────────────┐
     * │                    修复后（Cookie 同步）                                 │
     * ├─────────────────────────────────────────────────────────────────────────┤
     * │  1. 请求前：WebView Cookie ──同步──> OkHttp 请求头                       │
     * │  2. OkHttp 带着 Cookie 请求服务器                                        │
     * │  3. 服务器验证通过，返回正常数据                                          │
     * │  4. 响应后：服务器 Set-Cookie ──同步──> WebView                          │
     * │  5. 页面正常显示，不再刷新                                                │
     * └─────────────────────────────────────────────────────────────────────────┘
     * 
     * @param view XWalkView 实例
     * @param url 资源的 URL
     * @param mimeType 资源的 MIME 类型
     * @return 拦截后的响应，null 表示不拦截或拦截失败
     */
    private fun interceptResource(view: XWalkView, url: String, mimeType: String): android.webkit.WebResourceResponse? {
        // 检查限流
        if (shouldThrottle()) return null
        
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // 检查 URL 拦截次数：同一 URL 最多拦截 1 次
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // 问题：某些 URL 会被无限重试（如 vmMejd4hqYlY3v3JLTeBdY9HzYY.gz.js 被加载 7 次）
        // 原因：拦截返回的内容有问题，导致页面不断重试
        // 解决：限制同一 URL 的拦截次数，超过 1 次后直接拒绝，让浏览器自己处理
        // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        // 注意：使用 containsKey/get 而不是 getOrDefault，因为 Android 4.1 不支持 getOrDefault
        val count = if (urlInterceptCount.containsKey(url)) urlInterceptCount[url]!! else 0
        if (count >= MAX_INTERCEPT_COUNT_PER_URL) {
            Log.w(TAG, "URL拦截次数超限(${count}次): ${url.take(50)}... 拒绝拦截")
            return null  // 超过限制，不再拦截，让浏览器自己处理
        }
        urlInterceptCount[url] = count + 1
        Log.w(TAG, "URL拦截次数: ${count + 1}/$MAX_INTERCEPT_COUNT_PER_URL - ${url.take(50)}...")
        
        var response: okhttp3.Response? = null
        try {
            // ═════════════════════════════════════════════════════════════════════
            // 步骤 1：构建请求，同步 Cookie 和 UA
            // ═════════════════════════════════════════════════════════════════════
            val requestBuilder = Request.Builder().url(url)
            
            // ─────────────────────────────────────────────────────────────────────
            // 【核心修复 1】把 WebView 的 Cookie 喂给 OkHttp
            // ─────────────────────────────────────────────────────────────────────
            // 这一步打破死循环！让 OkHttp 代理带上身份状态，服务器就不会报错刷新了
            // 
            // 原理：
            // - CookieManager 是 WebView 的 Cookie 存储管理器
            // - getCookie(url) 获取该 URL 对应的所有 Cookie
            // - 将 Cookie 添加到请求头，OkHttp 就能"伪装"成 WebView
            // ─────────────────────────────────────────────────────────────────────
            val cookieManager = android.webkit.CookieManager.getInstance()
            val cookies = cookieManager.getCookie(url)
            if (!cookies.isNullOrEmpty()) {
                requestBuilder.header("Cookie", cookies)
                Log.w(TAG, "Cookie同步->OkHttp: ${url.take(50)}... Cookie长度=${cookies.length}")
            }
            
            // 添加 User-Agent 头，保持与 WebView 一致
            if (currentUserAgent.isNotEmpty()) {
                requestBuilder.header("User-Agent", currentUserAgent)
            }
            
            // ─────────────────────────────────────────────────────────────────────
            // 【重要】不要手动设置 Accept-Encoding！
            // ─────────────────────────────────────────────────────────────────────
            // OkHttp 会自动处理 Gzip 压缩：
            // - 如果不设置 Accept-Encoding，OkHttp 会自动添加并自动解压
            // - 如果手动设置，OkHttp 就不会自动解压，导致 .gz.js 文件无法执行
            // 
            // 这就是为什么之前会出现：
            // "Uncaught SyntaxError: Unexpected token (" 
            // 因为 Gzip 压缩的数据被当作 JS 代码执行了！
            // ─────────────────────────────────────────────────────────────────────
            
            val request = requestBuilder.build()
            response = okHttpClient.newCall(request).execute()

            // 检查响应状态
            if (!response.isSuccessful) {
                Log.w(TAG, "代理请求失败(${response.code()}): $url")
                response.close()
                return null
            }

            // ═════════════════════════════════════════════════════════════════════
            // 步骤 2：把服务器的 Set-Cookie 塞回给 WebView
            // ═════════════════════════════════════════════════════════════════════
            // ─────────────────────────────────────────────────────────────────────
            // 【核心修复 2】同步服务器下发的新 Cookie
            // ─────────────────────────────────────────────────────────────────────
            // 有时候 AJAX 请求会下发新的状态（如登录态、偏好设置等）
            // 必须同步回 WebView，否则下次请求又会丢失状态
            // 
            // 原理：
            // - response.headers("Set-Cookie") 获取所有 Set-Cookie 响应头
            // - cookieManager.setCookie(url, cookie) 将 Cookie 写入 WebView 存储
            // - flush()/sync() 将 Cookie 持久化到本地
            // ─────────────────────────────────────────────────────────────────────
            val setCookieHeaders = response.headers("Set-Cookie")
            if (setCookieHeaders.isNotEmpty()) {
                for (cookie in setCookieHeaders) {
                    cookieManager.setCookie(url, cookie)
                }
                // ─────────────────────────────────────────────────────────────────────
                // 持久化 Cookie 到本地
                // ─────────────────────────────────────────────────────────────────────
                // Android 5.0+ 使用 flush()
                // Android 4.x 使用 CookieSyncManager.sync()
                // 
                // 注意：必须使用反射调用 flush()，否则 Dalvik 在类加载时会验证
                // CookieManager.flush() 方法是否存在，导致 Android 4.x 崩溃
                // ─────────────────────────────────────────────────────────────────────
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 21) {
                        // 使用反射调用 flush()，避免 Dalvik 验证错误
                        val flushMethod = android.webkit.CookieManager::class.java.getMethod("flush")
                        flushMethod.invoke(cookieManager)
                    } else {
                        // Android 4.x 使用 CookieSyncManager
                        android.webkit.CookieSyncManager.getInstance().sync()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Cookie持久化失败: ${e.message}")
                }
                
                Log.w(TAG, "Cookie同步->WebView: ${url.take(50)}... Set-Cookie数量=${setCookieHeaders.size}")
            }

            val body = response.body() ?: return null
            
            // 检查内容长度，避免拦截大文件
            val contentLength = body.contentLength()
            if (contentLength > MAX_INTERCEPT_SIZE) {
                response.close()
                return null
            }

            // 读取资源内容
            val bytes = body.bytes()
            Log.w(TAG, "读取资源: ${url.take(50)}... 大小=${bytes.size} 前2字节=${bytes.take(2).map { "0x%02x".format(it) }}")
            if (bytes.size > MAX_INTERCEPT_SIZE) {
                return null
            }

            // ═════════════════════════════════════════════════════════════════════
            // 步骤 3：处理预压缩的 .gz.js / .gz.css 文件
            // ═════════════════════════════════════════════════════════════════════
            val decompressedBytes = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                Log.w(TAG, "检测到Gzip格式: ${url.take(50)}...")
                try {
                    val gzipInputStream = java.util.zip.GZIPInputStream(ByteArrayInputStream(bytes))
                    val decompressed = gzipInputStream.readBytes()
                    Log.w(TAG, "Gzip解压成功: ${url.take(50)}... 原始=${bytes.size} 解压后=${decompressed.size}")
                    decompressed
                } catch (e: Exception) {
                    Log.w(TAG, "Gzip解压失败: $url - ${e.message}")
                    bytes
                }
            } else {
                Log.w(TAG, "非Gzip格式: ${url.take(50)}...")
                bytes
            }

            // ═════════════════════════════════════════════════════════════════════
            // 步骤 4：ES6+ 语法转译（针对JS文件）
            // ═════════════════════════════════════════════════════════════════════
            val finalBytes = if (mimeType.contains("javascript") || url.contains(".js")) {
                try {
                    val jsContent = String(decompressedBytes, Charsets.UTF_8)
                    val transpiled = transpileES6ToES5(jsContent, url)
                    transpiled.toByteArray(Charsets.UTF_8)
                } catch (e: Exception) {
                    Log.w(TAG, "ES6转译失败: $url - ${e.message}")
                    decompressedBytes
                }
            } else {
                decompressedBytes
            }

            // 返回拦截后的响应
            return android.webkit.WebResourceResponse(
                mimeType,                        // MIME 类型
                "UTF-8",                         // 编码
                ByteArrayInputStream(finalBytes) // 内容流
            )
        } catch (e: Exception) {
            // 拦截失败，返回 null 让浏览器自己加载
            Log.w(TAG, "代理请求失败: $url - ${e.message}")
            return null
        } finally {
            response?.close()
        }
    }

    /**
     * 清除缓存和计数器
     * 在页面加载完成或刷新时调用，重置 URL 拦截计数
     */
    fun clearCache() {
        urlInterceptCount.clear()
    }
    
    /**
     * 清除指定 URL 的拦截计数
     * 在用户主动刷新时调用，允许重新拦截
     */
    fun clearUrlCount(url: String) {
        urlInterceptCount.remove(url)
    }
    
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // ES6+ 语法转译为 ES5
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // Chromium 69 不完全支持 ES6+ 语法，需要转译为 ES5
    // 主要处理的语法：
    // 1. 对象扩展运算符 {...obj} → Object.assign({}, obj)
    // 2. 数组扩展运算符 [...arr] → arr.slice()
    // 3. 函数调用扩展 func(...args) → func.apply(null, args)
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    private fun transpileES6ToES5(jsContent: String, url: String): String {
        var result = jsContent
        var modified = false
        
        try {
            // 1. 对象扩展运算符: {...obj} → Object.assign({}, obj)
            // 匹配 {...identifier} 或 {...identifier, ...}
            val objectSpreadPattern = Regex("""\{\s*\.\.\.(\w+)\s*\}""")
            if (objectSpreadPattern.containsMatchIn(result)) {
                result = result.replace(objectSpreadPattern, "Object.assign({}, $1)")
                modified = true
                Log.w(TAG, "【ES6转译】处理对象扩展运算符: ${url.take(50)}...")
            }
            
            // 2. 数组扩展运算符: [...arr] → arr.slice()
            val arraySpreadPattern = Regex("""\[\s*\.\.\.(\w+)\s*\]""")
            if (arraySpreadPattern.containsMatchIn(result)) {
                result = result.replace(arraySpreadPattern, "$1.slice()")
                modified = true
                Log.w(TAG, "【ES6转译】处理数组扩展运算符: ${url.take(50)}...")
            }
            
            // 3. 函数调用扩展: func(...args) → func.apply(null, args)
            // 匹配 identifier(...args) 但排除已经处理的情况
            val callSpreadPattern = Regex("""(\w+)\s*\(\s*\.\.\.(\w+)\s*\)""")
            if (callSpreadPattern.containsMatchIn(result)) {
                result = result.replace(callSpreadPattern, "$1.apply(null, $2)")
                modified = true
                Log.w(TAG, "【ES6转译】处理函数调用扩展: ${url.take(50)}...")
            }
            
            // 4. 对象字面量中的扩展: {a: 1, ...obj} → Object.assign({a: 1}, obj)
            // 更复杂的模式，需要谨慎处理
            val objectLiteralSpread = Regex("""\{([^{}]*?)\.\.\.(\w+)([^{}]*?)\}""")
            if (objectLiteralSpread.containsMatchIn(result)) {
                result = result.replace(objectLiteralSpread, """Object.assign({$1$3}, $2)""")
                modified = true
                Log.w(TAG, "【ES6转译】处理对象字面量扩展: ${url.take(50)}...")
            }
            
            // 5. 数组字面量中的扩展: [1, ...arr, 2] → [1].concat(arr).concat([2])
            // 简化处理：只处理 [...arr, ...arr2] 的情况
            val arrayLiteralSpread = Regex("""\[\s*\.\.\.(\w+)\s*,\s*\.\.\.(\w+)\s*\]""")
            if (arrayLiteralSpread.containsMatchIn(result)) {
                result = result.replace(arrayLiteralSpread, "$1.concat($2)")
                modified = true
                Log.w(TAG, "【ES6转译】处理数组字面量扩展: ${url.take(50)}...")
            }
            
            if (modified) {
                Log.w(TAG, "【ES6转译】转译完成: ${url.take(50)}...")
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "【ES6转译】转译失败: ${e.message}")
        }
        
        return result
    }
}
