package com.shintopc.cinova.sources.javascript

import com.shintopc.cinova.log.ConsoleCoreLogger
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.sources.extractor.ExtractorEngine
import com.shintopc.cinova.sources.extractor.ExtractorResult
import com.shintopc.cinova.sources.security.PublicOnly
import com.shintopc.cinova.storage.KeyValueStoreProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.Engine
import org.graalvm.polyglot.HostAccess
import org.graalvm.polyglot.PolyglotException
import org.graalvm.polyglot.io.IOAccess
import org.graalvm.polyglot.proxy.ProxyExecutable
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM GraalJS runtime implementing CINOVA's `provider_runtime.js` and `sky_runtime.js` host
 * contracts with strict sandboxing, SSRF guards, request/size caps, and timeout cancellation.
 */
class GraalJsRuntimeEngine(
    private val httpClient: OkHttpClient = defaultHttpClient(enforcePublicOnly = true),
    private val kvProvider: KeyValueStoreProvider? = null,
    private val extractorEngine: ExtractorEngine? = null,
    private val enforcePublicOnly: Boolean = true,
    private val logger: CoreLogger = ConsoleCoreLogger,
) : JsRuntimeEngine {
    override val engineName: String = "GraalJS"
    override val engineVersion: String = "24.1.2"

    companion object {
        const val MAX_REQUESTS_PER_CALL = 30
        const val MAX_RESPONSE_BYTES = 5 * 1024 * 1024
        val ALLOWED_PRELUDES = setOf("sky_runtime.js")

        fun defaultHttpClient(enforcePublicOnly: Boolean = true): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true)
                .apply { if (enforcePublicOnly) dns(PublicOnly.dns) }
                .build()
    }

    private val watchdog = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "cinova-js-watchdog").apply { isDaemon = true }
    }
    private val assetCache = ConcurrentHashMap<String, String>()
    private val totalCalls = AtomicInteger(0)
    private val totalErrors = AtomicInteger(0)
    private val blockedRequests = AtomicInteger(0)

    @Volatile
    private var sharedEngine: Engine? = null

    private fun engine(): Engine = sharedEngine ?: synchronized(this) {
        sharedEngine ?: Engine.newBuilder("js")
            .option("engine.WarnInterpreterOnly", "false")
            .build()
            .also { sharedEngine = it }
    }

    private fun loadAsset(name: String): String = assetCache.getOrPut(name) {
        val stream = javaClass.classLoader?.getResourceAsStream("js/$name")
            ?: error("Missing JS runtime resource: js/$name")
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    override suspend fun call(
        storeName: String,
        modules: List<JsModule>,
        entry: String,
        fn: String,
        argsJson: String,
        invoker: String,
        globals: Map<String, String>,
        preludes: List<String>,
        timeoutMs: Long,
    ): String = withContext(Dispatchers.IO) {
        require(invoker == "__invoke" || invoker == "__invokePositional" || invoker == "__invokeSky") {
            "Unsupported JS invoker: $invoker"
        }
        require(preludes.all { it in ALLOWED_PRELUDES }) { "Disallowed JS prelude" }
        totalCalls.incrementAndGet()

        withTimeout(timeoutMs) {
            var result: String? = null
            var failure: String? = null
            val host = ScriptHostAdapter(
                storeName = storeName,
                httpClient = httpClient,
                kvProvider = kvProvider,
                extractorEngine = extractorEngine,
                enforcePublicOnly = enforcePublicOnly,
                blockedCounter = blockedRequests,
                logger = logger,
            )
            val ctx = Context.newBuilder("js")
                .engine(engine())
                .allowHostAccess(HostAccess.NONE)
                .allowHostClassLookup { false }
                .allowIO(IOAccess.NONE)
                .allowCreateThread(false)
                .allowCreateProcess(false)
                .allowNativeAccess(false)
                .build()

            val timerTask = watchdog.schedule({
                runCatching { ctx.close(true) }
            }, timeoutMs, TimeUnit.MILLISECONDS)

            try {
                val bindings = ctx.getBindings("js")
                bindings.putMember("sendMessage", ProxyExecutable { args ->
                    val ch = args.getOrNull(0)?.asString().orEmpty()
                    val raw = args.getOrNull(1)?.asString() ?: "[]"
                    host.handle(ch, raw)
                })
                bindings.putMember("__result", ProxyExecutable { args ->
                    result = args.getOrNull(0)?.asString() ?: "null"
                    null
                })
                bindings.putMember("__error", ProxyExecutable { args ->
                    failure = args.getOrNull(0)?.asString() ?: "error"
                    null
                })

                ctx.eval("js", loadAsset("provider_runtime.js"))
                for (pre in preludes) {
                    ctx.eval("js", loadAsset(pre))
                }
                if (globals.isNotEmpty()) {
                    val script = globals.entries.joinToString("\n") { (k, v) ->
                        "globalThis[${quote(k)}] = JSON.parse(${quote(v)});"
                    }
                    ctx.eval("js", script)
                }
                for (m in modules) {
                    if (m.raw) {
                        ctx.eval("js", m.code)
                    } else {
                        ctx.eval("js", "__defineModule(${quote(m.name)}, function (module, exports, require) {\n${m.code}\n});")
                    }
                }
                val invokeScript = if (invoker == "__invokeSky") {
                    "$invoker(${quote(fn)}, ${quote(argsJson)})"
                } else {
                    "$invoker(${quote(entry)}, ${quote(fn)}, ${quote(argsJson)})"
                }
                ctx.eval("js", invokeScript)
                failure?.let {
                    totalErrors.incrementAndGet()
                    throw JsRuntimeException(it.lineSequence().first().take(300))
                }
                result ?: throw JsRuntimeException("Script did not return a result").also { totalErrors.incrementAndGet() }
            } catch (pe: PolyglotException) {
                totalErrors.incrementAndGet()
                if (pe.isCancelled) throw JsRuntimeException("Script execution timed out after ${timeoutMs}ms", pe)
                throw JsRuntimeException(pe.message ?: "JavaScript execution error", pe)
            } finally {
                timerTask.cancel(false)
                runCatching { ctx.close() }
            }
        }
    }

    override fun diagnostics(): Map<String, String> = mapOf(
        "engine" to "$engineName $engineVersion",
        "initialized" to (sharedEngine != null).toString(),
        "totalCalls" to totalCalls.get().toString(),
        "totalErrors" to totalErrors.get().toString(),
        "blockedRequests" to blockedRequests.get().toString(),
    )

    override fun shutdown() {
        runCatching { sharedEngine?.close(true) }
        sharedEngine = null
        watchdog.shutdownNow()
    }

    private fun quote(s: String): String = JSONObject.quote(s)
}

