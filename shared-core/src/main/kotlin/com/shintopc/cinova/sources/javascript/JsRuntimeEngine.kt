package com.shintopc.cinova.sources.javascript

data class JsModule(
    val name: String,
    val code: String,
    val raw: Boolean = false,
)

data class JsExecutionDiagnostics(
    val engineName: String,
    val elapsedMs: Long,
    val httpRequests: Int,
    val blockedRequests: Int,
)

class JsRuntimeException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

interface JsRuntimeEngine {
    val engineName: String
    val engineVersion: String

    suspend fun call(
        storeName: String,
        modules: List<JsModule>,
        entry: String,
        fn: String,
        argsJson: String,
        invoker: String = "__invoke",
        globals: Map<String, String> = emptyMap(),
        preludes: List<String> = emptyList(),
        timeoutMs: Long = 25_000L,
    ): String

    fun diagnostics(): Map<String, String>
    fun shutdown()
}
