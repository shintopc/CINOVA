package com.shintopc.cinova.downloads

import java.io.File

/**
 * Manages CINOVA-owned download directories, safe filenames, collision avoidance, disk space
 * checks, and canonical-path-checked deletion (never deletes files outside the managed root).
 */
class DownloadStorageManager(
    @Volatile var rootDir: File,
) {
    private val illegalChars = Regex("""[<>:"/\\|?*\u0000-\u001F]""")
    private val multiSpace = Regex("""\s+""")

    fun sanitizeFileName(raw: String, fallback: String = "media"): String {
        val cleaned = raw.trim()
            .replace(illegalChars, "_")
            .replace(multiSpace, " ")
            .trim('.', ' ')
            .take(120)
        return cleaned.ifBlank { fallback }
    }

    fun folderFor(request: DownloadRequest): File {
        val base = when (request.mediaType) {
            DownloadMediaType.MOVIE -> File(rootDir, "Movies")
            DownloadMediaType.SERIES, DownloadMediaType.EPISODE -> {
                val showDir = File(File(rootDir, "Series"), sanitizeFileName(request.title, "Series"))
                if (request.seasonNumber != null) File(showDir, "Season ${request.seasonNumber}") else showDir
            }
            DownloadMediaType.OTHER -> File(rootDir, "Other")
        }
        base.mkdirs()
        return base
    }

    fun resolveUniqueDestination(request: DownloadRequest): File {
        val dir = folderFor(request)
        val rawHint = request.fileNameHint?.takeIf { it.isNotBlank() }
            ?: buildString {
                append(request.title)
                if (request.seasonNumber != null && request.episodeNumber != null) {
                    append(" S%02dE%02d".format(request.seasonNumber, request.episodeNumber))
                }
                append(guessExtension(request.sourceUrl))
            }
        val safe = sanitizeFileName(rawHint, "download.mp4")
        val dot = safe.lastIndexOf('.')
        val stem = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ".mp4"

        var candidate = File(dir, "$stem$ext")
        var counter = 1
        while (candidate.exists() || File(dir, "${candidate.name}.part").exists()) {
            candidate = File(dir, "$stem ($counter)$ext")
            counter++
        }
        return candidate
    }

    fun partFileOf(dest: File): File = File(dest.parentFile, "${dest.name}.part")

    fun isManagedPath(file: File): Boolean = runCatching {
        val rootCanonical = rootDir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
        val targetCanonical = file.canonicalPath
        targetCanonical.startsWith(rootCanonical)
    }.getOrDefault(false)

    fun safeDelete(path: String): Boolean {
        val target = File(path)
        if (!isManagedPath(target)) return false
        val part = partFileOf(target)
        val deletedMain = if (target.exists()) target.delete() else true
        val deletedPart = if (part.exists()) part.delete() else true
        return deletedMain && deletedPart
    }

    fun freeSpaceBytes(): Long = runCatching {
        rootDir.mkdirs()
        rootDir.usableSpace
    }.getOrDefault(-1L)

    fun totalSpaceBytes(): Long = runCatching {
        rootDir.mkdirs()
        rootDir.totalSpace
    }.getOrDefault(-1L)

    fun validateWritable(): String? {
        return try {
            rootDir.mkdirs()
            if (!rootDir.isDirectory) return "Download path is not a directory: ${rootDir.absolutePath}"
            val probe = File(rootDir, ".cinova_write_probe")
            probe.writeText("ok")
            probe.delete()
            null
        } catch (t: Throwable) {
            "Download directory is not writable: ${t.message ?: t.javaClass.simpleName}"
        }
    }

    private fun guessExtension(url: String): String {
        val clean = url.substringBefore('?').lowercase()
        return when {
            clean.endsWith(".mkv") -> ".mkv"
            clean.endsWith(".webm") -> ".webm"
            clean.endsWith(".ts") -> ".ts"
            clean.endsWith(".mov") -> ".mov"
            clean.endsWith(".m3u8") -> ".ts"
            else -> ".mp4"
        }
    }
}
