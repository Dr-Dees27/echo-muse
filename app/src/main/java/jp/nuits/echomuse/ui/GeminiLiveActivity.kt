package jp.nuits.echomuse.ui

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import jp.nuits.echomuse.BuildConfig
import okhttp3.Authenticator
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Gemini Live API との音声会話（試作）。
 * APIキーは local.properties の gemini.apiKey から BuildConfig 経由で受け取る。
 * 無料枠のみで使う前提（課金プロジェクトのキーは入れない）。
 */
class GeminiLiveActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var statusView: TextView
    private lateinit var quotaView: TextView
    private lateinit var transcriptView: TextView
    private lateinit var toggleBtn: TextView
    private lateinit var waveView: WaveView

    @Volatile private var running = false
    private var ws: WebSocket? = null
    private var recorder: AudioRecord? = null
    private var track: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private val transcript = StringBuilder()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF0B1639.toInt()) }

        fun label(text: String, size: Int, bold: Boolean = false) = TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size.toFloat())
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun FrameLayout.place(view: android.view.View, x: Int, y: Int, w: Int, h: Int) {
            addView(view, FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y })
        }

        root.place(label("Gemini Live", 34, true), 0, 24, 960, 48)
        quotaView = label("", 20).apply {
            setTextColor(0xFF9AF4E3.toInt())
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        root.place(quotaView, 560, 28, 360, 40)
        statusView = label("待機中", 24)
        root.place(statusView, 0, 80, 960, 40)
        waveView = WaveView(this)
        root.place(waveView, 80, 124, 800, 130)
        transcriptView = label("", 22).apply {
            gravity = Gravity.START or Gravity.TOP
            setPadding(48, 8, 48, 8)
        }
        root.place(transcriptView, 40, 262, 880, 100)

        toggleBtn = label("会話を始める", 28, true).apply {
            setTextColor(0xFF072E36.toInt())
            background = GradientDrawable().apply {
                cornerRadius = 36f
                setColor(0xFF9AF4E3.toInt())
            }
            setOnClickListener { if (running) stop() else start() }
        }
        root.place(toggleBtn, 330, 372, 300, 72)

        val backBtn = label("戻る", 24).apply {
            background = GradientDrawable().apply {
                cornerRadius = 27f
                setColor(0x12FFFFFF)
                setStroke(1, 0x2BFFFFFF)
            }
            setOnClickListener { finish() }
        }
        root.place(backBtn, 40, 381, 110, 54)

        setContentView(root)
        refreshQuota()
        if (BuildConfig.GEMINI_API_KEY.isEmpty()) {
            statusView.text = "APIキー未設定（local.properties の gemini.apiKey）"
            toggleBtn.isEnabled = false
            toggleBtn.alpha = 0.4f
        }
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

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    private fun setStatus(text: String) = main.post { statusView.text = text }

    // 無料枠RPD 20回。リセットは太平洋時間の深夜0時（日本時間17時）。
    // 端末で開始したセッション数からの概算で、他所での使用は含まない。
    private fun usedToday(): Int {
        val prefs = getSharedPreferences("gemini_live_usage", Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now(java.time.ZoneId.of("America/Los_Angeles")).toString()
        val storedDate = prefs.getString("pt_date", null)
        if (storedDate == today) return prefs.getInt("count", 0)
        // 初回校正: 2026-12-31はAI Studio実測で5回使用済みだった
        val seed = if (storedDate == null && today == "2026-12-31") 5 else 0
        prefs.edit().putString("pt_date", today).putInt("count", seed).apply()
        return seed
    }

    private fun refreshQuota() {
        val remaining = (20 - usedToday()).coerceAtLeast(0)
        main.post { quotaView.text = "今日あと約" + remaining + "回（17時リセット）" }
    }

    private fun countSession() {
        val prefs = getSharedPreferences("gemini_live_usage", Context.MODE_PRIVATE)
        val used = usedToday() + 1
        prefs.edit().putInt("count", used).apply()
        refreshQuota()
    }

    private fun start() {
        if (running) return
        running = true
        toggleBtn.text = "会話を終わる"
        transcript.clear()
        transcriptView.text = ""
        setStatus("接続中…")

        val request = Request.Builder()
            .url("wss://generativelanguage.googleapis.com/ws/" +
                "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
            .header("x-goog-api-key", BuildConfig.GEMINI_API_KEY)
            .build()
        ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                countSession()
                val setupBody = JSONObject()
                    .put("model", "models/gemini-live-1")
                    .put("generationConfig", JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO")))
                    .put("inputAudioTranscription", JSONObject())
                    .put("outputAudioTranscription", JSONObject())
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(
                        JSONObject().put("text",
                            "あなたは家庭用スマートディスプレイの音声アシスタントです。" +
                            "日本語で、短く自然に答えてください。" +
                            "テレビの電源・音量・チャンネルの操作を頼まれたら、" +
                            "control_tv ツールを使って実際に操作し、結果を短く伝えてください。"))))
                if (BuildConfig.REGZA_PASSWORD.isNotEmpty()) {
                    setupBody.put("tools", JSONArray().put(JSONObject()
                        .put("functionDeclarations", JSONArray().put(JSONObject()
                            .put("name", "control_tv")
                            .put("description",
                                "自宅のREGZAテレビを操作する。電源のオン/オフ、音量の上げ下げ、" +
                                "消音、チャンネルの上下・番号指定ができる。")
                            .put("parameters", JSONObject()
                                .put("type", "OBJECT")
                                .put("properties", JSONObject()
                                    .put("action", JSONObject()
                                        .put("type", "STRING")
                                        .put("enum", JSONArray()
                                            .put("power_on").put("power_off")
                                            .put("volume_up").put("volume_down")
                                            .put("mute")
                                            .put("channel_up").put("channel_down")
                                            .put("set_channel"))
                                        .put("description", "実行する操作"))
                                    .put("steps", JSONObject()
                                        .put("type", "INTEGER")
                                        .put("description",
                                            "音量・チャンネル操作の回数（既定1、最大10）"))
                                    .put("channel", JSONObject()
                                        .put("type", "INTEGER")
                                        .put("description",
                                            "set_channel のときのチャンネル番号（1〜12）")))
                                .put("required", JSONArray().put("action")))))))
                }
                val setup = JSONObject().put("setup", setupBody)
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { handleMessage(JSONObject(text)) }
            }

            // Gemini Live は setupComplete を含めバイナリフレームで返す
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                runCatching { handleMessage(JSONObject(bytes.utf8())) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket !== ws) return
                setStatus("接続失敗: ${t.message ?: t.javaClass.simpleName}")
                main.post { if (running) stop(keepStatus = true) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== ws) return
                if (running) {
                    setStatus("切断されました ($code)")
                    main.post { stop(keepStatus = true) }
                }
            }
        })
    }

    private fun handleMessage(msg: JSONObject) {
        if (msg.has("error")) {
            setStatus("エラー: ${msg.optJSONObject("error")?.optString("message")}")
            return
        }
        if (msg.has("goAway")) {
            setStatus("まもなく切断されます（再接続してください）")
            return
        }
        if (msg.has("setupComplete")) {
            if (!running) return
            setStatus("会話中（話しかけてください）")
            startAudio()
            return
        }
        val toolCall = msg.optJSONObject("toolCall")
        if (toolCall != null) {
            handleToolCall(toolCall)
            return
        }
        val sc = msg.optJSONObject("serverContent") ?: return
        if (sc.optBoolean("interrupted")) {
            track?.let { it.pause(); it.flush(); it.play() }
        }
        val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val data = parts.optJSONObject(i)?.optJSONObject("inlineData")
                    ?.optString("data").orEmpty()
                if (data.isNotEmpty()) {
                    val pcm = Base64.decode(data, Base64.DEFAULT)
                    waveView.pushLevel(rms(pcm), output = true)
                    track?.write(pcm, 0, pcm.size)
                }
            }
        }
        val outText = sc.optJSONObject("outputTranscription")?.optString("text").orEmpty()
        if (outText.isNotEmpty()) appendTranscript(outText)
    }


    // ---- REGZAテレビ操作（Apps Connect、Digest認証） ----
    private val tvKeys = mapOf(
        "power_on" to "40BF7E", "power_off" to "40BF7F",
        "volume_up" to "40BF1A", "volume_down" to "40BF1E",
        "mute" to "40BF10",
        "channel_up" to "40BF1B", "channel_down" to "40BF1F",
    )

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private val tvClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .authenticator(Authenticator { _, response ->
            if (response.priorResponse != null) return@Authenticator null
            val challenge = response.header("WWW-Authenticate") ?: return@Authenticator null
            fun field(name: String) =
                Regex("$name=\"([^\"]*)\"").find(challenge)?.groupValues?.get(1) ?: ""
            val realm = field("realm")
            val nonce = field("nonce")
            val qop = field("qop")
            val uri = response.request.url.encodedPath +
                (response.request.url.encodedQuery?.let { "?$it" } ?: "")
            val user = BuildConfig.REGZA_USERNAME
            val ha1 = md5("$user:$realm:${BuildConfig.REGZA_PASSWORD}")
            val ha2 = md5("GET:$uri")
            val nc = "00000001"
            val cnonce = md5(System.nanoTime().toString()).take(16)
            val digest = if (qop.isNotEmpty())
                md5("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
            else md5("$ha1:$nonce:$ha2")
            val header = buildString {
                append("Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\"")
                append(", uri=\"$uri\", response=\"$digest\"")
                if (qop.isNotEmpty()) append(", qop=$qop, nc=$nc, cnonce=\"$cnonce\"")
            }
            response.request.newBuilder().header("Authorization", header).build()
        })
        .build()

    private fun sendTvKey(code: String): Boolean {
        if (BuildConfig.REGZA_HOST.isEmpty()) return false
        val request = Request.Builder()
            .url("http://${BuildConfig.REGZA_HOST}/remote/remote.htm?key=$code")
            .build()
        return runCatching {
            tvClient.newCall(request).execute().use { resp ->
                resp.isSuccessful && resp.body?.string()?.trim() == "0"
            }
        }.getOrDefault(false)
    }

    private fun handleToolCall(toolCall: JSONObject) {
        val calls = toolCall.optJSONArray("functionCalls") ?: return
        thread(name = "gemini-tv-tool") {
            val responses = JSONArray()
            for (i in 0 until calls.length()) {
                val call = calls.optJSONObject(i) ?: continue
                val name = call.optString("name")
                val args = call.optJSONObject("args") ?: JSONObject()
                val result = if (name == "control_tv") {
                    val action = args.optString("action")
                    val steps = args.optInt("steps", 1).coerceIn(1, 10)
                    val code = when (action) {
                        "set_channel" -> {
                            val ch = args.optInt("channel", 0)
                            if (ch in 1..12) "40BF%02X".format(ch) else null
                        }
                        else -> tvKeys[action]
                    }
                    if (code == null) {
                        "不明な操作です"
                    } else {
                        var ok = true
                        val repeat = if (action == "set_channel" ||
                            action.startsWith("power") || action == "mute") 1 else steps
                        for (r in 0 until repeat) {
                            ok = sendTvKey(code) && ok
                            if (r + 1 < repeat) Thread.sleep(250)
                        }
                        setStatus(if (ok) "テレビを操作しました" else "テレビ操作に失敗しました")
                        if (ok) "成功" else "失敗（テレビに届きませんでした）"
                    }
                } else {
                    "不明なツールです"
                }
                responses.put(JSONObject()
                    .put("id", call.optString("id"))
                    .put("name", name)
                    .put("response", JSONObject().put("result", result)))
            }
            ws?.send(JSONObject().put("toolResponse", JSONObject()
                .put("functionResponses", responses)).toString())
        }
    }

    private fun appendTranscript(text: String) {
        transcript.append(text)
        val shown = transcript.takeLast(400).toString()
        main.post { transcriptView.text = shown }
    }

    private fun startAudio() {
        // 再生: 24kHz PCM
        val minTrack = AudioTrack.getMinBufferSize(
            24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            .setAudioFormat(AudioFormat.Builder()
                .setSampleRate(24000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build())
            .setBufferSizeInBytes(maxOf(minTrack, 48000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { it.play() }

        // 録音: 16kHz PCM、VOICE_COMMUNICATION + エコーキャンセラで回り込み対策
        val minRec = AudioRecord.getMinBufferSize(
            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minRec, 32000))
        recorder = rec
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = AcousticEchoCanceler.create(rec.audioSessionId)
                ?.also { it.enabled = true }
        }
        rec.startRecording()
        thread(name = "gemini-live-mic") {
            val buf = ByteArray(3200) // 100ms @16kHz/16bit
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) break
                if (n == 0) continue
                val chunk = if (n == buf.size) buf else buf.copyOf(n)
                waveView.pushLevel(rms(chunk), output = false)
                val payload = JSONObject().put("realtimeInput", JSONObject()
                    .put("audio", JSONObject()
                        .put("data", Base64.encodeToString(chunk, Base64.NO_WRAP))
                        .put("mimeType", "audio/pcm;rate=16000")))
                ws?.send(payload.toString())
            }
        }
    }

    private fun rms(pcm: ByteArray): Float {
        if (pcm.size < 2) return 0f
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val v = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val sample = if (v > 32767) v - 65536 else v
            sum += sample.toDouble() * sample
            count++
            i += 2
        }
        if (count == 0) return 0f
        return (kotlin.math.sqrt(sum / count) / 32768.0).toFloat().coerceIn(0f, 1f)
    }

    private fun stop(keepStatus: Boolean = false) {
        val wasRunning = running
        running = false
        runCatching { recorder?.stop() }
        recorder?.release(); recorder = null
        echoCanceler?.release(); echoCanceler = null
        runCatching { track?.pause(); track?.flush() }
        track?.release(); track = null
        ws?.close(1000, "bye"); ws = null
        if (wasRunning) {
            main.post { toggleBtn.text = "会話を始める" }
            if (!keepStatus) setStatus("待機中")
        }
    }
}


