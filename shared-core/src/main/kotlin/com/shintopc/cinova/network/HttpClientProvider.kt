package com.shintopc.cinova.network

interface HttpClientProvider {
    suspend fun execute(request: HttpRequest): NetworkResult<HttpResponse>

    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): NetworkResult<String> {
        return when (val res = execute(HttpRequest.get(url, headers))) {
            is NetworkResult.Failure -> res
            is NetworkResult.Success -> {
                val r = res.value
                if (r.isSuccessful) {
                    NetworkResult.Success(r.bodyText())
                } else {
                    NetworkResult.Failure(
                        NetworkError.HttpError(
                            code = r.code,
                            statusMessage = r.message,
                            responseBody = r.bodyText(),
                            url = r.url,
                        ),
                    )
                }
            }
        }
    }

    fun clearCookies()
}
