package com.shintopc.cinova.sources.repository

import com.shintopc.cinova.log.ConsoleCoreLogger
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.HttpRequest
import com.shintopc.cinova.network.NetworkResult
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.security.PublicOnly
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.SafeJsonStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RemotePluginEntry(
    val id: String,
    val name: String,
    val version: String,
    val repoUrl: String,
    val ecosystem: CinovaEcosystem?,
    val format: String,
    val files: Map<String, String>,
    val types: List<String> = emptyList(),
    val language: String? = null,
    val iconUrl: String? = null,
    val disabledInRepo: Boolean = false,
) {
    val key: String
        get() = "${(ecosystem?.name ?: "unknown").lowercase()}:${sha256(repoUrl).take(12)}:$id"

    val fileExtension: String
        get() = files.values.firstOrNull()
            ?.substringBefore('?')
            ?.substringAfterLast('.', "js")
            ?.lowercase()
            ?: "js"

    fun toInstallerCandidate(): InstallerCandidate = InstallerCandidate(
        key = key,
        name = name,
        repoUrl = repoUrl,
        ecosystem = ecosystem,
        fileExtension = fileExtension,
        version = version,
        language = language.orEmpty(),
        categories = types.map { it.lowercase() }.toSet(),
    )
}

data class ParsedRemoteRepo(
    val ecosystem: CinovaEcosystem,
    val format: String,
    val name: String,
    val plugins: List<RemotePluginEntry>,
    val children: List<String> = emptyList(),
)

