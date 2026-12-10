package com.shintopc.cinova.network

import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap

interface CookieStore {
    fun cookiesFor(url: String): Map<String, String>
    fun save(url: String, setCookieHeaders: List<String>)
    fun clear()
}

/**
 * In-memory cookie jar applied as an OkHttp network interceptor so cookies set on redirect hops
 * are preserved and merged with caller-supplied `Cookie` headers rather than overwriting them.
 */
class InMemoryCookieStore(
    private val maxCookies: Int = 300,
) : CookieStore, Interceptor {
    private val store = ConcurrentHashMap<String, Cookie>()

    override fun clear() {
        store.clear()
    }

    override fun cookiesFor(url: String): Map<String, String> {
        val httpUrl = url.toHttpUrlOrNull() ?: return emptyMap()
        return matchingCookies(httpUrl).associate { it.name to it.value }
    }

    override fun save(url: String, setCookieHeaders: List<String>) {
        val httpUrl = url.toHttpUrlOrNull() ?: return
        saveForUrl(httpUrl, setCookieHeaders)
    }

    private fun matchingCookies(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        store.entries.removeAll { it.value.expiresAt < now }
        return store.values.filter { it.matches(url) }
    }

    private fun saveForUrl(url: HttpUrl, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        val headers = Headers.Builder().apply {
            setCookieHeaders.forEach { add("Set-Cookie", it) }
        }.build()
        Cookie.parseAll(url, headers).forEach { c ->
            store["${c.name}|${c.domain}|${c.path}"] = c
        }
        if (store.size > maxCookies) {
            store.keys.take(store.size - maxCookies).forEach { store.remove(it) }
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        val jar = matchingCookies(request.url)
        if (jar.isNotEmpty()) {
            val existing = request.header("Cookie")?.takeIf { it.isNotBlank() }
            val existingNames = existing?.split(';')?.map { it.substringBefore('=').trim() }?.toSet().orEmpty()
            val extra = jar.filter { it.name !in existingNames }.joinToString("; ") { "${it.name}=${it.value}" }
            if (extra.isNotEmpty()) {
                request = request.newBuilder()
                    .header("Cookie", listOfNotNull(existing, extra).joinToString("; "))
                    .build()
            }
        }
        val response = chain.proceed(request)
        saveForUrl(request.url, response.headers("Set-Cookie"))
        return response
    }
}