/** 音声の波: バーの高さが音量に追従する。マイク=ミント、Geminiの声=白寄り。 */
class WaveView(context: Context) : android.view.View(context) {
    private val bars = 48
    private val levels = FloatArray(bars)
    private val colors = IntArray(bars)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    @Volatile private var pending = 0f
    @Volatile private var pendingOutput = false
    private var shown = 0f
    private val ticker = object : Runnable {
        override fun run() {
            // 新しい音量を右端へ流し込み、全体を左へ送る
            System.arraycopy(levels, 1, levels, 0, bars - 1)
            System.arraycopy(colors, 1, colors, 0, bars - 1)
            shown += (pending - shown) * 0.55f
            levels[bars - 1] = shown
            colors[bars - 1] = if (pendingOutput) 0xFFFFFFFF.toInt() else 0xFF9AF4E3.toInt()
            pending *= 0.72f // 入力が止まったら静かに減衰
            invalidate()
            postDelayed(this, 50)
        }
    }

    init { post(ticker) }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun pushLevel(level: Float, output: Boolean) {
        val boosted = (level * 3.2f).coerceIn(0f, 1f)
        if (boosted >= pending || output != pendingOutput) {
            pending = boosted
            pendingOutput = output
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val step = w / bars
        paint.strokeWidth = step * 0.52f
        val midY = h / 2f
        for (i in 0 until bars) {
            val amp = maxOf(levels[i], 0.035f) * (h / 2f - 6f)
            paint.color = colors[i]
            paint.alpha = 90 + (165 * levels[i]).toInt().coerceIn(0, 165)
            val x = step * i + step / 2f
            canvas.drawLine(x, midY - amp, x, midY + amp, paint)
        }
    }
}