private class ScriptHostAdapter(
    private val storeName: String,
    private val httpClient: OkHttpClient,
    private val kvProvider: KeyValueStoreProvider?,
    private val extractorEngine: ExtractorEngine?,
    private val enforcePublicOnly: Boolean,
    private val blockedCounter: AtomicInteger,
    private val logger: CoreLogger,
) {
    private val nodes = HashMap<Int, Node>()
    private var nextNode = 0
    private val memKv = HashMap<String, String>()
    private var requests = 0

    private fun kvStore() = kvProvider?.store("script_$storeName")
    private fun keep(n: Node): Int = (++nextNode).also { nodes[it] = n }
    private fun keepAll(list: Iterable<Node>): String {
        val seen = HashSet<Node>()
        val arr = JSONArray()
        list.filter { seen.add(it) }.forEach { arr.put(keep(it)) }
        return arr.toString()
    }
    private fun node(v: Any?): Node? = (v as? Number)?.toInt()?.let { nodes[it] }
        ?: v?.toString()?.toDoubleOrNull()?.toInt()?.let { nodes[it] }
    private fun elementsOf(v: Any?): List<Element> {
        val arr = v as? JSONArray ?: return emptyList()
        return (0 until arr.length()).mapNotNull { node(arr.opt(it)) as? Element }
    }

    fun handle(channel: String, raw: String): String = try {
        val arr = JSONArray(raw.ifBlank { "[]" })
        if (channel.startsWith("http_")) {
            requests++
            if (requests > GraalJsRuntimeEngine.MAX_REQUESTS_PER_CALL) {
                blockedCounter.incrementAndGet()
                error("Too many requests in one call")
            }
            handleHttp(channel.removePrefix("http_").uppercase(), arr)
        } else {
            dispatch(channel, arr)
        }
    } catch (t: Throwable) {
        logger.w("GraalJsHost", "$storeName $channel failed: ${t.message}")
        if (channel.startsWith("http_")) {
            JSONObject().put("statusCode", 0).put("reasonPhrase", t.message ?: "error")
                .put("body", "").put("headers", JSONObject()).toString()
        } else {
            ""
        }
    }

    /**
     * Matches `provider_runtime.js` `rawRequest()` exact argument layout:
     * `[null, optsObj, url, headersObj, optionalBody]`
     */
    private fun handleHttp(method: String, args: JSONArray): String {
        val url = args.optString(2).ifBlank { args.optString(0) }
        val headersObj = args.optJSONObject(3) ?: args.optJSONObject(1) ?: JSONObject()
        val bodyStr = if (args.length() > 4 && !args.isNull(4)) args.optString(4) else null

        if (enforcePublicOnly) {
            try {
                PublicOnly.requirePublicUrl(url, allowHttp = true)
            } catch (e: Throwable) {
                blockedCounter.incrementAndGet()
                logger.w("GraalJsSecurity", "Blocked request from $storeName: ${e.message}")
                throw e
            }
        } else {
            require(url.startsWith("http://") || url.startsWith("https://")) { "Only http/https allowed" }
        }

        val headers = buildMap {
            headersObj.keys().forEach { k -> put(k, headersObj.optString(k)) }
        }
        val reqBody = if (method in setOf("POST", "PUT", "PATCH")) {
            (bodyStr ?: "").toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
        } else null
        val req = Request.Builder().url(url).headers(headers.toHeaders()).method(method, reqBody).build()

        httpClient.newCall(req).execute().use { resp ->
            val bytes = resp.body.bytes()
            require(bytes.size <= GraalJsRuntimeEngine.MAX_RESPONSE_BYTES) { "Response exceeds 5 MB limit" }
            val respHeaders = JSONObject()
            resp.headers.names().forEach { name -> respHeaders.put(name.lowercase(), resp.headers[name]) }
            return JSONObject()
                .put("statusCode", resp.code)
                .put("reasonPhrase", resp.message)
                .put("body", String(bytes, Charsets.UTF_8))
                .put("headers", respHeaders)
                .put("request", JSONObject().put("url", resp.request.url.toString()))
                .toString()
        }
    }

    private fun dispatch(ch: String, a: JSONArray): String = when (ch) {
        "log" -> ""
        "dom_load" -> keep(Jsoup.parse(a.optString(0))).toString()
        "dom_select" -> keepAll(elementsOf(a.opt(0)).flatMap { e -> runCatching { e.select(a.optString(1)) }.getOrDefault(emptyList()) })
        "dom_attr" -> (node(a.opt(0)) as? Element)?.let { e -> if (e.hasAttr(a.optString(1))) JSONObject.quote(e.attr(a.optString(1))) else "null" } ?: "null"
        "dom_attrs" -> JSONObject().apply {
            (node(a.opt(0)) as? Element)?.attributes()?.forEach { put(it.key, it.value) }
        }.toString()
        "dom_nodes" -> JSONArray().apply {
            node(a.opt(0))?.childNodes().orEmpty().filter { it is Element || it is TextNode }.forEach { n ->
                val obj = JSONObject().put("h", keep(n))
                if (n is TextNode) obj.put("t", "text").put("text", n.text())
                else if (n is Element) obj.put("t", "tag").put("tag", n.tagName())
                put(obj)
            }
        }.toString()
        "dom_text" -> elementsOf(a.opt(0)).joinToString("") { it.text() }
        "dom_html" -> (node(a.opt(0)) as? Element)?.let { if (a.optString(1) == "true") it.outerHtml() else it.html() }.orEmpty()
        "dom_is" -> elementsOf(a.opt(0)).any { runCatching { it.`is`(a.optString(1)) }.getOrDefault(false) }.toString()
        "dom_remove" -> { elementsOf(a.opt(0)).forEach { it.remove() }; "" }
        "kv_get" -> kvStore()?.getString(a.optString(0)) ?: memKv[a.optString(0)].orEmpty()
        "kv_set" -> { kvStore()?.putString(a.optString(0), a.optString(1)); memKv[a.optString(0)] = a.optString(1); "" }
        "kv_delete" -> { kvStore()?.remove(a.optString(0)); (memKv.remove(a.optString(0)) != null).toString() }
        "kv_clear" -> { kvStore()?.clear(); memKv.clear(); "" }
        "crypto_hash" -> ScriptCrypto.hash(a.optString(0), a.optString(1))
        "crypto_hmac" -> ScriptCrypto.hmac(a.optString(0), a.optString(1), a.optString(2))
        "crypto_cipher" -> ScriptCrypto.cipher(a.optString(0) == "enc", a.optString(1), a.optString(2), a.optString(3), a.optString(4), a.optString(5), a.optString(6))
        "crypto_evpkdf" -> ScriptCrypto.evpKdf(a.optString(0), a.optString(1), a.optString(2).toIntOrNull() ?: 32, a.optString(3).toIntOrNull() ?: 16)
        "sky_unpack" -> JsUnpacker.unpack(a.optString(0))
        "sky_extract" -> runExtract(a.optString(0), a.optString(1))
        else -> ""
    }

    private fun runExtract(url: String, referer: String): String {
        val engine = extractorEngine ?: return "[]"
        val res = kotlinx.coroutines.runBlocking { engine.extract(url = url, referer = referer.ifBlank { null }) }
        return when (res) {
            is ExtractorResult.Success -> JSONArray().apply {
                res.streams.forEach { s ->
                    put(
                        JSONObject()
                            .put("url", s.url)
                            .put("source", res.extractor)
                            .put("quality", s.quality)
                            .put("headers", JSONObject().apply { s.headers.forEach { (k, v) -> put(k, v) } }),
                    )
                }
            }.toString()
            else -> "[]"
        }
    }
}
