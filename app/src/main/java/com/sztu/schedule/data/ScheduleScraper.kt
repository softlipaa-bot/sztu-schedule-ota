package com.sztu.schedule.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 在共享登录会话的后台 WebView 中读取课表。 */
object ScheduleScraper {
    private const val SESSION_EXPIRED = "会话已过期，请重新登录"
    private const val MAX_PAGE_READS = 6

    suspend fun scrape(context: Context): Result<ScheduleSnapshot> {
        val repo = ScheduleRepository.get(context)
        return try {
            val script = withContext(Dispatchers.IO) {
                context.assets.open("read-timetable.js").bufferedReader().use { it.readText() }
            }
            Result.success(repo.saveTimetable(readPage(context, script)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpired) {
            repo.markSessionExpired()
            Result.failure(e)
        } catch (e: TimetableUnavailable) {
            repo.markScheduleNeedsResync()
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun readPage(context: Context, script: String): ScheduleSnapshot = withContext(Dispatchers.Main.immediate) {
        val webView = WebView(context)
        val main = Handler(Looper.getMainLooper())
        try {
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webView, true)
            }
            webView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                userAgentString = userAgentString.replace("; wv", "")
            }

            withTimeoutOrNull(25_000) {
                suspendCancellableCoroutine { continuation ->
                    fun fail(error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }

                    var navigation = 0
                    var retriedWithReferer = false
                    fun readTimetable(view: WebView, pageNavigation: Int, url: String, attempt: Int) {
                        fun isCurrent() = continuation.isActive && navigation == pageNavigation && view.url == url
                        if (!isCurrent()) return

                        when {
                            JwxtUrls.isSignInPage(url) -> {
                                fail(SessionExpired())
                                return
                            }
                            CookieJar.hostOf(url) != CookieJar.HOST_JWXT -> {
                                fail(IllegalStateException("教务跳转到了非预期页面"))
                                return
                            }
                        }

                        view.evaluateJavascript(script) { value ->
                            if (!isCurrent()) return@evaluateJavascript
                            launch {
                                val page = withContext(Dispatchers.Default) { inspectPage(value) }
                                if (!isCurrent()) return@launch
                                when {
                                    page.snapshot?.courses?.isNotEmpty() == true ->
                                        continuation.resume(page.snapshot)
                                    page.login -> fail(SessionExpired())
                                    attempt < MAX_PAGE_READS ->
                                        main.postDelayed({ readTimetable(view, pageNavigation, url, attempt + 1) }, 650)
                                    page.snapshot != null -> continuation.resume(page.snapshot)
                                    !retriedWithReferer -> {
                                        retriedWithReferer = true
                                        view.loadUrl(JwxtUrls.SCHEDULE, mapOf("Referer" to JwxtUrls.MAIN))
                                    }
                                    else -> fail(TimetableUnavailable(url, page.documentCount))
                                }
                            }
                        }
                    }

                    webView.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url
                            // 教务会把过期会话重定向到明文 /Logon.do，直接交回官方登录入口。
                            if (request.isForMainFrame && url.scheme == "http" && JwxtUrls.isSignInPage(url.toString())) {
                                fail(SessionExpired())
                                return true
                            }
                            return false
                        }

                        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                            navigation++
                            main.removeCallbacksAndMessages(null)
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            if (!continuation.isActive || view.url != url) return
                            main.removeCallbacksAndMessages(null)
                            val pageNavigation = ++navigation
                            main.postDelayed({
                                readTimetable(view, pageNavigation, url, 1)
                            }, 650)
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (!request.isForMainFrame) return
                            if (JwxtUrls.isSignInPage(request.url.toString()) && request.url.scheme == "http") {
                                fail(SessionExpired())
                            } else {
                                fail(IllegalStateException("无法连接教务系统（WebView 错误 ${error.errorCode}）"))
                            }
                        }

                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            if (!request.isForMainFrame) return
                            if (response.statusCode == 401) {
                                fail(SessionExpired())
                            } else {
                                fail(IllegalStateException("教务系统请求失败（HTTP ${response.statusCode}）"))
                            }
                        }
                    }
                    webView.loadUrl(JwxtUrls.SCHEDULE)
                }
            } ?: throw IllegalStateException("教务课表加载超时，请检查网络后重试")
        } finally {
            main.removeCallbacksAndMessages(null)
            webView.stopLoading()
            webView.destroy()
        }
    }

    internal data class PageInspection(val snapshot: ScheduleSnapshot?, val login: Boolean, val documentCount: Int)

    internal fun inspectPage(value: String?): PageInspection {
        val documents = runCatching { JSONArray(value) }.getOrNull()
            ?: return PageInspection(null, false, 0)
        var emptyTimetable: ScheduleSnapshot? = null
        for (index in 0 until documents.length()) {
            val html = documents.optString(index)
            val snapshot = ScheduleHtmlParser.parseTimetable(html) ?: continue
            if (snapshot.courses.isNotEmpty()) return PageInspection(snapshot, false, documents.length())
            if (emptyTimetable == null) emptyTimetable = snapshot
        }
        return PageInspection(
            emptyTimetable,
            ScheduleRepository.looksLikeLoginPage(documents.optString(0)),
            documents.length(),
        )
    }

    private class TimetableUnavailable(url: String, documentCount: Int) : IllegalStateException(
        "未读取到可用课表，已保留本地缓存（${pageType(url)}，读取 ${documentCount} 个页面）"
    ) {
        companion object {
            private fun pageType(url: String): String = when {
                CookieJar.pathOf(url).startsWith("/jsxsd/xskb/") -> "课表入口"
                CookieJar.pathOf(url).startsWith("/jsxsd/framework/") -> "教务首页"
                else -> "其他教务页面"
            }
        }
    }

    private class SessionExpired : IllegalStateException(SESSION_EXPIRED)
}
