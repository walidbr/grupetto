package com.spop.poverlay.strava

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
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

        window?.clearFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        )
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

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
        val checkButton = Button(context).apply {
            text = "✓ Done (Confirm Login)"
            setOnClickListener { checkAuth(webView.url, forceCheck = true) }
        }
        topBar.addView(closeButton)
        topBar.addView(checkButton)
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
            isFocusable = true
            isFocusableInTouchMode = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(false)
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    Timber.w("StravaWebView [${consoleMessage?.messageLevel()}] ${consoleMessage?.message()} (${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()})")
                    return super.onConsoleMessage(consoleMessage)
                }
            }
        }

        progressBar = ProgressBar(context).apply {
            isClickable = false
            isFocusable = false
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

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                progressBar.visibility = android.view.View.GONE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = android.view.View.GONE
                checkAuth(url)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    Timber.e("StravaWebView error: ${error?.errorCode} ${error?.description}")
                }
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
        webView.requestFocus()
        webView.loadUrl("https://www.strava.com/login")
    }

    private fun checkAuth(url: String?, forceCheck: Boolean = false) {
        val currentUrl = url ?: webView.url ?: ""
        val cookies = CookieManager.getInstance().getCookie("https://www.strava.com") ?: ""

        // Crucial: Only consider authenticated if NOT on the login/signup page anymore,
        // AND session cookies are actually established on a member dashboard/feed page.
        val hasSessionCookie = cookies.contains("_strava4_session")
        val isPostLoginUrl = currentUrl.contains("/dashboard") ||
                             currentUrl.contains("/athlete") ||
                             currentUrl.contains("/feed") ||
                             currentUrl.contains("/upload")

        if (hasSessionCookie && (forceCheck || (isPostLoginUrl && !currentUrl.contains("/login") && !currentUrl.contains("/register")))) {
            Timber.i("Authenticated Strava session confirmed at: $currentUrl")
            onLoginSuccess(cookies)
            dismiss()
        }
    }
}
