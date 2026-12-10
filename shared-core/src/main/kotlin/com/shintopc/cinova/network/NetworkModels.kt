package com.shintopc.cinova.network

enum class ProxyType { DIRECT, HTTP, SOCKS }

data class ProxyConfiguration(
    val type: ProxyType = ProxyType.DIRECT,
    val host: String = "",
    val port: Int = 0,
    val username: String = "",
    val password: String = "",
) {
    val isEnabled: Boolean
        get() = type != ProxyType.DIRECT && host.isNotBlank() && port in 1..65535

    override fun toString(): String =
        "ProxyConfiguration(type=$type, host=$host, port=$port, auth=${username.isNotBlank()})"
}

data class NetworkConfiguration(
    val connectTimeoutMs: Long = 15_000L,
    val readTimeoutMs: Long = 20_000L,
    val writeTimeoutMs: Long = 20_000L,
    val followRedirects: Boolean = true,
    val followSslRedirects: Boolean = true,
    val retryOnConnectionFailure: Boolean = true,
    val maxRequests: Int = 32,
    val maxRequestsPerHost: Int = 6,
    val proxy: ProxyConfiguration = ProxyConfiguration(),
)

enum class HttpMethod { GET, POST }

data class HttpRequest(
    val url: String,
    val method: HttpMethod = HttpMethod.GET,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String? = null,
    val followRedirects: Boolean? = null,
    val connectTimeoutMs: Long? = null,
    val readTimeoutMs: Long? = null,
) {
    companion object {
        fun get(url: String, headers: Map<String, String> = emptyMap()): HttpRequest =
            HttpRequest(url = url, method = HttpMethod.GET, headers = headers)

        fun postText(
            url: String,
            body: String,
            contentType: String = "application/json; charset=utf-8",
            headers: Map<String, String> = emptyMap(),
        ): HttpRequest = HttpRequest(
            url = url,
            method = HttpMethod.POST,
            headers = headers,
            body = body.toByteArray(Charsets.UTF_8),
            contentType = contentType,
        )
    }
}

data class HttpResponse(
    val url: String,
    val code: Int,
    val message: String,
    val headers: Map<String, List<String>>,
    val body: ByteArray,
) {
    val isSuccessful: Boolean get() = code in 200..299

    fun bodyText(): String = body.toString(Charsets.UTF_8)

    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
}

sealed class NetworkError(
    val message: String,
    val cause: Throwable? = null,
) {
    class HttpError(
        val code: Int,
        val statusMessage: String,
        val responseBody: String,
        val url: String,
    ) : NetworkError("HTTP $code $statusMessage ($url)")

    class Timeout(message: String, cause: Throwable? = null) : NetworkError(message, cause)

    class ConnectionFailure(message: String, cause: Throwable? = null) : NetworkError(message, cause)

    class InvalidRequest(message: String, cause: Throwable? = null) : NetworkError(message, cause)

    class Cancelled(message: String = "Request cancelled", cause: Throwable? = null) : NetworkError(message, cause)

    class Unknown(message: String, cause: Throwable? = null) : NetworkError(message, cause)
}

sealed interface NetworkResult<out T> {
    data class Success<T>(val value: T) : NetworkResult<T>
    data class Failure(val error: NetworkError) : NetworkResult<Nothing>

    fun getOrNull(): T? = (this as? Success)?.value
}

inline fun <T, R> NetworkResult<T>.fold(
    onSuccess: (T) -> R,
    onFailure: (NetworkError) -> R
): R = when (this) {
    is NetworkResult.Success -> onSuccess(value)
    is NetworkResult.Failure -> onFailure(error)
}
