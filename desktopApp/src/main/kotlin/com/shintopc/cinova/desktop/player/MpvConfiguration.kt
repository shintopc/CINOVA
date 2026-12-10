package com.shintopc.cinova.desktop.player

data class MpvConfiguration(
    val libraryPath: String? = System.getProperty("mpv.library.path")
        ?: System.getenv("MPV_LIBRARY_PATH"),
    val cacheDir: String? = null,
    val hwdec: String = "auto-safe",
    val vo: String = "gpu",
    val ao: String = "wasapi",
    val ytdl: Boolean = false,
    val extraOptions: Map<String, String> = emptyMap(),
) {
    fun toOptionList(): List<Pair<String, String>> = buildList {
        add("hwdec" to hwdec)
        add("vo" to vo)
        add("ao" to ao)
        // mpv's boolean parser expects yes/no (Kotlin's true/false strings are rejected).
        add("ytdl" to if (ytdl) "yes" else "no")
        extraOptions.forEach { (k, v) -> add(k to v) }
    }
}
