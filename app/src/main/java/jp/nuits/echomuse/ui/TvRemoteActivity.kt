package jp.nuits.echomuse.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.concurrent.thread

/** テレビリモコン（モーダル風パネル）。待機画面の小さいボタンから開く。 */
class TvRemoteActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(0xE60B1639.toInt()) }
        fun FrameLayout.place(view: android.view.View, x: Int, y: Int, w: Int, h: Int) {
            addView(view, FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y })
        }
        fun label(text: String, size: Int, bold: Boolean = false) = TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size.toFloat())
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun button(text: String, size: Int, accent: Boolean = false, action: () -> Unit) =
            label(text, size, true).apply {
                if (accent) setTextColor(0xFF072E36.toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 20f
                    setColor(if (accent) 0xFF9AF4E3.toInt() else 0x1FFFFFFF)
                    setStroke(1, 0x33FFFFFF)
                }
                setOnClickListener { action() }
            }
        fun send(action: String, labelText: String, channel: Int = 0) {
            statusView.text = "$labelText …"
            thread(name = "tv-remote") {
                val ok = RegzaRemote.send(action, channel = channel)
                main.post {
                    statusView.text = if (ok) "$labelText ✓" else "$labelText に失敗しました"
                }
            }
        }

        val panel = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(0xFF14224D.toInt())
                setStroke(1, 0x33FFFFFF)
            }
        }
        root.place(panel, 80, 36, 800, 408)

        panel.place(label("テレビリモコン", 30, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }, 36, 22, 400, 44)
        statusView = label(
            if (RegzaRemote.isConfigured) "" else "テレビ未設定（local.properties の regza.*）", 20)
            .apply {
                setTextColor(0xFF9AF4E3.toInt())
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
        panel.place(statusView, 380, 22, 300, 44)
        panel.place(button("✕", 24) { finish() }, 700, 18, 56, 52)

        // 左列: 電源・消音・音量
        panel.place(button("電源 ON", 26, accent = true) { send("power_on", "電源ON") }, 36, 92, 176, 64)
        panel.place(button("電源 OFF", 26) { send("power_off", "電源OFF") }, 224, 92, 176, 64)
        panel.place(button("音量 ＋", 30) { send("volume_up", "音量＋") }, 36, 172, 176, 84)
        panel.place(button("音量 －", 30) { send("volume_down", "音量－") }, 224, 172, 176, 84)
        panel.place(button("消音", 26) { send("mute", "消音") }, 36, 272, 176, 64)
        panel.place(button("CH ▲", 26) { send("channel_up", "チャンネル▲") }, 224, 272, 84, 64)
        panel.place(button("CH ▼", 26) { send("channel_down", "チャンネル▼") }, 316, 272, 84, 64)

        // 右側: チャンネル番号 1-12（4列×3行）
        for (ch in 1..12) {
            val col = (ch - 1) % 4
            val row = (ch - 1) / 4
            panel.place(
                button(ch.toString(), 32) { send("set_channel", "${ch}チャンネル", ch) },
                428 + col * 84, 92 + row * 92, 72, 80)
        }
        panel.place(label("チャンネル", 20).apply { setTextColor(0xB3FFFFFF.toInt()) },
            428, 368, 336, 32)

        root.setOnClickListener { finish() }
        panel.setOnClickListener { /* パネル内タップでは閉じない */ }
        setContentView(root)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }
}
