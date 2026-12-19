/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 *
 * Adapted to CINOVA's shared OkHttp NetworkClient.
 */
package com.shintopc.cinova.torrenthub.network

import android.content.Context
import com.shintopc.cinova.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class CloudflareChallengeException(url: String) :
    IOException("Cloudflare challenge encountered [url=$url]")

class HttpStatusException(val code: Int, url: String) :
    IOException("HTTP $code [url=$url]")

class TorrentHubHttpClient(private val context: Context? = null) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun client(): OkHttpClient = NetworkClient.get(context)

    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            headers.forEach { (k, v) -> builder.header(k, v) }

            client().newCall(builder.build()).execute().use { resp ->
                if (resp.code == 403 || resp.code == 503) {
                    val cfHeader = resp.header("cf-mitigated")
                    if (cfHeader?.contains("challenge", ignoreCase = true) == true) {
                        throw CloudflareChallengeException(url)
                    }
                }
                if (!resp.isSuccessful) {
                    throw HttpStatusException(resp.code, url)
                }
                resp.body.string()
            }
        }

    suspend fun getJson(url: String, headers: Map<String, String> = emptyMap()): JsonElement? {
        val text = getText(url, headers + ("Accept" to "application/json"))
        if (text.isBlank()) return null
        return runCatching { json.parseToJsonElement(text) }.getOrNull()
    }

    suspend fun postJson(
        url: String,
        payload: JsonElement? = null,
        headers: Map<String, String> = emptyMap(),
    ): JsonElement? = withContext(Dispatchers.IO) {
        val reqBody = (payload?.toString() ?: "").toRequestBody("application/json; charset=utf-8".toMediaType())
        val builder = Request.Builder()
            .url(url)
            .post(reqBody)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        headers.forEach { (k, v) -> builder.header(k, v) }

        client().newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, url)
            val text = resp.body.string()
            if (text.isBlank()) null else runCatching { json.parseToJsonElement(text) }.getOrNull()
        }
    }

    suspend fun submitForm(
        url: String,
        formData: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val formBody = FormBody.Builder().apply {
            formData.forEach { (k, v) -> add(k, v) }
        }.build()
        val builder = Request.Builder()
            .url(url)
            .post(formBody)
            .header("User-Agent", USER_AGENT)
        headers.forEach { (k, v) -> builder.header(k, v) }

        client().newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, url)
            resp.body.string()
        }
    }

    suspend fun getRedirectLocation(url: String): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        NetworkClient.noRedirects(context).newCall(req).execute().use { resp ->
            resp.header("Location")
        }
    }

    suspend fun getBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        client().newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, url)
            resp.body.bytes()
        }
    }

    suspend fun checkReachable(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", USER_AGENT)
                .build()
            client().newCall(req).execute().use { resp ->
                resp.code in 200..499
            }
        }.getOrDefault(false)
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36"
    }
}

fun JsonElement.asObject(): JsonObject = this.jsonObject
fun JsonElement.asArray(): JsonArray = this.jsonArray
fun JsonObject.getObject(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.getArray(key: String): JsonArray? = this[key] as? JsonArray
fun JsonObject.getString(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }

fun JsonObject.getLong(key: String): Long? =
    (this[key] as? JsonPrimitive)?.longOrNull ?: getString(key)?.toLongOrNull()

fun JsonObject.getInt(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull ?: getString(key)?.toIntOrNull()

fun JsonObject.getUInt(key: String): UInt? =
    getLong(key)?.takeIf { it >= 0L }?.toUInt()

fun JsonObject.getBoolean(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull
