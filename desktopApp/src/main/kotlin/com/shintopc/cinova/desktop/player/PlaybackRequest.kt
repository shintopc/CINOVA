package com.shintopc.cinova.desktop.player

import com.shintopc.cinova.stream.IPTVChannel

/** A channel's immutable media request. Each load receives a fresh header set. */
data class PlaybackRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val userAgent: String? = null,
) {
    companion object {
        fun from(channel: IPTVChannel) = PlaybackRequest(
            url = channel.streamUrl,
            headers = channel.headers.toMap(),
            userAgent = channel.userAgent,
        )
    }
}

/** Encode loadfile's outer key/value list and quote values for mpv's suboption parser. */
internal fun perFileOptions(request: PlaybackRequest): String {
    val options = linkedMapOf<String, String>()
    request.userAgent?.takeIf(String::isNotBlank)?.takeIf(::isSafeHeaderValue)?.let { options["user-agent"] = it }
    val headers = request.headers.entries.mapNotNull { (name, value) ->
        val key = name.trim()
        val validName = key.isNotEmpty() && key.all { it.code in 0x30..0x39 || it.code in 0x41..0x5a || it.code in 0x61..0x7a || it in "!#$%&'*+-.^_`|~" }
        val validValue = isSafeHeaderValue(value)
        if (!validName || !validValue) null
        else "$key: ${escapeStringListItem(value)}"
    }
    if (headers.isNotEmpty()) options["http-header-fields"] = headers.joinToString(",")
    return options.entries.joinToString(",") { (key, value) -> "$key=${quoteSuboption(value)}" }
}

private fun escapeStringListItem(value: String): String = buildString {
    value.forEach { ch ->
        if (ch == '\\' || ch == ',') append('\\')
        append(ch)
    }
}

private fun isSafeHeaderValue(value: String): Boolean = value.all { it == '\t' || it.code >= 0x20 && it.code != 0x7f }

/** mpv's %n% quoting counts UTF-8 bytes, not Kotlin UTF-16 characters. */
private fun quoteSuboption(value: String): String = "%${value.toByteArray(Charsets.UTF_8).size}%$value"

internal fun redactedCommand(args: List<String>): String = when {
    args.firstOrNull() == "loadfile" && args.size > 1 -> args.toMutableList().also {
        it[1] = redactUrl(args[1])
        if (args.size > 4) it[4] = "<per-file request options redacted>"
    }.joinToString(" ")
    args.getOrNull(0) == "set" && args.getOrNull(1) in setOf("http-header-fields", "user-agent") ->
        "set ${args[1]} <redacted>"
    args.firstOrNull() == "sub-add" -> "sub-add <external subtitle path redacted>"
    else -> args.joinToString(" ")
}

internal fun redactedLog(message: String): String = message
    .replace(Regex("(?i)([a-z0-9-]*(?:auth|cookie|key|token|secret|password)[a-z0-9-]*)\\s*:\\s*[^,;\\r\\n]+"), "$1: <redacted>")
    .replace(Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE)) { redactUrl(it.value) }

private fun redactUrl(url: String): String {
    val withoutUserInfo = url.replace(Regex("(?i)(https?://)[^/@\\s]+@"), "$1<redacted>@")
    return withoutUserInfo.substringBefore('?').substringBefore('#') +
        (if ('?' in withoutUserInfo) "?<redacted>" else "") +
        (if ('#' in withoutUserInfo) "#<redacted>" else "")
}

internal fun playbackErrorMessage(code: Int, detail: String): String {
    val status = Regex("\\b(403|404|5\\d\\d)\\b").find(detail)?.value?.toIntOrNull()
    if (status != null) return when {
        status == 403 -> "The stream server denied access (HTTP 403). Check playlist credentials and request headers."
        status == 404 -> "The stream was not found (HTTP 404). The playlist URL may be outdated."
        else -> "The stream server returned HTTP $status. Try again later."
    }
    if (detail.contains("timeout", ignoreCase = true) || detail.contains("timed out", ignoreCase = true)) {
        return "The stream connection timed out. Check the network and try again."
    }
    if (detail.contains("codec", ignoreCase = true) || detail.contains("unsupported", ignoreCase = true)) {
        return "This stream uses a format or codec that the player cannot decode."
    }
    return if (code == -13) "Could not open the stream. Check its URL, server access, and network connection."
    else "Playback failed. Check the stream URL, server access, and network connection."
}

internal fun httpFailureDetail(line: String): String? {
    val pattern = Regex("(?i)\\b(?:http(?:/\\d(?:\\.\\d)?)?(?:\\s+(?:error|response))?|server (?:replied|returned)|status(?: code)?)\\D{0,12}(403|404|5\\d\\d)\\b")
    return pattern.find(line)?.groupValues?.get(1)?.let { "HTTP $it" }
}

internal fun stateAfterEnd(reason: Int, error: Int): PlaybackState = when {
    reason == 4 || error < 0 -> PlaybackState.ERROR
    reason == 0 -> PlaybackState.ENDED
    else -> PlaybackState.STOPPED
}
