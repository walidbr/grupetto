package com.spop.poverlay.strava

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import timber.log.Timber

class StravaGeckoLoginActivity : ComponentActivity() {
    companion object {
        const val EXTRA_COOKIES = "extra_cookies"
        private const val EXTENSION_LOCATION = "resource://android/assets/strava_cookie_ext/"
        private const val EXTENSION_ID = "strava-cookies@grupetto.local"

        @Volatile
        private var latestStravaCookies: String = ""

        @Volatile
        private var extensionInstalled = false

        @Volatile
        private var activeActivity: StravaGeckoLoginActivity? = null

        private val messageDelegate = object : WebExtension.MessageDelegate {
            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                val json = message as? JSONObject ?: return null
                if (json.optString("type") == "cookies") {
                    val cookieHeader = json.optString("cookieHeader", "")
                    if (cookieHeader.isNotEmpty()) {
                        latestStravaCookies = cookieHeader
                        activeActivity?.onCookiesUpdated(cookieHeader)
                    }
                }
                return null
            }
        }
    }

    private lateinit var geckoView: GeckoView
    private lateinit var progressBar: ProgressBar
    private var geckoSession: GeckoSession? = null

    @Volatile
    private var currentUrl: String = "https://www.strava.com/login"

    @Volatile
    private var finishedWithSuccess = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeActivity = this

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(16, 12, 16, 12)
        }

        val closeBtn = Button(this).apply {
            text = "✕ Close"
            setOnClickListener {
                setResult(Activity.RESULT_CANCELED)
                finish()
            }
        }

        val confirmBtn = Button(this).apply {
            text = "✓ Done (Confirm Login)"
            setOnClickListener {
                confirmLoginManually()
            }
        }

        topBar.addView(closeBtn)
        topBar.addView(confirmBtn)
        rootLayout.addView(topBar)

        val container = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        geckoView = GeckoView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        progressBar = ProgressBar(this).apply {
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }

        container.addView(geckoView)
        container.addView(progressBar)
        rootLayout.addView(container)
        setContentView(rootLayout)

        val runtime = GeckoRuntime.getDefault(applicationContext)
        installCookieExtension(runtime)

        val session = GeckoSession().apply {
            navigationDelegate = object : GeckoSession.NavigationDelegate {
                override fun onLocationChange(
                    session: GeckoSession,
                    url: String?,
                    perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>
                ) {
                    if (url != null) {
                        currentUrl = url
                        Timber.i("GeckoView location: $url")
                        tryAutoComplete()
                    }
                }
            }
            progressDelegate = object : GeckoSession.ProgressDelegate {
                override fun onPageStart(session: GeckoSession, url: String) {
                    progressBar.visibility = View.VISIBLE
                }

                override fun onPageStop(session: GeckoSession, success: Boolean) {
                    progressBar.visibility = View.GONE
                    tryAutoComplete()
                }
            }
        }

        session.open(runtime)
        geckoView.setSession(session)
        geckoSession = session
        session.loadUri("https://www.strava.com/login")
    }

    private fun installCookieExtension(runtime: GeckoRuntime) {
        if (extensionInstalled) return
        runtime.webExtensionController
            .ensureBuiltIn(EXTENSION_LOCATION, EXTENSION_ID)
            .accept(
                { extension ->
                    extensionInstalled = true
                    extension?.setMessageDelegate(messageDelegate, "grupetto")
                    Timber.i("Strava cookie extension installed cleanly")
                },
                { err ->
                    Timber.e(err, "Failed to install built-in Strava cookie extension")
                }
            )
    }

    private fun isPostLoginUrl(url: String): Boolean {
        return (url.contains("/dashboard") ||
            url.contains("/athlete") ||
            url.contains("/feed") ||
            url.contains("/onboarding") ||
            url.contains("/upload")) &&
            !url.contains("/login") &&
            !url.contains("/register")
    }

    private fun onCookiesUpdated(cookieHeader: String) {
        if (cookieHeader.contains("_strava4_session") && isPostLoginUrl(currentUrl)) {
            completeWithCookies(cookieHeader)
        }
    }

    private fun tryAutoComplete() {
        val cookies = latestStravaCookies
        if (cookies.contains("_strava4_session") && isPostLoginUrl(currentUrl)) {
            completeWithCookies(cookies)
        }
    }

    private fun confirmLoginManually() {
        val cookies = latestStravaCookies
        if (cookies.contains("_strava4_session")) {
            completeWithCookies(cookies)
        } else {
            Toast.makeText(
                this,
                "Strava session cookie not detected yet. Make sure you finished logging in.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun completeWithCookies(cookieHeader: String) {
        if (finishedWithSuccess) return
        finishedWithSuccess = true
        runOnUiThread {
            setResult(
                Activity.RESULT_OK,
                Intent().putExtra(EXTRA_COOKIES, cookieHeader)
            )
            finish()
        }
    }

    override fun onDestroy() {
        if (activeActivity === this) {
            activeActivity = null
        }
        geckoSession?.close()
        geckoSession = null
        super.onDestroy()
    }
}
