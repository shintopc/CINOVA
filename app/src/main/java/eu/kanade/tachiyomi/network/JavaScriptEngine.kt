package eu.kanade.tachiyomi.network

import android.content.Context
import com.dokar.quickjs.QuickJs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Small JavaScript evaluator extensions use for packed/obfuscated players. Backed by QuickJS
 * (sandboxed, no Java access from scripts). Arrays come back as Array<String>, matching the
 * original Tachiyomi/Aniyomi contract.
 */
@Suppress("UNUSED_PARAMETER")
class JavaScriptEngine(context: Context) {
    @Suppress("UNCHECKED_CAST")
    suspend fun <T> evaluate(script: String): T = com.shintopc.cinova.sources.ecosystem.QuickJsGuard.mutex.withLock {
        withContext(com.shintopc.cinova.sources.ecosystem.QuickJsGuard.dispatcher) {
            val q = QuickJs.create(com.shintopc.cinova.sources.ecosystem.QuickJsGuard.dispatcher)
            // SRC-1: helper scripts (decoders, unpackers) have no network bindings; 10 s is plenty.
            q.evaluationTimeoutMillis = HELPER_TIMEOUT_MS
            try {
                val result: Any? = q.evaluate<Any?>(script, "extension.js", false)
                when (result) {
                    is List<*> -> result.map { it?.toString() ?: "" }.toTypedArray()
                    is Array<*> -> result.map { it?.toString() ?: "" }.toTypedArray()
                    null, Unit -> null
                    is CharSequence -> result.toString()
                    is Number, is Boolean -> result
                    else -> result.toString()
                } as T
            } finally {
                q.close()
            }
        }
    }

    companion object {
        /** SRC-1: a looping helper script is stopped after this. */
        const val HELPER_TIMEOUT_MS = 10_000L
    }
}
