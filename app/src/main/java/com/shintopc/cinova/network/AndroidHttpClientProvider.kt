package com.shintopc.cinova.network

import android.content.Context
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.storage.AndroidCoreLogger

/**
 * Android [HttpClientProvider] backed by [NetworkClient.get], preserving SmartDns, AppProxy,
 * AutoBypassInterceptor, and SessionCookies without altering existing Android behavior.
 */
class AndroidHttpClientProvider(
    context: Context,
    logger: CoreLogger = AndroidCoreLogger,
) : HttpClientProvider {
    private val appContext = context.applicationContext
    private val delegate = OkHttpClientProvider(
        logger = logger,
        existingClient = NetworkClient.get(appContext),
    )

    override suspend fun execute(request: HttpRequest): NetworkResult<HttpResponse> =
        delegate.execute(request)

    override fun clearCookies() {
        NetworkClient.cookies.clear()
    }
}
