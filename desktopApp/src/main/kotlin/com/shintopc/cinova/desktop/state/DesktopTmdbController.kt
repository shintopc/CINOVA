package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.security.WindowsDpapiSecretBox
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.sources.discovery.TmdbDesktopClient
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@Stable
class DesktopTmdbController(
    private val clientProvider: () -> TmdbDesktopClient = {
        TmdbDesktopClient(DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider())
    },
    private val isEnabledProvider: () -> Boolean = { true },
) {
    companion object {
        private const val STORE = "tmdb_config"
        private const val KEY_API = "api_key_enc"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loadJob: Job? = null

    var hasApiKey by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isLoaded by mutableStateOf(false)
        private set

    var trendingMovies by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var trendingSeries by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var popularMovies by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var popularSeries by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var latestMovies by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var upcomingMovies by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var topRatedMovies by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set
    var topRatedSeries by mutableStateOf<List<CinovaMedia>>(emptyList())
        private set

    fun currentApiKey(): String {
        if (DesktopStorage.isInitialized()) {
            val stored = DesktopStorage.prefs.store(STORE).getString(KEY_API)
            if (!stored.isNullOrBlank()) {
                return WindowsDpapiSecretBox.unprotect(stored).orEmpty().trim()
            }
        }
        return System.getenv("TMDB_API_KEY")?.trim().orEmpty()
    }

    fun refreshKeyStatus() {
        hasApiKey = currentApiKey().isNotEmpty()
    }

    fun saveAndTestKey(rawKey: String) {
        val clean = rawKey.trim()
        if (clean.isEmpty()) {
            errorMessage = "Enter a valid TMDB API key."
            return
        }
        scope.launch {
            isLoading = true
            errorMessage = null
            statusMessage = null
            clientProvider().validateKey(clean).onSuccess {
                if (DesktopStorage.isInitialized()) {
                    DesktopStorage.prefs.store(STORE).putString(KEY_API, WindowsDpapiSecretBox.protect(clean))
                }
                hasApiKey = true
                statusMessage = "TMDB API key verified and saved securely."
                isLoaded = false
                loadHomeFeeds(force = true)
            }.onFailure { err ->
                errorMessage = err.message ?: "TMDB key validation failed."
            }
            isLoading = false
        }
    }

    fun removeKey() {
        if (DesktopStorage.isInitialized()) {
            DesktopStorage.prefs.store(STORE).remove(KEY_API)
        }
        hasApiKey = currentApiKey().isNotEmpty()
        isLoaded = false
        trendingMovies = emptyList()
        trendingSeries = emptyList()
        popularMovies = emptyList()
        popularSeries = emptyList()
        latestMovies = emptyList()
        upcomingMovies = emptyList()
        topRatedMovies = emptyList()
        topRatedSeries = emptyList()
        statusMessage = "TMDB API key removed."
        errorMessage = null
    }

    fun clearFeeds() {
        loadJob?.cancel()
        loadJob = null
        isLoading = false
        isLoaded = false
        trendingMovies = emptyList()
        trendingSeries = emptyList()
        popularMovies = emptyList()
        popularSeries = emptyList()
        latestMovies = emptyList()
        upcomingMovies = emptyList()
        topRatedMovies = emptyList()
        topRatedSeries = emptyList()
        errorMessage = null
    }

    fun loadHomeFeeds(force: Boolean = false) {
        refreshKeyStatus()
        if (!isEnabledProvider()) {
            clearFeeds()
            return
        }
        val key = currentApiKey()
        if (key.isEmpty()) return
        if (!force && (isLoaded || loadJob?.isActive == true)) return
        loadJob?.cancel()
        loadJob = scope.launch {
            isLoading = true
            errorMessage = null
            val client = clientProvider()
            val tm = async { client.trendingMovies(key) }
            val ts = async { client.trendingSeries(key) }
            val pm = async { client.popularMovies(key) }
            val ps = async { client.popularSeries(key) }
            val lm = async { client.latestMovies(key) }
            val um = async { client.upcomingMovies(key) }
            val trm = async { client.topRatedMovies(key) }
            val trs = async { client.topRatedSeries(key) }

            val tmRes = tm.await()
            val tsRes = ts.await()
            val pmRes = pm.await()
            val psRes = ps.await()
            val lmRes = lm.await()
            val umRes = um.await()
            val trmRes = trm.await()
            val trsRes = trs.await()

            if (!isEnabledProvider()) {
                isLoading = false
                return@launch
            }

            tmRes.onSuccess { trendingMovies = it }.onFailure { errorMessage = it.message }
            tsRes.onSuccess { trendingSeries = it }
            pmRes.onSuccess { popularMovies = it }
            psRes.onSuccess { popularSeries = it }
            lmRes.onSuccess { latestMovies = it }
            umRes.onSuccess { upcomingMovies = it }
            trmRes.onSuccess { topRatedMovies = it }
            trsRes.onSuccess { topRatedSeries = it }
            isLoaded = true
            isLoading = false
        }
    }

    fun CinovaMedia.toDesktopCard(): DesktopMediaItem = DesktopMediaItem(
        id = id,
        title = metadata.title,
        category = if (type == CinovaMediaType.SERIES) "Series" else "Movie",
        year = metadata.year ?: 0,
        rating = metadata.rating ?: "—",
        badge = if (type == CinovaMediaType.SERIES) "TV" else "HD",
        accent = if (type == CinovaMediaType.SERIES) Color(0xFF2D8CFF) else Color(0xFFFF7A00),
        description = metadata.description,
        posterUrl = metadata.posterUrl,
    )
}
