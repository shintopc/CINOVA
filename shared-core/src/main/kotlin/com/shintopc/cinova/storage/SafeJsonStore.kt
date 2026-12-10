package com.shintopc.cinova.storage

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Platform-independent atomic JSON file persistence, preserving SafeJsonFile's `.tmp` recovery
 * and `.bad` backup behavior without Android framework dependencies.
 */
class SafeJsonStore(
    private val logger: CoreLogger = NoopCoreLogger,
) {
    data class Result<T>(
        val value: T?,
        val recoveredFrom: String? = null,
        val keptBadCopy: Boolean = false,
    )

    private val fileLocks = ConcurrentHashMap<String, Any>()

    private fun lockFor(file: File): Any = fileLocks.computeIfAbsent(file.absolutePath) { Any() }

    fun tmpOf(f: File): File = File(f.parentFile, f.name + ".tmp")

    fun badOf(f: File): File = File(f.parentFile, f.name + ".bad")

    fun <T : Any> read(f: File, parse: (String) -> T): Result<T> = synchronized(lockFor(f)) {
        var mainBroken = false
        if (f.exists()) {
            runCatching { parse(f.readText(Charsets.UTF_8)) }
                .onSuccess { return@synchronized Result(it) }
                .onFailure { e ->
                    mainBroken = true
                    logger.w(TAG, "${f.name} unreadable: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
                }
        }
        val tmp = tmpOf(f)
        val fromTmp = if (tmp.exists()) {
            runCatching { parse(tmp.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        }
        var kept = false
        if (mainBroken) {
            kept = runCatching { f.copyTo(badOf(f), overwrite = true); true }.getOrDefault(false)
        }
        if (fromTmp != null) {
            logger.w(TAG, "${f.name}: recovered from ${tmp.name}")
            return@synchronized Result(fromTmp, recoveredFrom = tmp.name, keptBadCopy = kept)
        }
        if (mainBroken) {
            logger.w(TAG, "${f.name}: kept as ${badOf(f).name} = $kept; starting empty")
        }
        Result(null, keptBadCopy = kept)
    }

    fun write(f: File, text: String) {
        synchronized(lockFor(f)) {
            f.parentFile?.mkdirs()
            val tmp = tmpOf(f)
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }
    }

    private companion object {
        const val TAG = "SafeJsonStore"
    }
}
