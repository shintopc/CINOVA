package com.shintopc.cinova.sources.security

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Safe ZIP archive reader that enforces entry allowlists, entry count limits, and byte caps to
 * prevent zip-slip path traversal and zip-bomb resource exhaustion.
 */
object SafeZip {
    const val DEFAULT_MAX_ENTRY_BYTES = 4L * 1024 * 1024
    const val DEFAULT_MAX_ENTRIES = 64

    fun readAllowedEntries(
        zipFile: File,
        allowedNames: Set<String>,
        maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
    ): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        var count = 0
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                count++
                require(count <= maxEntries) { "Archive exceeds maximum entry count ($maxEntries)" }
                if (entry.isDirectory) continue
                val rawName = entry.name.replace('\\', '/')
                require(!rawName.startsWith("/") && !rawName.split('/').contains("..")) {
                    "Rejected unsafe archive path: ${entry.name}"
                }
                val baseName = rawName.substringAfterLast('/')
                if (baseName !in allowedNames) continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = zis.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= maxEntryBytes) { "Archive entry $baseName exceeds $maxEntryBytes bytes" }
                    out.write(buf, 0, n)
                }
                result[baseName] = out.toByteArray()
            }
        }
        return result
    }
}
