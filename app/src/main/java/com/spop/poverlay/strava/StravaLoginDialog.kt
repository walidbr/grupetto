package com.spop.poverlay.strava

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import timber.log.Timber

class StravaLoginDialog(
    context: Context,
    private val onLoginSuccess: (cookieString: String) -> Unit,
    private val onDismissed: () -> Unit
) : Dialog(context, android.R.style.Theme_DeviceDefault_Light_NoActionBar_Fullscreen) {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top bar with Close button so user can exit anytime
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(16, 16, 16, 16)
        }

        val closeButton = Button(context).apply {
            text = "✕ Close Browser"
            setOnClickListener { dismiss() }
        }
        topBar.addView(closeButton)
        rootLayout.addView(topBar)

        val webViewContainer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        webView = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        }

        progressBar = ProgressBar(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER
            )
        }

        webViewContainer.addView(webView)
        webViewContainer.addView(progressBar)
        rootLayout.addView(webViewContainer)
        setContentView(rootLayout)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                progressBar.visibility = android.view.View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = android.view.View.GONE
                checkAuth(url)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString()
                checkAuth(url)
                return false
            }
        }

        setOnCancelListener { onDismissed() }
        setOnDismissListener { onDismissed() }

        // Start directly at Strava login
        webView.loadUrl("https://www.strava.com/login")
    }

    private fun checkAuth(url: String?) {
        val currentUrl = url ?: webView.url ?: ""
        val cookies = CookieManager.getInstance().getCookie("https://www.strava.com") ?: ""

        // Crucial: Only consider authenticated if NOT on the login/signup page anymore,
        // AND session cookies are actually established on a member dashboard/feed page.
        val hasSessionCookie = cookies.contains("_strava4_session")
        val isPostLoginUrl = currentUrl.contains("/dashboard") ||
                             currentUrl.contains("/athlete") ||
                             currentUrl.contains("/feed") ||
                             currentUrl.contains("/upload")

        if (hasSessionCookie && isPostLoginUrl && !currentUrl.contains("/login") && !currentUrl.contains("/register")) {
            Timber.i("Authenticated Strava session confirmed at: $currentUrl")
            onLoginSuccess(cookies)
            dismiss()
        }
    }
}
