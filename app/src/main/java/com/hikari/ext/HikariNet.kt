package com.hikari.ext

import android.content.Context
import com.lagradost.cloudstream3.network.WebViewResolver
import com.shintopc.cinova.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class HikariWebViewResult(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

data class HikariResponse(
    val status: Int,
    val url: String,
    val body: String? = null,
)

/**
 * Runtime networking & WebView helper backing `com.hikari.ext.HikariNet` for `.hiki` extensions,
 * implemented over CINOVA's [NetworkClient] and [WebViewResolver].
 */
object HikariNet {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    val browserHeaders: Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
    )

    private fun client() = NetworkClient.get(appContext)

    suspend fun getString(url: String, headers: Map<String, String> = emptyMap()): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val b = Request.Builder().url(url)
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) b.header("User-Agent", UA)
                headers.forEach { (k, v) -> b.header(k, v) }
                client().newCall(b.build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    r.body.string()
                }
            }.getOrNull()
        }

    suspend fun postString(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        contentType: String = "application/json; charset=utf-8",
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val reqBody = body.toRequestBody(contentType.toMediaType())
            val b = Request.Builder().url(url).post(reqBody)
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) b.header("User-Agent", UA)
            headers.forEach { (k, v) -> b.header(k, v) }
            client().newCall(b.build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body.string()
            }
        }.getOrNull()
    }

    suspend fun postJson(
        url: String,
        body: JSONObject,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject? = withContext(Dispatchers.IO) {
        postString(url, body.toString(), headers + mapOf("Content-Type" to "application/json; charset=utf-8"))
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    fun base64Decode(s: String): ByteArray? = runCatching {
        java.util.Base64.getDecoder().decode(s)
    }.getOrNull()

    fun base64Encode(bytes: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(bytes)

    suspend fun getStringSmart(url: String, headers: Map<String, String> = emptyMap()): String? =
        getString(url, headers)

    suspend fun getStringRendered(url: String, timeoutMs: Long = 25_000): String? =
        getString(url, browserHeaders)

    suspend fun getJson(url: String, headers: Map<String, String> = emptyMap()): JSONObject? =
        withContext(Dispatchers.IO) {
            getString(url, headers)?.let { runCatching { JSONObject(it) }.getOrNull() }
        }

    suspend fun getBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val b = Request.Builder().url(url)
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) b.header("User-Agent", UA)
                headers.forEach { (k, v) -> b.header(k, v) }
                client().newCall(b.build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    r.body.bytes()
                }
            }.getOrNull()
        }

    suspend fun fetch(url: String, headers: Map<String, String> = emptyMap()): HikariResponse? =
        withContext(Dispatchers.IO) {
            runCatching {
                val b = Request.Builder().url(url)
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) b.header("User-Agent", UA)
                headers.forEach { (k, v) -> b.header(k, v) }
                client().newCall(b.build()).execute().use { r ->
                    HikariResponse(r.code, r.request.url.toString(), r.body.string())
                }
            }.getOrNull()
        }

    suspend fun resolveWithWebView(
        url: String,
        capture: Regex,
        additional: List<Regex> = emptyList(),
        timeoutMs: Long = 60_000,
        script: String? = null,
    ): List<HikariWebViewResult> = withContext(Dispatchers.IO) {
        val resolver = WebViewResolver(
            interceptUrl = capture,
            additionalUrls = additional,
            timeout = timeoutMs,
            script = script,
        )
        runCatching {
            val (fixed, extra) = resolver.resolveUsingWebView(url)
            buildList {
                fixed?.let { add(it.toResult()) }
                extra.forEach { add(it.toResult()) }
            }
        }.getOrDefault(emptyList())
    }

    private fun Request.toResult() =
        HikariWebViewResult(url.toString(), headers.toMap().filterValues { it.isNotBlank() })
}
