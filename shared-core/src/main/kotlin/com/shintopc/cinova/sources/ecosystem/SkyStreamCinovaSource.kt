package com.shintopc.cinova.sources.ecosystem

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.javascript.JsModule
import com.shintopc.cinova.sources.javascript.JsRuntimeEngine
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.security.SafeZip
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Windows/JVM SkyStream `.sky` source adapter using [SafeZip] extraction, `sky_runtime.js`,
 * and callback/Promise `__invokeSky` execution through [JsRuntimeEngine].
 */
class SkyStreamCinovaSource(
    override val id: String,
    override val name: String,
    private val pluginJs: String,
    private val manifestJson: String,
    private val runtime: JsRuntimeEngine,
    override val language: String? = "en",
    override val repositoryUrl: String? = null,
) : CinovaSource {
    override val ecosystem = CinovaEcosystem.SKYSTREAM
    override val capabilities = CinovaSourceCapabilities(
        supportsCatalog = false,
        supportsSearch = true,
        supportsDetails = false,
        supportsEpisodes = false,
        supportsStreams = true,
    )
    override var status: CinovaSourceStatus = CinovaSourceStatus.READY
        private set

    private val modules = listOf(JsModule("plugin", pluginJs, raw = true))
    private val globals = mapOf("manifest" to manifestJson)

    override suspend fun search(query: CinovaSearchQuery): List<CinovaMedia> {
        val raw = runtime.call(
            storeName = "sky_$id",
            modules = modules,
            entry = "plugin",
            fn = "search",
            argsJson = JSONArray().put(query.text).toString(),
            invoker = "__invokeSky",
            globals = globals,
            preludes = listOf("sky_runtime.js"),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
                val url = o.optString("url").takeIf { it.isNotBlank() } ?: continue
                add(
                    CinovaMedia(
                        id = url,
                        sourceId = id,
                        ecosystem = CinovaEcosystem.SKYSTREAM,
                        type = CinovaMediaType.MOVIE,
                        metadata = CinovaMediaMetadata(title = title, posterUrl = o.optString("posterUrl").takeIf { it.isNotBlank() }),
                        url = url,
                    ),
                )
            }
        }
    }

    override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?): List<CinovaStream> {
        val raw = runtime.call(
            storeName = "sky_$id",
            modules = modules,
            entry = "plugin",
            fn = "loadStreams",
            argsJson = JSONArray().put(id).toString(),
            invoker = "__invokeSky",
            globals = globals,
            preludes = listOf("sky_runtime.js"),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").takeIf { it.startsWith("http", true) } ?: continue
                val headers = o.optJSONObject("headers")?.let { h ->
                    buildMap { h.keys().forEach { k -> put(k, h.optString(k)) } }
                }.orEmpty()
                add(
                    CinovaStream(
                        url = url,
                        sourceName = o.optString("source").ifBlank { name },
                        ecosystem = CinovaEcosystem.SKYSTREAM,
                        sourceId = this@SkyStreamCinovaSource.id,
                        quality = o.optString("quality").ifBlank { "auto" },
                        headers = headers,
                        referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
                    ),
                )
            }
        }
    }

    companion object {
        fun fromSkyArchive(
            id: String,
            skyFile: File,
            runtime: JsRuntimeEngine,
            repositoryUrl: String? = null,
        ): SkyStreamCinovaSource {
            val entries = SafeZip.readAllowedEntries(skyFile, setOf("plugin.js", "plugin.json"))
            val js = entries["plugin.js"]?.toString(Charsets.UTF_8) ?: error("Missing plugin.js in .sky archive")
            val manifest = entries["plugin.json"]?.toString(Charsets.UTF_8) ?: error("Missing plugin.json in .sky archive")
            val obj = JSONObject(manifest)
            val displayName = obj.optString("name").ifBlank { id }
            return SkyStreamCinovaSource(
                id = id,
                name = displayName,
                pluginJs = js,
                manifestJson = manifest,
                runtime = runtime,
                language = obj.optString("language").takeIf { it.isNotBlank() } ?: "en",
                repositoryUrl = repositoryUrl,
            )
        }
    }
}
