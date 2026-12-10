package com.arvision.mobile

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.arvision.mobile.databinding.ActivityMainBinding
import com.arvision.mobile.databinding.DialogServerSettingsBinding

/**
 * ARvision is a thin native wrapper around the ARTEX web console.
 *
 * ARTEX's UI (task graphs, traffic viewer, approvals, chat) is a full Next.js
 * app; re-implementing it natively is out of scope and would lag the server's
 * own feature set. Instead this activity hosts a single WebView pointed at a
 * user-configured ARTEX server, persists the session the same way a desktop
 * browser would (cookies + localStorage), and adds the handful of things a
 * bare WebView lacks: a settings screen to switch servers, pull-to-refresh,
 * in-app back navigation, and a retry screen on failure.
 *
 * This is an unofficial, third-party client: it is not affiliated with or
 * endorsed by the ARTEX project, and ships with no server address baked in.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    companion object {
        private const val PREFS_NAME = "arvision_prefs"
        private const val KEY_SERVER_URL = "server_url"
        const val DEFAULT_LOCAL_URL = "http://127.0.0.1:8787"
    }

    private fun prefs() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // No server is baked into the app; each user points it at their own
    // self-hosted ARTEX instance. An empty value means "not configured yet".
    private fun serverUrl(): String = prefs().getString(KEY_SERVER_URL, "") ?: ""

    private fun setServerUrl(url: String) {
        prefs().edit().putString(KEY_SERVER_URL, url).apply()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        val webView = binding.webView
        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false

        // ARTEX's session token lives in browser storage (JWT in localStorage /
        // cookies depending on build); keep cookies across launches so the
        // phone stays logged in like a desktop browser tab would.
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                // Keep all navigation inside the app's WebView (same-origin
                // SPA routing, redirects, /setup, /login, etc.) instead of
                // bouncing out to the system browser.
                return false
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                binding.swipeRefresh.isRefreshing = false
                binding.errorView.visibility = android.view.View.GONE
                binding.swipeRefresh.visibility = android.view.View.VISIBLE
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                // Only the top-level navigation failing should show the full
                // error screen; a failed sub-resource (an image, an SSE ping)
                // should not hide an otherwise working page.
                if (request.isForMainFrame) {
                    showError()
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                // ARTEX is sometimes self-hosted behind a self-signed cert.
                // Rather than silently bypassing certificate validation (which
                // would also hide a real man-in-the-middle attack), ask the
                // user to explicitly confirm before proceeding, same as a
                // desktop browser's "advanced / proceed anyway" prompt.
                Log.w("ARvision", "TLS error for ${error.url}: $error")
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(R.string.ssl_warning_title)
                    .setMessage(R.string.ssl_warning_message)
                    .setCancelable(false)
                    .setPositiveButton(R.string.ssl_warning_proceed) { _, _ -> handler.proceed() }
                    .setNegativeButton(R.string.ssl_warning_cancel) { _, _ ->
                        handler.cancel()
                        showError()
                    }
                    .show()
            }
        }

        webView.webChromeClient = android.webkit.WebChromeClient()

        binding.swipeRefresh.setOnRefreshListener { webView.reload() }
        binding.swipeRefresh.setColorSchemeResources(R.color.artex_purple)

        binding.retryButton.setOnClickListener { loadServer() }

        onBackPressedDispatcher.addCallback(this) {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }

        loadServer()
    }

    private fun showError() {
        binding.swipeRefresh.isRefreshing = false
        binding.swipeRefresh.visibility = android.view.View.GONE
        binding.errorView.visibility = android.view.View.VISIBLE
    }

    private fun loadServer() {
        val url = serverUrl()
        if (url.isEmpty()) {
            // Nothing configured yet: ask for a server address instead of
            // trying to load one and failing.
            showServerSettingsDialog(cancelable = false)
            return
        }
        binding.errorView.visibility = android.view.View.GONE
        binding.swipeRefresh.visibility = android.view.View.VISIBLE
        binding.webView.loadUrl(url)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_reload -> {
                binding.webView.reload()
                true
            }
            R.id.action_settings -> {
                showServerSettingsDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun showServerSettingsDialog(cancelable: Boolean = true) {
        val dialogBinding = DialogServerSettingsBinding.inflate(layoutInflater)
        dialogBinding.urlEditText.setText(serverUrl())

        dialogBinding.presetLocalButton.setOnClickListener {
            dialogBinding.urlEditText.setText(DEFAULT_LOCAL_URL)
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (cancelable) R.string.dialog_title else R.string.setup_required_title)
            .setView(dialogBinding.root)
            .setCancelable(cancelable)
        if (!cancelable) {
            builder.setMessage(R.string.setup_required_message)
        }
        builder.setPositiveButton(R.string.dialog_save) { _, _ ->
                val typed = dialogBinding.urlEditText.text?.toString()?.trim().orEmpty()
                if (typed.isNotEmpty()) {
                    val normalized = if (!typed.startsWith("http://") && !typed.startsWith("https://")) {
                        "http://$typed"
                    } else {
                        typed
                    }
                    setServerUrl(normalized)
                    loadServer()
                } else if (!cancelable) {
                    // Keep nagging until a server is configured on first run.
                    showServerSettingsDialog(cancelable = false)
                }
            }
        if (cancelable) {
            builder.setNegativeButton(R.string.dialog_cancel, null)
        }
        builder.show()
    }
}
