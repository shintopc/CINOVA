package com.shintopc.cinova.sources.smb

data class SmbShareConfig(
    val id: String,
    val name: String,
    val url: String,
    val username: String = "",
    val password: String = "",
) {
    fun parsedLocation(): ParsedSmbUrl = ParsedSmbUrl.parse(url)
}

data class ParsedSmbUrl(
    val host: String,
    val shareName: String,
    val basePath: String,
) {
    companion object {
        fun parse(rawUrl: String): ParsedSmbUrl {
            val clean = rawUrl.trim()
                .removePrefix("smb://")
                .trim('/')
                .replace('\\', '/')
            val parts = clean.split('/').filter { it.isNotEmpty() }
            require(parts.size >= 2) { "Use smb://host/share" }
            return ParsedSmbUrl(
                host = parts[0],
                shareName = parts[1],
                basePath = parts.drop(2).joinToString("\\"),
            )
        }
    }
}

data class SmbEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
) {
    val isPlayableMedia: Boolean
        get() {
            if (isDirectory) return false
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext in MEDIA_EXTENSIONS
        }

    companion object {
        private val MEDIA_EXTENSIONS = setOf(
            "mp4", "mkv", "avi", "mov", "webm", "ts", "m2ts", "m3u8", "flv", "wmv", "mp3", "flac", "aac", "m4a",
        )
    }
}
