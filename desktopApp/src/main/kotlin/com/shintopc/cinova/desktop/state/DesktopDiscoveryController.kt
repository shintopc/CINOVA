package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSourceError
import com.shintopc.cinova.sources.model.HomeCatalogSection
import com.shintopc.cinova.sources.model.OrchestratedHomeEvent
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Native source-driven discovery controller backed directly by [CinovaSourceOrchestrator.loadHome].
 *
 * Queries only enabled catalog-capable providers (e.g., Vega, Zangetsu, Stremio addons).
 * Search-only and stream-only providers are never fabricated into Home rows.
 */
@Stable
class DesktopDiscoveryController(
    private val orchestratorProvider: () -> CinovaSourceOrchestrator,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var loadJob: Job? = null
    private var generation = 0L

    var isLoading by mutableStateOf(false)
        private set
    var isLoaded by mutableStateOf(false)
        private set
    var sections by mutableStateOf<List<HomeCatalogSection>>(emptyList())
        private set
    var allItems by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var errors by mutableStateOf<List<CinovaSourceError>>(emptyList())
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set

    private val mediaIndex = mutableMapOf<String, CinovaMedia>()

    val catalogSourceCount: Int
        get() = orchestratorProvider().activeSources().count { it.capabilities.supportsCatalog }

    val searchOnlySourceCount: Int
        get() = orchestratorProvider().activeSources().count {
            it.capabilities.supportsSearch && !it.capabilities.supportsCatalog
        }

    val streamOnlySourceCount: Int
        get() = orchestratorProvider().activeSources().count {
            it.capabilities.supportsStreams && !it.capabilities.supportsSearch && !it.capabilities.supportsCatalog
        }

    val movies: List<CinovaMedia>
        get() = allItems.filter { it.type == CinovaMediaType.MOVIE }

    val series: List<CinovaMedia>
        get() = allItems.filter { it.type == CinovaMediaType.SERIES || it.type == CinovaMediaType.ANIME }

    fun findMedia(id: String): CinovaMedia? = mediaIndex[id]

    fun clearFeeds() {
        loadJob?.cancel()
        loadJob = null
        generation++
        isLoading = false
        isLoaded = false
        sections = emptyList()
        allItems = emptyList()
        errors = emptyList()
        statusMessage = null
        mediaIndex.clear()
    }

    fun loadHomeFeeds(force: Boolean = false, page: Int = 1) {
        val orchestrator = orchestratorProvider()
        val catalogTargets = orchestrator.activeSources().filter { it.capabilities.supportsCatalog }
        if (catalogTargets.isEmpty()) {
            clearFeeds()
            statusMessage = if (searchOnlySourceCount > 0 || streamOnlySourceCount > 0) {
                "Enabled providers support search/streams only. Use Unified Search (Ctrl+5) or add a catalog-capable provider."
            } else {
                null
            }
            return
        }
        if (!force && (isLoaded || loadJob?.isActive == true)) return

        loadJob?.cancel()
        val gen = ++generation
        isLoading = true
        errors = emptyList()
        statusMessage = null

        loadJob = scope.launch {
            val runningErrors = mutableListOf<CinovaSourceError>()
            orchestrator.loadHome(page = page, bypassCache = force).collect { event ->
                if (gen != generation) return@collect
                when (event) {
                    is OrchestratedHomeEvent.PartialResult -> {
                        sections = event.sections
                        val flat = event.sections.flatMap { it.items }
                        updateIndex(flat)
                        allItems = orchestrator.deduplicateMedia(flat)
                        event.result.error?.let {
                            runningErrors += it
                            errors = runningErrors.toList()
                        }
                    }
                    is OrchestratedHomeEvent.Completed -> {
                        sections = event.sections
                        allItems = event.allItems
                        updateIndex(event.allItems)
                        errors = event.errors
                        isLoaded = true
                        isLoading = false
                        if (event.sections.isEmpty() && event.errors.isEmpty()) {
                            statusMessage = "Enabled catalog providers returned no items."
                        }
                    }
                }
            }
            if (gen == generation) {
                isLoading = false
            }
        }
    }

    private fun updateIndex(items: List<CinovaMedia>) {
        mediaIndex.clear()
        items.forEach { media ->
            mediaIndex[media.id] = media
        }
    }

    fun CinovaMedia.toDesktopCard(): DesktopMediaItem = DesktopMediaItem(
        id = id,
        title = metadata.title,
        category = when (type) {
            CinovaMediaType.SERIES -> "Series"
            CinovaMediaType.ANIME -> "Anime"
            CinovaMediaType.LIVE -> "Live"
            CinovaMediaType.AUDIO -> "Audio"
            else -> "Movie"
        },
        year = metadata.year ?: 0,
        rating = metadata.rating ?: "—",
        badge = when (type) {
            CinovaMediaType.SERIES -> "TV"
            CinovaMediaType.ANIME -> "ANIME"
            else -> ecosystem.label.uppercase().take(8)
        },
        accent = when (type) {
            CinovaMediaType.SERIES -> Color(0xFF2D8CFF)
            CinovaMediaType.ANIME -> Color(0xFFE84393)
            else -> Color(0xFFFF7A00)
        },
        description = metadata.description,
        posterUrl = metadata.posterUrl,
        sourceId = sourceId,
        ecosystem = ecosystem,
        mediaRef = this,
    )
}
