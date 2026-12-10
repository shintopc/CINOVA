package com.shintopc.cinova.desktop.network

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.HttpRequest
import com.shintopc.cinova.network.NetworkResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.util.Collections

/**
 * Bounded in-memory image cache for channel logos loaded off the UI thread
 * via [HttpClientProvider].
 */
class DesktopImageCache(
    private val httpClientProvider: () -> HttpClientProvider?,
    private val maxEntries: Int = 200,
) {
    private val cache = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap?>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap?>): Boolean {
                return size > maxEntries
            }
        },
    )
    private val inflightMutex = Mutex()

    fun peek(url: String?): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        return cache[url]
    }

    suspend fun load(url: String?): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        if (cache.containsKey(url)) return cache[url]

        val client = httpClientProvider() ?: return null
        return withContext(Dispatchers.IO) {
            inflightMutex.withLock {
                if (cache.containsKey(url)) return@withContext cache[url]
                val decoded = when (val res = client.execute(HttpRequest(url = url, readTimeoutMs = 8_000L))) {
                    is NetworkResult.Success -> {
                        val bytes = res.value.body
                        if (bytes.isEmpty() || bytes.size > MAX_LOGO_BYTES) {
                            null
                        } else {
                            runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
                        }
                    }
                    is NetworkResult.Failure -> null
                }
                cache[url] = decoded
                decoded
            }
        }
    }

    companion object {
        private const val MAX_LOGO_BYTES = 2 * 1024 * 1024
    }
}
