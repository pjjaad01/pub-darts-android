package uk.co.pubdartspro.game

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var lan: LanMultiplayer

    private inner class HapticsBridge {
        @JavascriptInterface
        fun vibrate(ms: Int) {
            try {
                val duration = ms.coerceIn(5, 250).toLong()
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
                if (!vibrator.hasVibrator()) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(duration)
                }
            } catch (_: Throwable) {
                // Ignore if device lacks vibrator support
            }
        }
    }

    private inner class LanJsBridge {
        @JavascriptInterface
        fun startHost(roomCode: String) {
            lan.startHost(roomCode)
        }

        @JavascriptInterface
        fun startDiscovery() {
            lan.startDiscovery()
        }

        @JavascriptInterface
        fun stopDiscovery() {
            lan.stopDiscovery()
        }

        @JavascriptInterface
        fun connectToHost(host: String, port: Int) {
            lan.connectToHost(host, port)
        }

        @JavascriptInterface
        fun sendMessage(jsonPayload: String) {
            lan.sendMessage(jsonPayload)
        }

        @JavascriptInterface
        fun disconnect() {
            lan.stopAll()
        }

        @JavascriptInterface
        fun getLocalIp(): String {
            return lan.getLocalIpv4()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersiveMode()

        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#120d0a"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
        }

        lan = LanMultiplayer(this) { eventJson ->
            emitLanToJs(eventJson)
        }

        webView.addJavascriptInterface(HapticsBridge(), "AndroidHaptics")
        webView.addJavascriptInterface(LanJsBridge(), "AndroidBridge")

        setContentView(webView)
        webView.loadUrl("file:///android_asset/www/index.html")
    }

    private fun emitLanToJs(json: String) {
        val quoted = JSONObject.quote(json)
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                webView.evaluateJavascript(
                    "window.onLanEvent && window.onLanEvent(JSON.parse($quoted));",
                    null
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun enterImmersiveMode() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        webView.evaluateJavascript("window.handleAndroidBack && window.handleAndroidBack();") { result ->
            if (result != "true") {
                super@MainActivity.onBackPressed()
            }
        }
    }

    override fun onDestroy() {
        lan.shutdown()
        webView.destroy()
        super.onDestroy()
    }
}
