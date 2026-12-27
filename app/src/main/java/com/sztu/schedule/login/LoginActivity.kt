package com.sztu.schedule.login

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.graphics.Color
import android.graphics.Typeface
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.isVisible
import com.sztu.schedule.data.JwxtUrls
import com.sztu.schedule.data.AcademicCache
import com.sztu.schedule.data.CookieJar

/**
 * 统一认证完成后返回同步流程，由共享 WebView 会话的课表请求验证登录。
 */
class LoginActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private var finished = false
    private var enteredAuth = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
        }
        val banner = TextView(this).apply {
            text = intent.getStringExtra("banner") ?: "教务课表登录"
            setTextColor(Color.parseColor("#20232B"))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(48, 36, 48, 24)
        }
        webView = WebView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            addView(banner, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(Button(this@LoginActivity).apply {
                text = "返回并同步课表"
                setOnClickListener { returnToSync() }
            })
            addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(webView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = userAgentString.replace("; wv", "")
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.isVisible = newProgress < 100
                if (newProgress == 100) maybeFinish(view?.url)
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                if (view == null || request == null || !request.isForMainFrame || request.method != "GET") return false
                val secure = JwxtUrls.secureEntry(request.url.toString()) ?: return false
                view.loadUrl(secure)
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (view?.progress == 100) maybeFinish(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (CookieJar.hostOf(url.orEmpty()) == CookieJar.HOST_AUTH) enteredAuth = true
                maybeFinish(view?.url)
            }
        }
        webView.loadUrl(JwxtUrls.ENTRY)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (::webView.isInitialized && webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        setResult(RESULT_CANCELED)
                        finish()
                    }
                }
            }
        )
    }

    private fun maybeFinish(url: String?) {
        if (JwxtUrls.isStudentLanding(url.orEmpty())) returnToSync()
    }

    private fun returnToSync() {
        if (finished || isFinishing || isDestroyed) return
        finished = true
        if (enteredAuth) AcademicCache.clearAll(this)
        setResult(RESULT_OK, Intent().putExtra("needSync", true))
        finish()
    }

    override fun onDestroy() {
        try {
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
