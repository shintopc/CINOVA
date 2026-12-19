package com.shintopc.cinova.sources.api

import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSeason
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceConfiguration
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.CinovaSubtitle

interface CinovaSource {
    val id: String
    val name: String
    val ecosystem: CinovaEcosystem
    val language: String?
    val capabilities: CinovaSourceCapabilities
    val status: CinovaSourceStatus
    val repositoryUrl: String? get() = null

    suspend fun getHome(page: Int = 1): Map<String, List<CinovaMedia>> = emptyMap()
    suspend fun search(query: CinovaSearchQuery): List<CinovaMedia> = emptyList()
    suspend fun getDetails(media: CinovaMedia): CinovaMedia = media
    suspend fun getSeasons(media: CinovaMedia): List<CinovaSeason> = emptyList()
    suspend fun getStreams(
        id: String,
        type: CinovaMediaType,
        season: Int? = null,
        episode: Int? = null,
    ): List<CinovaStream> = emptyList()
    suspend fun getSubtitles(id: String, type: CinovaMediaType): List<CinovaSubtitle> = emptyList()
}

interface CinovaSourceEngine {
    val ecosystem: CinovaEcosystem
    val displayName: String
    val status: CinovaSourceStatus

    suspend fun initialize(configuration: CinovaSourceConfiguration = CinovaSourceConfiguration())
    suspend fun shutdown()
    fun sources(): List<CinovaSource>
    suspend fun healthCheck(): Boolean = status == CinovaSourceStatus.READY
    fun diagnostics(): Map<String, String> = mapOf("ecosystem" to ecosystem.name, "status" to status.name)
}
