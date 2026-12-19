package com.shintopc.cinova.sources.stremio

data class StremioCatalog(
    val type: String,
    val id: String,
    val name: String,
    val searchable: Boolean,
    val requiresExtra: Boolean,
)

data class StremioResource(
    val name: String,
    val types: List<String>?,
    val idPrefixes: List<String>?,
)

data class StremioAddon(
    val manifestUrl: String,
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val logo: String?,
    val types: List<String>,
    val idPrefixes: List<String>?,
    val resources: List<StremioResource>,
    val catalogs: List<StremioCatalog>,
) {
    val base: String get() = manifestUrl.removeSuffix("/manifest.json").removeSuffix("/")

    fun supports(resource: String, type: String, id: String?): Boolean {
        val r = resources.firstOrNull { it.name == resource } ?: return false
        val supportedTypes = r.types ?: this.types
        val prefixes = r.idPrefixes ?: this.idPrefixes
        if (supportedTypes.isNotEmpty() && type !in supportedTypes) return false
        if (id != null && !prefixes.isNullOrEmpty() && prefixes.none { id.startsWith(it) }) return false
        return true
    }
}

data class StremioMetaItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
)

data class StremioStreamItem(
    val url: String,
    val title: String,
    val addonName: String,
    val headers: Map<String, String> = emptyMap(),
)
