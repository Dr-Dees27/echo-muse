package jp.nuits.echomuse.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import jp.nuits.echomuse.BuildConfig

/**
 * HEMS表示モード (カスタマイズ追加分)。
 * NASのHEMSダッシュボードと玄関カメラライブを全画面WebViewで表示する。
 * 待機画面のHEMS／カメラボタンから起動し、右下のボタンで表示切替と待機画面への復帰を行う。
 * UAはNAS側のEcho判定 (AISC-2787) が効く文字列を明示し、縮小表示と組み合わせる。
 */
class HemsActivity : Activity() {

    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this)
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.userAgentString = ECHO_UA
            webViewClient = WebViewClient()
            loadUrl(
                if (intent.getBooleanExtra(EXTRA_CAMERA, false)) URL_CAMERA
                else intent.getStringExtra(EXTRA_URL) ?: URL_DASHBOARD
            )
        }
        root.addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(barButton("太陽光") { webView.loadUrl(URL_DASHBOARD) })
            addView(barButton("カメラ") { webView.loadUrl(URL_CAMERA) })
            addView(barButton("戻る") { finish() })
        }
        val barParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setMargins(0, 0, 16, 16)
        }
        root.addView(bar, barParams)
        setContentView(root)
    }

    private fun barButton(labelText: String, action: () -> Unit) = TextView(this).apply {
        text = labelText
        setTextColor(Color.WHITE)
        textSize = 16f
        setPadding(28, 14, 28, 14)
        background = GradientDrawable().apply {
            setColor(0xB3000000.toInt())
            cornerRadius = 32f
        }
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            setMargins(6, 0, 6, 0)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    @Deprecated("Use OnBackPressedDispatcher with AppCompat; this app uses plain Activity")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else finish()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        (webView.parent as? FrameLayout)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_CAMERA = "camera"
        // 自宅LANのアドレスは公開リポジトリに載せないため、local.properties の
        // hems.baseUrl から BuildConfig 経由で受け取る (未設定時はダミー値)
        private val BASE = BuildConfig.HEMS_BASE_URL.trimEnd('/')
        private val URL_DASHBOARD = "$BASE/"
        private val URL_CAMERA = "$BASE/camera/live"
        private const val ECHO_UA =
            "Mozilla/5.0 (Linux; Android 11; Echo Show 5 (2nd Generation)) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/90.0.4430.210 Mobile Safari/537.36"
    }
}