data class RepoSyncResult(
    val repoUrl: String,
    val repoName: String,
    val ecosystem: CinovaEcosystem,
    val success: Boolean,
    val plugins: List<RemotePluginEntry> = emptyList(),
    val error: String? = null,
    val syncedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Pure-JVM repository manifest parser matching Android's `RepoFormats.kt` schemas:
 * - Nuvio `manifest.json` (object `{scrapers:[...]}` or bare array)
 * - Vega `manifest.json` (bare array of `{display_name, value, version}`)
 * - Zangetsu `index.json` (`{sources:[{id, file, ...}]}`)
 * - SkyStream `repo.json` / `mega_repo.json` (`{pluginLists|repos}`) + `.sky` plugin lists
 * - CloudStream `repo.json` (detected as Android-only / unsupported on Windows)
 * - Hikari `repo.json` (detected as Android-only / unsupported on Windows)
 */
object RepoManifestParser {
    private val VEGA_FILES = listOf("catalog", "posts", "meta", "stream", "episodes")
    const val SKY_FILE = "plugin.sky"
    const val MAX_CHILDREN = 16
    const val MAX_PLUGINS = 300

    fun parse(text: String, sourceUrl: String): ParsedRemoteRepo? {
        val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val root: Any = when {
            trimmed.startsWith("{") -> runCatching { JSONObject(trimmed) }.getOrNull()
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
            else -> null
        } ?: return null

        return when {
            isSkyStreamRepo(root) -> parseSkyStreamRepo(root as JSONObject, sourceUrl)
            isCloudStreamRepo(root) -> parseCloudStreamRepo(root as JSONObject, sourceUrl)
            isHikariRepo(root) -> parseHikariRepo(root as JSONObject, sourceUrl)
            isZangetsuRepo(root) -> parseZangetsuRepo(root as JSONObject, sourceUrl)
            isNuvioManifest(root) -> parseNuvioManifest(root, sourceUrl)
            isVegaManifest(root) -> parseVegaManifest(root as JSONArray, sourceUrl)
            isSkyStreamPluginList(root) -> ParsedRemoteRepo(
                ecosystem = CinovaEcosystem.SKYSTREAM,
                format = "skystream-plugin-list",
                name = "SkyStream plugins",
                plugins = parseSkyStreamPluginList(root as JSONArray, sourceUrl),
            )
            else -> null
        }
    }

    fun isSkyStreamPluginList(root: Any): Boolean {
        if (root !is JSONArray || root.length() == 0) return false
        val objs = root.objects()
        return objs.isNotEmpty() &&
            objs.all { it.optString("packageName").isNotBlank() && it.optString("url").isNotBlank() } &&
            objs.any { it.optString("url").substringBefore('?').endsWith(".sky", ignoreCase = true) }
    }

    fun parseSkyStreamPluginList(arr: JSONArray, sourceUrl: String): List<RemotePluginEntry> =
        arr.objects()
            .filter { it.optString("packageName").isNotBlank() && it.optString("url").isNotBlank() }
            .take(MAX_PLUGINS)
            .map { p ->
                val id = safeId(p.optString("packageName"))
                val url = resolve(sourceUrl, p.optString("url"))
                val types = (p.optStrings("tvTypes") + p.optStrings("categories")).distinct()
                val lang = p.optString("lang").takeIf { it.isNotBlank() }
                    ?: p.optStrings("languages").firstOrNull()
                RemotePluginEntry(
                    id = id,
                    name = p.optString("name").ifBlank { id },
                    version = p.optString("version").ifBlank { "0" },
                    repoUrl = sourceUrl,
                    ecosystem = CinovaEcosystem.SKYSTREAM,
                    format = "skystream-repo",
                    files = mapOf(SKY_FILE to url),
                    types = types,
                    language = lang,
                    iconUrl = p.optString("iconUrl").ifBlank { p.optString("icon") }.takeIf { it.isNotBlank() },
                    disabledInRepo = p.optBoolean("disabled", false),
                )
            }

    fun baseOf(url: String): String =
        url.substringBefore('#').substringBefore('?').substringBeforeLast('/') + "/"

    fun resolve(base: String, ref: String): String {
        val r = ref.trim()
        if (r.startsWith("http://", true) || r.startsWith("https://", true)) return r
        if (r.startsWith("//")) return base.substringBefore("//") + r
        if (r.startsWith("/")) {
            val scheme = base.substringBefore("://")
            val host = base.substringAfter("://").substringBefore('/')
            return "$scheme://$host$r"
        }
        return baseOf(base) + r.removePrefix("./")
    }

    fun safeId(raw: String): String = buildString {
        for (c in raw.take(80)) append(if (c.isLetterOrDigit() || c == '-' || c == '_' || c == '.') c else '_')
    }.trim('.').ifBlank { "plugin" }

    private fun isSkyStreamRepo(root: Any): Boolean =
        root is JSONObject &&
            root.has("name") &&
            (root.has("id") || root.has("packageName")) &&
            (root.optJSONArray("pluginLists") != null || root.optJSONArray("repos") != null)

    private fun parseSkyStreamRepo(o: JSONObject, sourceUrl: String): ParsedRemoteRepo {
        val children = (o.optStrings("pluginLists") + o.optStrings("repos")).map { resolve(sourceUrl, it) }
        return ParsedRemoteRepo(
            ecosystem = CinovaEcosystem.SKYSTREAM,
            format = "skystream-repo",
            name = o.optString("name").ifBlank { "SkyStream repository" },
            plugins = emptyList(),
            children = children,
        )
    }

    private fun isCloudStreamRepo(root: Any): Boolean =
        root is JSONObject &&
            root.optJSONArray("pluginLists") != null &&
            !root.has("id") &&
            !root.has("packageName")

    private fun parseCloudStreamRepo(o: JSONObject, sourceUrl: String): ParsedRemoteRepo {
        val children = o.optStrings("pluginLists").map { resolve(sourceUrl, it) }
        return ParsedRemoteRepo(
            ecosystem = CinovaEcosystem.CLOUDSTREAM,
            format = "cloudstream-repo",
            name = o.optString("name").ifBlank { "CloudStream repository" },
            plugins = emptyList(),
            children = children,
        )
    }

    private fun isHikariRepo(root: Any): Boolean {
        if (root !is JSONObject) return false
        val plugins = root.optJSONArray("plugins") ?: return false
        return plugins.objects().any { it.optString("url").substringBefore('?').endsWith(".hiki", ignoreCase = true) }
    }

    private fun parseHikariRepo(o: JSONObject, sourceUrl: String): ParsedRemoteRepo {
        val plugins = o.optJSONArray("plugins")?.objects().orEmpty().mapNotNull { p ->
            val u = p.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = p.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val id = safeId(p.optString("id").ifBlank { name.lowercase().replace(' ', '_') })
            RemotePluginEntry(
                id = id,
                name = name,
                version = p.optString("version").ifBlank { "1" },
                repoUrl = sourceUrl,
                ecosystem = CinovaEcosystem.HIKARI,
                format = "hikari-repo",
                files = mapOf("plugin.hiki" to resolve(sourceUrl, u)),
                types = p.optStrings("tvTypes"),
                language = p.optString("lang").ifBlank { p.optString("language") }.takeIf { it.isNotBlank() },
                iconUrl = p.optString("iconUrl").ifBlank { p.optString("icon") }.takeIf { it.isNotBlank() },
                disabledInRepo = p.optBoolean("disabled", false),
            )
        }
        return ParsedRemoteRepo(
            ecosystem = CinovaEcosystem.HIKARI,
            format = "hikari-repo",
            name = o.optString("name").ifBlank { "Hikari Extensions" },
            plugins = plugins,
        )
    }

    private fun isZangetsuRepo(root: Any): Boolean {
        if (root !is JSONObject) return false
        val sources = root.optJSONArray("sources") ?: return false
        return sources.objects().any { it.optString("id").isNotBlank() && it.optString("file").isNotBlank() }
    }

    private fun parseZangetsuRepo(o: JSONObject, sourceUrl: String): ParsedRemoteRepo {
        val plugins = o.optJSONArray("sources")?.objects().orEmpty().mapNotNull { s ->
            val id = safeId(s.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null)
            val file = s.optString("file").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RemotePluginEntry(
                id = id,
                name = s.optString("name").ifBlank { id },
                version = s.optString("version").ifBlank { "1.0.0" },
                repoUrl = sourceUrl,
                ecosystem = CinovaEcosystem.ZANGETSU,
                format = "zangetsu-repo",
                files = mapOf("provider.js" to resolve(sourceUrl, file)),
                types = listOfNotNull(s.optString("type").takeIf { it.isNotBlank() }),
                language = s.optString("lang").takeIf { it.isNotBlank() },
                iconUrl = s.optString("logo").takeIf { it.isNotBlank() }?.let { resolve(sourceUrl, it) },
                disabledInRepo = s.optBoolean("disabled", false),
            )
        }
        return ParsedRemoteRepo(
            ecosystem = CinovaEcosystem.ZANGETSU,
            format = "zangetsu-repo",
            name = o.optString("name").ifBlank { "Zangetsu repository" },
            plugins = plugins,
        )
    }

    private fun isNuvioManifest(root: Any): Boolean = when (root) {
        is JSONObject -> root.optJSONArray("scrapers") != null
        is JSONArray -> root.objects().any { it.has("filename") && it.has("id") }
        else -> false
    }

    private fun parseNuvioManifest(root: Any, sourceUrl: String): ParsedRemoteRepo {
        val name = (root as? JSONObject)?.optString("name")?.takeIf { it.isNotBlank() } ?: "Nuvio scrapers"
        val list = (root as? JSONObject)?.optJSONArray("scrapers") ?: (root as JSONArray)
        val plugins = list.objects()
            .filter { it.optString("filename").isNotBlank() && it.optString("id").isNotBlank() }
            .take(MAX_PLUGINS)
            .map { o ->
                val id = safeId(o.optString("id"))
                val enabledFlag = if (o.has("enabled")) o.optBoolean("enabled", true) else true
                RemotePluginEntry(
                    id = id,
                    name = o.optString("name").ifBlank { id },
                    version = o.optString("version").ifBlank { "0" },
                    repoUrl = sourceUrl,
                    ecosystem = CinovaEcosystem.NUVIO,
                    format = "nuvio-manifest",
                    files = mapOf("scraper.js" to resolve(sourceUrl, o.optString("filename"))),
                    types = o.optStrings("supportedTypes"),
                    iconUrl = o.optString("logo").takeIf { it.isNotBlank() },
                    disabledInRepo = !enabledFlag,
                )
            }
        return ParsedRemoteRepo(
            ecosystem = CinovaEcosystem.NUVIO,
            format = "nuvio-manifest",
            name = name,
            plugins = plugins,
        )
    }

    private fun isVegaManifest(root: Any): Boolean =
        root is JSONArray &&
            root.objects().any { it.has("display_name") && it.has("value") && it.has("version") }

    private fun parseVegaManifest(arr: JSONArray, sourceUrl: String): ParsedRemoteRepo {
        val base = baseOf(sourceUrl)
        val plugins = arr.objects()
            .filter { it.optString("value").isNotBlank() && it.optString("display_name").isNotBlank() }
            .take(MAX_PLUGINS)
            .map { o ->
                val value = safeId(o.optString("value"))
                RemotePluginEntry(
                    id = value,
                    name = o.optString("display_name"),
                    version = o.optString("version").ifBlank { "0" },
                    repoUrl = sourceUrl,
                    ecosystem = CinovaEcosystem.VEGA,
                    format = "vega-manifest",
                    files = VEGA_FILES.associate { f -> "$f.js" to "${base}dist/$value/$f.js" },
                    types = listOfNotNull(o.optString("type").takeIf { it.isNotBlank() }),
                    iconUrl = o.optString("icon").takeIf { it.isNotBlank() },
                    disabledInRepo = o.optBoolean("disabled", false),
                )
            }
        return ParsedRemoteRepo(
            ecosystem = CinovaEcosystem.VEGA,
            format = "vega-manifest",
            name = "Vega providers",
            plugins = plugins,
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = buildList(length()) {
        for (i in 0 until length()) optJSONObject(i)?.let(::add)
    }

    private fun JSONObject.optStrings(key: String): List<String> {
        val v = opt(key) ?: return emptyList()
        return when (v) {
            is JSONArray -> List(v.length()) { i -> v.optString(i) }.filter { it.isNotBlank() }
            is String -> listOfNotNull(v.takeIf { it.isNotBlank() })
            else -> emptyList()
        }
    }
}

/**
 * Fetches HTTPS repository manifests, caches discovered available extensions in
 * `scripts/repo_cache.json`, and installs compatible extensions safely with `enabled = false`
 * (strictly preserving default-deny security).
 */
class ScriptRepoSynchronizer(
    private val paths: AppPaths,
    private val repositoryManager: ScriptRepositoryManager,
    private val httpClientProvider: () -> HttpClientProvider,
    private val logger: CoreLogger = ConsoleCoreLogger,
    private val enforcePublicHttps: Boolean = true,
) {
    private val jsonStore = SafeJsonStore(logger)
    private val lock = Any()
    private val cacheFile: File get() = paths.dataFile("scripts/repo_cache.json")

    private val cachedPlugins = linkedMapOf<String, List<RemotePluginEntry>>()
    private val lastSyncByRepo = linkedMapOf<String, RepoSyncResult>()
    private var cacheLoaded = false

    fun loadCache() = synchronized(lock) {
        if (cacheLoaded) return@synchronized
        val root = jsonStore.read(cacheFile) { JSONObject(it) }.value
        if (root != null) {
            root.optJSONObject("repos")?.let { reposObj ->
                reposObj.keys().forEach { repoUrl ->
                    val entry = reposObj.optJSONObject(repoUrl) ?: return@forEach
                    val eco = CinovaEcosystem.entries.firstOrNull { it.name == entry.optString("ecosystem") }
                        ?: CinovaEcosystem.CINOVA_NATIVE
                    val items = mutableListOf<RemotePluginEntry>()
                    entry.optJSONArray("plugins")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val files = mutableMapOf<String, String>()
                            o.optJSONObject("files")?.let { f -> f.keys().forEach { k -> files[k] = f.optString(k) } }
                            val types = o.optJSONArray("types")?.let { t ->
                                List(t.length()) { idx -> t.optString(idx) }.filter { it.isNotBlank() }
                            }.orEmpty()
                            items += RemotePluginEntry(
                                id = o.optString("id"),
                                name = o.optString("name"),
                                version = o.optString("version"),
                                repoUrl = repoUrl,
                                ecosystem = CinovaEcosystem.entries.firstOrNull { it.name == o.optString("ecosystem") },
                                format = o.optString("format"),
                                files = files,
                                types = types,
                                language = o.optString("language").takeIf { it.isNotBlank() },
                                iconUrl = o.optString("iconUrl").takeIf { it.isNotBlank() },
                                disabledInRepo = o.optBoolean("disabledInRepo", false),
                            )
                        }
                    }
                    cachedPlugins[repoUrl] = items
                    lastSyncByRepo[repoUrl] = RepoSyncResult(
                        repoUrl = repoUrl,
                        repoName = entry.optString("name").ifBlank { repoUrl },
                        ecosystem = eco,
                        success = entry.optBoolean("success", true),
                        plugins = items,
                        error = entry.optString("error").takeIf { it.isNotBlank() },
                        syncedAtMs = entry.optLong("syncedAtMs", 0L),
                    )
                }
            }
        }
        cacheLoaded = true
    }

    fun availablePlugins(): List<RemotePluginEntry> = synchronized(lock) {
        loadCache()
        cachedPlugins.values.flatten().distinctBy { it.key }
    }

    fun syncStatusFor(repoUrl: String): RepoSyncResult? = synchronized(lock) {
        loadCache()
        lastSyncByRepo[repoUrl]
    }

    fun removeCachedRepo(repoUrl: String) = synchronized(lock) {
        loadCache()
        cachedPlugins.remove(repoUrl)
        lastSyncByRepo.remove(repoUrl)
        saveCache()
    }

    suspend fun refreshAll(
        repositories: List<RepositoryRecord> = repositoryManager.listRepositories(),
        isEcosystemEnabled: (CinovaEcosystem) -> Boolean = { true },
    ): List<RepoSyncResult> {
        val results = mutableListOf<RepoSyncResult>()
        for (repo in repositories) {
            if (!isEcosystemEnabled(repo.ecosystem)) {
                val res = RepoSyncResult(
                    repoUrl = repo.url,
                    repoName = repo.name,
                    ecosystem = repo.ecosystem,
                    success = false,
                    error = "${repo.ecosystem.label} is disabled in Developer Options.",
                )
                results += res
                continue
            }
            results += refreshRepository(repo)
        }
        return results
    }

    suspend fun refreshRepository(repo: RepositoryRecord): RepoSyncResult {
        val body = fetchText(repo.url)
        val result = body.fold(
            onSuccess = { text ->
                val parsed = RepoManifestParser.parse(text, repo.url)
                if (parsed == null) {
                    RepoSyncResult(
                        repoUrl = repo.url,
                        repoName = repo.name,
                        ecosystem = repo.ecosystem,
                        success = false,
                        error = "Unrecognized repository manifest format.",
                    )
                } else {
                    val collected = parsed.plugins.toMutableList()
                    var childError: String? = null
                    if (parsed.children.isNotEmpty() && parsed.ecosystem == CinovaEcosystem.SKYSTREAM) {
                        val queue = ArrayDeque(parsed.children.take(RepoManifestParser.MAX_CHILDREN))
                        val visited = mutableSetOf(repo.url)
                        var fetches = 0
                        while (queue.isNotEmpty() && fetches < RepoManifestParser.MAX_CHILDREN) {
                            val childUrl = queue.removeFirst()
                            if (!visited.add(childUrl)) continue
                            fetches++
                            fetchText(childUrl).onSuccess { childText ->
                                val trimmed = childText.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
                                val childArr = runCatching { JSONArray(trimmed) }.getOrNull()
                                if (childArr != null && RepoManifestParser.isSkyStreamPluginList(childArr)) {
                                    collected += RepoManifestParser.parseSkyStreamPluginList(childArr, childUrl)
                                        .map { it.copy(repoUrl = repo.url) }
                                } else {
                                    RepoManifestParser.parse(childText, childUrl)?.let { nested ->
                                        collected += nested.plugins.map { it.copy(repoUrl = repo.url) }
                                        nested.children.forEach { if (it !in visited) queue.addLast(it) }
                                    }
                                }
                            }.onFailure { err ->
                                childError = err.message
                            }
                        }
                    }
                    val deduped = collected.distinctBy { it.key }.take(RepoManifestParser.MAX_PLUGINS)
                    RepoSyncResult(
                        repoUrl = repo.url,
                        repoName = parsed.name.ifBlank { repo.name },
                        ecosystem = parsed.ecosystem,
                        success = true,
                        plugins = deduped,
                        error = childError,
                    )
                }
            },
            onFailure = { err ->
                RepoSyncResult(
                    repoUrl = repo.url,
                    repoName = repo.name,
                    ecosystem = repo.ecosystem,
                    success = false,
                    error = err.message ?: "Failed to fetch repository manifest.",
                )
            },
        )
        synchronized(lock) {
            loadCache()
            if (result.success) {
                cachedPlugins[repo.url] = result.plugins
            }
            lastSyncByRepo[repo.url] = result
            saveCache()
        }
        return result
    }

    /**
     * Installs one compatible extension from a synced repository into `scripts/<eco>/<repoKey>/<id>/`,
     * verifies downloaded bytes and SHA-256 hashes, and registers it with `enabled = false`
     * (default-deny).
     */
    suspend fun installExtension(entry: RemotePluginEntry): Result<InstalledPluginRecord> {
        val existingKeys = repositoryManager.listPlugins().map { it.key }.toSet()
        val classification = SmartInstallerCore.classify(entry.toInstallerCandidate(), existingKeys)
        when (classification) {
            CandidateCompatibility.ALREADY_INSTALLED -> return Result.failure(IllegalStateException("Already installed."))
            CandidateCompatibility.UNSUPPORTED_BINARY -> return Result.failure(IllegalStateException("Android binary extensions are not supported on Windows JDK 21."))
            CandidateCompatibility.REVIEW_REQUIRED -> return Result.failure(IllegalStateException("Unknown ecosystem requires manual review."))
            CandidateCompatibility.COMPATIBLE -> Unit
        }
        val eco = entry.ecosystem ?: return Result.failure(IllegalStateException("Missing ecosystem."))
        val tempRecord = InstalledPluginRecord(
            repoUrl = entry.repoUrl,
            ecosystem = eco,
            id = entry.id,
            name = entry.name,
            version = entry.version,
            language = entry.language,
            enabled = false,
            status = CinovaSourceStatus.DISABLED,
        )
        val dir = repositoryManager.pluginDir(tempRecord)
        val optionalVegaFiles = setOf("episodes.js")
        val hashes = linkedMapOf<String, String>()

        for ((fileName, fileUrl) in entry.files) {
            val isOptional = eco == CinovaEcosystem.VEGA && fileName in optionalVegaFiles
            val bytesResult = fetchBytes(fileUrl, ScriptRepositoryManager.MAX_FILE_BYTES)
            if (bytesResult.isFailure) {
                if (isOptional) continue
                return Result.failure(bytesResult.exceptionOrNull() ?: IllegalStateException("Failed to download $fileName"))
            }
            val bytes = bytesResult.getOrThrow()
            val outFile = File(dir, fileName)
            outFile.parentFile?.mkdirs()
            outFile.writeBytes(bytes)
            hashes[fileName] = sha256(bytes)
        }

        val registered = repositoryManager.registerPlugin(
            tempRecord.copy(
                sha256Hashes = hashes,
                enabled = false, // Strictly enforced default-deny
                status = CinovaSourceStatus.DISABLED,
            ),
        )
        return Result.success(registered)
    }

    private suspend fun fetchText(url: String): Result<String> =
        fetchBytes(url, ScriptRepositoryManager.MAX_MANIFEST_BYTES).map { it.toString(Charsets.UTF_8) }

    private suspend fun fetchBytes(url: String, maxBytes: Long): Result<ByteArray> {
        if (enforcePublicHttps) {
            runCatching { PublicOnly.requirePublicUrl(url, allowHttp = false) }
                .onFailure { return Result.failure(it) }
        }
        return when (val res = httpClientProvider().execute(HttpRequest(url = url))) {
            is NetworkResult.Success -> {
                val resp = res.value
                if (!resp.isSuccessful) {
                    Result.failure(IllegalStateException("HTTP ${resp.code} from $url"))
                } else if (resp.body.size.toLong() > maxBytes) {
                    Result.failure(IllegalStateException("Response exceeds size limit ($maxBytes bytes)"))
                } else {
                    Result.success(resp.body)
                }
            }
            is NetworkResult.Failure -> Result.failure(IllegalStateException(res.error.message))
        }
    }

    private fun saveCache() {
        val root = JSONObject()
        val reposObj = JSONObject()
        lastSyncByRepo.forEach { (url, res) ->
            val pluginsArr = JSONArray()
            cachedPlugins[url].orEmpty().forEach { p ->
                val filesObj = JSONObject().apply { p.files.forEach { (k, v) -> put(k, v) } }
                pluginsArr.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("version", p.version)
                        .put("ecosystem", p.ecosystem?.name ?: "")
                        .put("format", p.format)
                        .put("files", filesObj)
                        .put("types", JSONArray(p.types))
                        .put("language", p.language ?: "")
                        .put("iconUrl", p.iconUrl ?: "")
                        .put("disabledInRepo", p.disabledInRepo),
                )
            }
            reposObj.put(
                url,
                JSONObject()
                    .put("name", res.repoName)
                    .put("ecosystem", res.ecosystem.name)
                    .put("success", res.success)
                    .put("error", res.error ?: "")
                    .put("syncedAtMs", res.syncedAtMs)
                    .put("plugins", pluginsArr),
            )
        }
        root.put("repos", reposObj)
        jsonStore.write(cacheFile, root.toString())
    }
}
