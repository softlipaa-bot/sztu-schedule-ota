package com.sztu.schedule

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.sztu.schedule.data.AcademicCache
import com.sztu.schedule.data.CookieJar
import com.sztu.schedule.data.JwxtUrls
import org.json.JSONObject

/** 校方网页使用独立 WebView，只在本地界面注册接口。完整的自动查询结果交给本机加密缓存。 */
internal class AcademicPortal(
    private val activity: Activity,
    private val root: FrameLayout,
    private val client: WebView,
    private val reader: String,
) {
    private val ui = Handler(Looper.getMainLooper())
    private var active: Request? = null
    private var closed = false
    // 缓存课表和出勤登录都不能证明教务登录有效。首次查询经学校 SSO，
    // 仅本次运行中读到过成绩/考试结果时才直接进入教务。
    private var verified = false

    private var pendingId: String? = null

    // 普通打开先读本地，手动刷新和打开原页才主动连接教务。
    @JavascriptInterface
    fun load(kind: String, id: String, term: String) = begin(kind,id,term,false,true)

    @JavascriptInterface
    fun query(kind: String, id: String, term: String, manual: Boolean) =
        begin(kind,id,term,manual,false)

    private fun begin(kind: String, id: String, term: String, manual: Boolean, localFirst: Boolean) {
        if (kind !in setOf("grades", "exams") || id.length !in 1..90) return
        if (term.isNotEmpty() && !Regex("20[0-9]{2}-20[0-9]{2}-[123]").matches(term)) return
        ui.post {
            if (closed || activity.isFinishing || activity.isDestroyed) return@post
            active?.dispose()
            pendingId = id
            if (!localFirst) {
                startRemote(kind,id,term,manual)
                return@post
            }
            val start = SystemClock.elapsedRealtime()
            AcademicCache.enqueue(activity) { cache ->
                val cached = runCatching { cache.get(kind,term) }.getOrNull()
                ui.post lookup@{
                    if (closed || pendingId != id) return@lookup
                    val stage = if (cached != null) "cache_hit" else "cache_miss"
                    Log.i("SZTUFlow","query=$kind step=$stage elapsedMs=${SystemClock.elapsedRealtime()-start}")
                    if (cached == null) startRemote(kind,id,term,false)
                    else deliver(id,cached)
                }
            }
        }
    }

    private fun startRemote(kind: String, id: String, term: String, manual: Boolean) {
        val request = Request(kind,id,term,manual)
        active = request
        try { request.start() } catch (_: Exception) { request.fail("无法打开学校教务系统") }
    }

    private fun deliver(id: String, payload: JSONObject) {
        if (closed || pendingId != id || activity.isFinishing || activity.isDestroyed) return
        pendingId = null
        val json = JSONObject.quote(payload.toString())
        val token = JSONObject.quote(id)
        client.evaluateJavascript("window.onAcademicResult && window.onAcademicResult($token,$json)", null)
    }

    @JavascriptInterface
    fun cancel(id: String) {
        ui.post {
            if (pendingId == id) pendingId = null
            active?.takeIf { it.id == id }?.dispose()
        }
    }

    @JavascriptInterface
    fun clearSaved() {
        AcademicCache.enqueue(activity) { cache ->
            val ok = runCatching { cache.clear() }.isSuccess
            ui.post {
                if (!closed) client.evaluateJavascript("window.onAcademicCleared?.($ok)",null)
            }
        }
    }

    fun back(): Boolean {
        val request = active ?: return false
        if (!request.visible) return false
        request.cancelFromPhone()
        return true
    }

    fun destroy() {
        closed = true
        pendingId = null
        active?.dispose()
        ui.removeCallbacksAndMessages(null)
    }

    private inner class Request(
        val kind: String,
        val id: String,
        val term: String,
        val manual: Boolean,
    ) {
        private val started = SystemClock.elapsedRealtime()
        private var lastStep = ""
        private fun event(stage: String) {
            if (stage == lastStep) return
            lastStep = stage
            Log.i("SZTUFlow", "query=$kind step=$stage elapsedMs=${SystemClock.elapsedRealtime()-started}")
        }
        private val screen = LinearLayout(activity)
        private val browser = WebView(activity)
        private val hint = TextView(activity)
        private val readButton = Button(activity)
        private val title = if (kind == "grades") "课程成绩查询" else "考试安排查询"
        private val portal = "https://jwxt.sztu.edu.cn/jsxsd/framework/xsMain.htmlx"
        private val handler = Handler(Looper.getMainLooper())
        private val instructions = if (kind == "grades")
            "学籍成绩 › 我的成绩 › 课程成绩查询" else "考试报名 › 我的考试 › 考试安排查询"
        private var upgraded = 0
        private var loginStarted = false
        private var interactiveLogin = false
        private var authenticating = false
        private var manualRead = false
        private var finished = false
        private var lastResult = ""
        private var level = -1
        private var queried = false
        private var attempts = 0
        private var navigations = 0
        private var queryAt = 0L
        private var selected = false
        var visible = false
            private set
        private fun current() = !finished && !closed && active === this
        private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()

        private fun styleAction(button: Button) = button.apply {
            background = null
            textSize = 14f
            setTextColor(Color.parseColor("#215EEF"))
            setPadding(0,0,0,0)
            minWidth = 0
            minimumWidth = 0
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(46))
        }

        @SuppressLint("SetJavaScriptEnabled")
        fun start() {
            event(if (manual) "manual" else "start")
            val bar = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(4), dp(6), dp(4))
                addView(styleAction(Button(activity)).apply {
                    text = "‹  返回"
                    setOnClickListener { cancelFromPhone() }
                })
                addView(TextView(activity).apply {
                    text = title
                    textSize = 16f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#14223B"))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(styleAction(readButton).apply {
                    text = "读取当前页"
                    isEnabled = false
                    setOnClickListener {
                        if (authenticating) {
                            event("auth_retry")
                            upgraded = 0
                            browser.loadUrl(JwxtUrls.ENTRY)
                        } else inspect(manualClick = true)
                    }
                })
            }
            hint.setPadding(dp(14), dp(6), dp(14), dp(10))
            hint.setTextColor(Color.parseColor("#2155AD"))
            hint.textSize = 13f
            screen.orientation = LinearLayout.VERTICAL
            screen.setBackgroundColor(Color.WHITE)
            screen.addView(bar, LinearLayout.LayoutParams(-1,-2))
            screen.addView(hint, LinearLayout.LayoutParams(-1,-2))
            screen.addView(browser, LinearLayout.LayoutParams(-1,0,1f))
            screen.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            root.addView(screen, 0, FrameLayout.LayoutParams(-1,-1))
            browser.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                userAgentString = userAgentString.replace("; wv", "")
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(browser,true)
            }
            browser.webChromeClient = object : WebChromeClient() {
                override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    if (current() && !authenticating && Uri.parse(url).host == CookieJar.HOST_JWXT &&
                        Regex("请先登[录陆]|请重新登[录陆]|登录超时|会话已过期").containsMatchIn(message)) {
                        result.confirm()
                        handler.post { login() }
                        return true
                    }
                    return false
                }
            }
            browser.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    val uri = request.url
                    if (request.method == "GET" && upgradeIfNeeded(uri.toString())) return true
                    if (approved(uri)) return false
                    handler.post { fail("教务跳转地址不属于学校教务或认证系统") }
                    return true
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    if (!current()) return
                    navigations++
                    lastResult = ""
                    readButton.isEnabled = authenticating
                    val address = Uri.parse(url)
                    event(when {
                        address.host == CookieJar.HOST_AUTH -> "auth"
                        JwxtUrls.isSignInPage(url) -> "signIn"
                        JwxtUrls.isStudentLanding(url) -> "home"
                        else -> "navigation"
                    })
                    if (!approved(address)) {
                        if (!upgradeIfNeeded(url)) handler.post { fail("教务跳转地址不受支持") }
                    } else if (address.host == CookieJar.HOST_AUTH) {
                        loginStarted = true
                        authenticating = true
                        showLogin()
                    }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (!current() || view.url?.substringBefore('#') != url.substringBefore('#')) return
                    val address = Uri.parse(url)
                    if (!approved(address)) return
                    if (address.host == CookieJar.HOST_AUTH) {
                        event("auth_page")
                        showLogin()
                        checkLoginLayout(navigations, 0)
                        return
                    }
                    if (JwxtUrls.isSignInPage(url)) {
                        if (!authenticating) handler.post { login() }
                        return
                    }
                    if (interactiveLogin && address.host == CookieJar.HOST_JWXT && address.path.orEmpty().startsWith("/jsxsd/")) {
                        interactiveLogin = false
                        AcademicCache.clearAll(activity)
                        client.evaluateJavascript("window.onAcademicIdentityChanged?.()",null)
                    }
                    if (authenticating && JwxtUrls.isStudentLanding(url)) {
                        event("returned")
                        authenticating = false
                        if (url.substringBefore('?').substringBefore('#') == JwxtUrls.SCHEDULE) {
                            view.loadUrl(portal)
                        }
                        manualRead = false
                        level = -1
                        attempts = 0
                        queried = false
                        selected = false
                        if (!manual) hide()
                        startDeadline()
                        schedule()
                    }
                    if (authenticating && address.host == CookieJar.HOST_JWXT && address.path.orEmpty().startsWith("/jsxsd/")) {
                        authenticating = false
                        if (!manual) hide()
                        startDeadline()
                        schedule()
                    }
                    if (!authenticating) {
                        readButton.text = "读取当前页"
                        readButton.isEnabled = true
                        hint.text = instructions
                    }
                }

                override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, response: WebResourceResponse) {
                    if (!req.isForMainFrame || !current()) return
                    handler.post {
                        if (!current()) return@post
                        event("http_${response.statusCode}")
                        when {
                            response.statusCode == 401 && !authenticating -> login()
                            response.statusCode == 404 && req.url.toString() == portal -> view.loadUrl(JwxtUrls.MAIN)
                            else -> fail("学校教务系统返回 HTTP ${response.statusCode}，请稍后重试")
                        }
                    }
                }

                override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                    if (!req.isForMainFrame || !current()) return
                    handler.post {
                        event("webview_${err.errorCode}")
                        if (req.method != "GET" || !upgradeIfNeeded(req.url.toString())) {
                            fail("无法连接教务系统，请检查网络后重试")
                        }
                    }
                }
            }
            if (!verified) {
                login()
            } else {
                if (manual) show(instructions)
                browser.loadUrl(portal)
                startDeadline()
                schedule()
            }
        }

        private fun approved(uri: Uri) = uri.scheme == "https" && uri.port in setOf(-1,443) &&
            CookieJar.isKnownHost(uri.host) && uri.userInfo == null

        private val deadline = Runnable {
            if (current() && !visible) fail("教务页面加载超时，请重试或打开教务原页")
        }
        private fun startDeadline() {
            handler.removeCallbacks(deadline)
            if (!visible) handler.postDelayed(deadline, 26_000)
        }

        private fun show(message: String) {
            if (!current()) return
            hint.text = message
            if (visible) return
            visible = true
            screen.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            client.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            screen.bringToFront()
            screen.alpha = 0f
            screen.animate().alpha(1f).setDuration(180).start()
            browser.requestFocus()
        }

        private fun hide() {
            visible = false
            screen.animate().cancel()
            screen.alpha = 1f
            screen.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            client.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            client.bringToFront()
            client.requestFocus()
        }

        private fun upgradeIfNeeded(url: String): Boolean {
            val target = JwxtUrls.secureEntry(url) ?: return false
            val seq = navigations
            handler.post {
                if (!current() || seq != navigations) return@post
                if (++upgraded > 3) {
                    fail("学校登录跳转次数过多，请重新查询")
                    return@post
                }
                event("https_entry")
                browser.loadUrl(target)
            }
            return true
        }

        private fun showLogin() {
            readButton.text = "重新加载"
            readButton.isEnabled = true
            show("请在学校统一认证页登录，完成后自动继续查询。")
        }

        // 仅核对控件是否可见，绝不访问认证表单的字段值。
        private fun checkLoginLayout(seq: Int, attempt: Int) {
            handler.postDelayed({
                if (!current() || !authenticating || navigations != seq) return@postDelayed
                val uri = Uri.parse(browser.url.orEmpty())
                if (!approved(uri) || uri.host != CookieJar.HOST_AUTH) return@postDelayed
                browser.evaluateJavascript(
                    """location.origin === 'https://auth.sztu.edu.cn' &&
                        Array.from(document.querySelectorAll('input:not([type=hidden]), iframe, button'))
                         .some(n => n.offsetWidth > 10 && n.offsetHeight > 10 && getComputedStyle(n).visibility !== 'hidden')"""
                ) { result ->
                    if (!current() || !authenticating || navigations != seq) return@evaluateJavascript
                    if (result == "true") {
                        interactiveLogin = true
                        event("auth_controls")
                    }
                    else if (attempt < 5) checkLoginLayout(seq,attempt + 1)
                    else {
                        event("auth_blank")
                        hint.text = "登录表单尚未显示，可点右上角「重新加载」。"
                    }
                }
            }, 750)
        }

        private fun login() {
            if (!current() || authenticating) return
            verified = false
            if (loginStarted) { fail("学校登录状态已失效，请重新查询并登录"); return }
            event("sso")
            handler.removeCallbacks(poll)
            readButton.isEnabled = false
            loginStarted = true
            authenticating = true
            showLogin()
            browser.loadUrl(JwxtUrls.ENTRY)
        }

        private val poll = Runnable { inspect(false) }
        private fun schedule() {
            handler.removeCallbacks(poll)
            if (current() && !manualRead) handler.postDelayed(poll, 480)
        }

        private fun inspect(manualClick: Boolean) {
            if (!current()) return
            val uri = Uri.parse(browser.url.orEmpty())
            if (authenticating || uri.host != CookieJar.HOST_JWXT || !approved(uri) || browser.progress < 100) {
                if (manualClick) hint.text = "请先完成登录并等待查询页面加载完成"
                if (!authenticating) schedule()
                return
            }
            if (manualClick) {
                manualRead = true
                handler.removeCallbacks(poll)
            }
            val seq = navigations
            val config = JSONObject().put("kind", kind).put("term",term).put("level",level)
                .put("queried",queried).put("selected",selected).put("manual",manualClick).put("passive",manual)
                .put("acceptEmpty", queried && SystemClock.elapsedRealtime()-queryAt > 3500L)
            browser.evaluateJavascript("($reader)($config)") { value ->
                if (!current() || authenticating || (manualRead && !manualClick)) return@evaluateJavascript
                if (seq != navigations) { schedule(); return@evaluateJavascript }
                val data = runCatching { JSONObject(value.orEmpty()) }.getOrNull()
                val step = data?.optString("step")
                val reason = data?.optString("reason")?.takeIf {
                    it in setOf("form", "no_filter", "no_button", "results", "blank", "notice", "json", "outside", "frames", "menu", "labels", "content", "manual")
                }
                if (step != "done") lastResult = ""
                if (step in setOf("login","menu","selected","queried","term","wait","done")) {
                    val menu = if (step == "menu") "_${data?.optInt("level")}" else ""
                    event(if (step == "wait" && reason != null) "wait_$reason" else "$step$menu")
                } else event("reader_no_result")
                when (step) {
                    "login" -> { login(); return@evaluateJavascript }
                    "wait" -> {
                        // 未进入教务菜单且仅返回短消息时，最多走一次正式统一认证。
                        if (!manual && !loginStarted && level < 0 && attempts >= 4 &&
                            reason in setOf("notice", "json", "blank", "outside") && JwxtUrls.isStudentLanding(uri.toString())) {
                            login()
                            return@evaluateJavascript
                        }
                    }
                    "menu" -> { level = data.optInt("level",level); attempts = 0 }
                    "selected" -> {
                        if (selected) { fallback(); return@evaluateJavascript }
                        selected = true
                    }
                    "queried" -> { queried = true; attempts = 0; queryAt = SystemClock.elapsedRealtime() }
                    "term" -> { fallback(); return@evaluateJavascript }
                    "done" -> {
                        val payload = data.optJSONObject("payload")
                        if (payload != null && payload.has(kind) && payload.has("terms")) {
                            if (manual) {
                                hint.text = "已找到查询结果。请核对学期，点「读取当前页」返回。"
                                if (!manualClick) { manualRead = true; return@evaluateJavascript }
                            }
                            if (manualClick || value == lastResult) {
                                finish(payload)
                                return@evaluateJavascript
                            }
                            lastResult = value.orEmpty()
                        }
                    }
                }
                if (manualClick) { hint.text = "未找到结果，请在教务原页查询后再点「读取当前页」"; return@evaluateJavascript }
                if (++attempts >= 14) { fallback(); return@evaluateJavascript }
                schedule()
            }
        }

        private fun fallback() {
            if (manual) { manualRead = true; show(instructions + "，查询完成后点「读取当前页」。") }
            else fail("未能自动读取$title，请打开教务原页，查询后点「读取当前页」。")
        }
        fun cancelFromPhone() { finish(JSONObject().put("cancelled", true)) }
        fun fail(message: String) { finish(JSONObject().put("error", message)) }
        private fun finish(payload: JSONObject) {
            if (!current()) return
            if (payload.has(kind)) verified = true
            if (payload.optBoolean("cancelled")) event("cancelled")
            else if (payload.has("error")) event("failed")
            else event("ready rows=${payload.optJSONArray(kind)?.length()} partial=${payload.optBoolean("incomplete")} stats=${payload.has("summary")} terms=${payload.optJSONArray("terms")?.length()}")
            dispose()
            if (!payload.has(kind) || manual || payload.optBoolean("incomplete")) {
                deliver(id,payload)
                return
            }
            val at = System.currentTimeMillis()
            AcademicCache.enqueue(activity) { cache ->
                val saved = runCatching { cache.put(kind,term,payload,at) }.getOrDefault(false)
                Log.i("SZTUFlow","query=$kind step=" + if(saved) "cache_saved" else "cache_unsaved")
                ui.post {
                    deliver(id,payload.put("updatedAt",at).put("memoryOnly",!saved))
                }
            }
        }
        fun dispose() {
            if (finished) return
            if (lastStep != "failed" && !lastStep.startsWith("ready")) event("cancelled")
            finished = true
            handler.removeCallbacksAndMessages(null)
            if (active === this) active = null
            screen.animate().cancel()
            root.removeView(screen)
            client.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            (browser.parent as? ViewGroup)?.removeView(browser)
            browser.stopLoading()
            browser.destroy()
        }
    }
}
