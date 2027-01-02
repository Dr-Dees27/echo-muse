package jp.nuits.echomuse.ui

import jp.nuits.echomuse.BuildConfig
import okhttp3.Authenticator
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * REGZAテレビ操作（Apps Connect、Digest認証）。
 * 認証情報は local.properties の regza.* から BuildConfig 経由で受け取る。
 */
object RegzaRemote {
    private val keys = mapOf(
        "power_on" to "40BF7E", "power_off" to "40BF7F",
        "volume_up" to "40BF1A", "volume_down" to "40BF1E",
        "mute" to "40BF10",
        "channel_up" to "40BF1B", "channel_down" to "40BF1F",
    )

    val isConfigured: Boolean get() = BuildConfig.REGZA_PASSWORD.isNotEmpty()

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private val client = OkHttpClient.Builder()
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

    private fun sendKey(code: String): Boolean {
        if (BuildConfig.REGZA_HOST.isEmpty()) return false
        val request = Request.Builder()
            .url("http://${BuildConfig.REGZA_HOST}/remote/remote.htm?key=$code")
            .build()
        return runCatching {
            client.newCall(request).execute().use { resp ->
                resp.isSuccessful && resp.body?.string()?.trim() == "0"
            }
        }.getOrDefault(false)
    }

    /** ブロッキング。ワーカースレッドから呼ぶこと。 */
    fun send(action: String, steps: Int = 1, channel: Int = 0): Boolean {
        val code = when (action) {
            "set_channel" -> if (channel in 1..12) "40BF%02X".format(channel) else return false
            else -> keys[action] ?: return false
        }
        val repeat = if (action == "set_channel" ||
            action.startsWith("power") || action == "mute") 1 else steps.coerceIn(1, 10)
        var ok = true
        for (r in 0 until repeat) {
            ok = sendKey(code) && ok
            if (r + 1 < repeat) Thread.sleep(150)
        }
        return ok
    }
}
