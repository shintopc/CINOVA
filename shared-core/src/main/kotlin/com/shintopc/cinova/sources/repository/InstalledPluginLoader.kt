package com.shintopc.cinova.sources.repository

import com.shintopc.cinova.log.ConsoleCoreLogger
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.ecosystem.NuvioCinovaSource
import com.shintopc.cinova.sources.ecosystem.SkyStreamCinovaSource
import com.shintopc.cinova.sources.ecosystem.VegaCinovaSource
import com.shintopc.cinova.sources.ecosystem.ZangetsuCinovaSource
import com.shintopc.cinova.sources.javascript.JsRuntimeEngine
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import java.io.File

data class PluginLoadReport(
    val loadedIds: List<String>,
    val skippedIds: List<String>,
    val failed: Map<String, String>,
)

/**
 * Loads installed plugins from [ScriptRepositoryManager], validates ecosystem support and SHA-256
 * hashes, constructs runtime [CinovaSource] adapters, and syncs them into [CinovaSourceOrchestrator].
 */
class InstalledPluginLoader(
    private val repositoryManager: ScriptRepositoryManager,
    private val runtime: JsRuntimeEngine,
    private val logger: CoreLogger = ConsoleCoreLogger,
) {
    private val managedSourceIds = mutableSetOf<String>()

    @Synchronized
    fun syncInto(orchestrator: CinovaSourceOrchestrator): PluginLoadReport {
        // Unregister previously managed plugin sources so removed/disabled plugins drop immediately.
        managedSourceIds.forEach { orchestrator.unregister(it) }
        managedSourceIds.clear()

        val loadedIds = mutableListOf<String>()
        val skippedIds = mutableListOf<String>()
        val failed = linkedMapOf<String, String>()

        for (record in repositoryManager.listPlugins()) {
            if (!record.enabled || record.status != CinovaSourceStatus.READY) {
                skippedIds += record.key
                continue
            }
            if (!repositoryManager.verifyPluginIntegrity(record)) {
                val msg = "SHA-256 integrity verification failed for ${record.name}"
                logger.w("PluginLoader", msg)
                failed[record.key] = msg
                continue
            }
            val source = runCatching { buildSource(record) }
                .getOrElse { err ->
                    val msg = err.message ?: "Failed to load plugin ${record.name}"
                    logger.w("PluginLoader", "${record.key}: $msg")
                    failed[record.key] = msg
                    null
                }
            if (source == null) {
                skippedIds += record.key
                continue
            }
            orchestrator.register(source)
            managedSourceIds += source.id
            loadedIds += source.id
        }
        return PluginLoadReport(loadedIds, skippedIds, failed)
    }

    private fun buildSource(record: InstalledPluginRecord): CinovaSource? {
        val dir = repositoryManager.pluginDir(record)
        return when (record.ecosystem) {
            CinovaEcosystem.NUVIO -> {
                val file = File(dir, "scraper.js")
                require(file.isFile) { "Missing scraper.js" }
                NuvioCinovaSource(
                    id = record.key,
                    name = record.name,
                    scraperCode = file.readText(Charsets.UTF_8),
                    runtime = runtime,
                    language = record.language,
                    repositoryUrl = record.repoUrl,
                )
            }
            CinovaEcosystem.VEGA -> {
                val names = listOf("catalog.js", "posts.js", "meta.js", "episodes.js", "stream.js")
                val modules = names.associateWith { File(dir, it) }
                    .filterValues { it.isFile }
                    .mapValues { it.value.readText(Charsets.UTF_8) }
                require("catalog.js" in modules && "posts.js" in modules && "stream.js" in modules) {
                    "Vega plugin missing required CommonJS files"
                }
                VegaCinovaSource(
                    id = record.key,
                    name = record.name,
                    moduleCodes = modules,
                    runtime = runtime,
                    language = record.language,
                    repositoryUrl = record.repoUrl,
                )
            }
            CinovaEcosystem.ZANGETSU -> {
                val file = File(dir, "provider.js")
                require(file.isFile) { "Missing provider.js" }
                ZangetsuCinovaSource(
                    id = record.key,
                    name = record.name,
                    providerCode = file.readText(Charsets.UTF_8),
                    runtime = runtime,
                    language = record.language,
                    repositoryUrl = record.repoUrl,
                )
            }
            CinovaEcosystem.SKYSTREAM -> {
                val sky = File(dir, "plugin.sky")
                require(sky.isFile) { "Missing plugin.sky" }
                SkyStreamCinovaSource.fromSkyArchive(
                    id = record.key,
                    skyFile = sky,
                    runtime = runtime,
                    repositoryUrl = record.repoUrl,
                )
            }
            else -> null
        }
    }
}
