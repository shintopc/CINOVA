/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources

import android.content.Context
import com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensions

/** Starts every non-CloudStream source bridge once per process. */
object Bridges {
    @Volatile private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        TachiyomiExtensions.start(app)
        com.shintopc.cinova.sources.stremio.StremioAddons.start(app)
        com.shintopc.cinova.sources.servers.HomeServers.start(app)
        com.shintopc.cinova.sources.js.JsSources.start(app)
        com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.start(app)
        com.shintopc.cinova.sources.drama.YumeiroDrama.start(app)
        com.shintopc.cinova.sources.classics.YumeiroClassics.start(app)
        com.shintopc.cinova.sources.anime.YumeiroAnime.start(app) // ANIME-1
        com.shintopc.cinova.sources.hub.YumeiroHub.startCatalog(app) // E1-A
    }
}
