package com.shintopc.cinova.network

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Pure-JVM OkHttp-backed [HttpClientProvider] with coroutine cancellation, configurable
 * timeouts/redirects/proxies, and cookie merging across redirects.
 */
class OkHttpClientProvider(
    val configuration: NetworkConfiguration = NetworkConfiguration(),
    private val logger: CoreLogger = NoopCoreLogger,
    private val cookieStore: InMemoryCookieStore = InMemoryCookieStore(),
    dns: Dns = Dns.SYSTEM,
    existingClient: OkHttpClient? = null,
) : HttpClientProvider {

    val client: OkHttpClient = existingClient ?: buildClient(configuration, cookieStore, dns)

    override suspend fun execute(request: HttpRequest): NetworkResult<HttpResponse> {
        val okRequest = try {
            buildOkHttpRequest(request)
        } catch (t: Throwable) {
            return NetworkResult.Failure(NetworkError.InvalidRequest("Invalid request URL or headers: ${request.url}", t))
        }

        val callClient = applyPerRequestOverrides(request)
        val call = callClient.newCall(okRequest)

        return try {
            val response = call.awaitResponse()
            response.use { r ->
                val headers = buildMap<String, List<String>> {
                    for (name in r.headers.names()) {
                        put(name, r.headers.values(name))
                    }
                }
                val bytes = r.body.bytes()
                NetworkResult.Success(
                    HttpResponse(
                        url = r.request.url.toString(),
                        code = r.code,
                        message = r.message,
                        headers = headers,
                        body = bytes,
                    ),
                )
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: SocketTimeoutException) {
            logger.w(TAG, "Timeout on ${request.method} ${request.url}", e)
            NetworkResult.Failure(NetworkError.Timeout(e.message ?: "Request timed out", e))
        } catch (e: IOException) {
            if (call.isCanceled()) {
                NetworkResult.Failure(NetworkError.Cancelled("Request cancelled", e))
            } else {
                logger.w(TAG, "Connection failure on ${request.method} ${request.url}", e)
                NetworkResult.Failure(NetworkError.ConnectionFailure(e.message ?: "Network connection failed", e))
            }
        } catch (t: Throwable) {
            logger.e(TAG, "Unexpected network error on ${request.url}", t)
            NetworkResult.Failure(NetworkError.Unknown(t.message ?: "Unexpected network error", t))
        }
    }

    override fun clearCookies() {
        cookieStore.clear()
    }

    private fun applyPerRequestOverrides(request: HttpRequest): OkHttpClient {
        val needsCustom = request.followRedirects != null ||
            request.connectTimeoutMs != null ||
            request.readTimeoutMs != null
        if (!needsCustom) return client
        return client.newBuilder().apply {
            request.followRedirects?.let {
                followRedirects(it)
                followSslRedirects(it)
            }
            request.connectTimeoutMs?.let { connectTimeout(it, TimeUnit.MILLISECONDS) }
            request.readTimeoutMs?.let { readTimeout(it, TimeUnit.MILLISECONDS) }
        }.build()
    }

    private fun buildOkHttpRequest(request: HttpRequest): Request {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (k, v) ->
            if (k.isNotBlank()) builder.header(k, v)
        }
        when (request.method) {
            HttpMethod.GET -> builder.get()
            HttpMethod.POST -> {
                val mediaType = request.contentType?.toMediaTypeOrNull()
                val body = (request.body ?: ByteArray(0)).toRequestBody(mediaType)
                builder.post(body)
            }
        }
        return builder.build()
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    companion object {
        private const val TAG = "OkHttpClientProvider"

        fun buildClient(
            config: NetworkConfiguration,
            cookieStore: InMemoryCookieStore,
            dns: Dns,
        ): OkHttpClient {
            val builder = OkHttpClient.Builder()
                .dispatcher(Dispatcher().apply {
                    maxRequests = config.maxRequests
                    maxRequestsPerHost = config.maxRequestsPerHost
                })
                .connectionPool(ConnectionPool(10, 2, TimeUnit.MINUTES))
                .dns(dns)
                .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(config.writeTimeoutMs, TimeUnit.MILLISECONDS)
                .followRedirects(config.followRedirects)
                .followSslRedirects(config.followSslRedirects)
                .retryOnConnectionFailure(config.retryOnConnectionFailure)
                .addNetworkInterceptor(cookieStore)

            if (config.proxy.isEnabled) {
                val proxyType = when (config.proxy.type) {
                    ProxyType.HTTP -> Proxy.Type.HTTP
                    ProxyType.SOCKS -> Proxy.Type.SOCKS
                    ProxyType.DIRECT -> Proxy.Type.DIRECT
                }
                builder.proxy(Proxy(proxyType, InetSocketAddress(config.proxy.host, config.proxy.port)))
                if (config.proxy.username.isNotBlank()) {
                    val credential = Credentials.basic(config.proxy.username, config.proxy.password)
                    builder.proxyAuthenticator(object : Authenticator {
                        override fun authenticate(route: Route?, response: Response): Request? {
                            if (response.request.header("Proxy-Authorization") != null) return null
                            return response.request.newBuilder()
                                .header("Proxy-Authorization", credential)
                                .build()
                        }
                    })
                }
            }

            return builder.build()
        }
    }
}

/** Creates a default pure-JVM [HttpClientProvider] backed by OkHttp and [Dns.SYSTEM]. */
fun createDefaultHttpClientProvider(
    configuration: NetworkConfiguration = NetworkConfiguration(),
    logger: CoreLogger = NoopCoreLogger,
): HttpClientProvider = OkHttpClientProvider(
    configuration = configuration,
    logger = logger,
)
