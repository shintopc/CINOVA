/*
 * CINOVA TorrentHub — Standalone feature module wiring.
 */
package com.shintopc.cinova.torrenthub.domain

import android.content.Context
import com.shintopc.cinova.torrenthub.data.TorrentHubRepository
import com.shintopc.cinova.torrenthub.data.TorrentHubSettings
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.AniLibria
import com.shintopc.cinova.torrenthub.providers.AniRena
import com.shintopc.cinova.torrenthub.providers.AnimeTosho
import com.shintopc.cinova.torrenthub.providers.AudioBookBay
import com.shintopc.cinova.torrenthub.providers.BTDigg
import com.shintopc.cinova.torrenthub.providers.BangumiMoe
import com.shintopc.cinova.torrenthub.providers.BitSearch
import com.shintopc.cinova.torrenthub.providers.BlueRoms
import com.shintopc.cinova.torrenthub.providers.Bt4g
import com.shintopc.cinova.torrenthub.providers.Btsow
import com.shintopc.cinova.torrenthub.providers.Dmhy
import com.shintopc.cinova.torrenthub.providers.EpubLibre
import com.shintopc.cinova.torrenthub.providers.Ext
import com.shintopc.cinova.torrenthub.providers.Eztv
import com.shintopc.cinova.torrenthub.providers.FileMood
import com.shintopc.cinova.torrenthub.providers.FitGirlRepacks
import com.shintopc.cinova.torrenthub.providers.InternetArchiveProvider
import com.shintopc.cinova.torrenthub.providers.Knaben
import com.shintopc.cinova.torrenthub.providers.LimeTorrents
import com.shintopc.cinova.torrenthub.providers.LinuxTrackerProvider
import com.shintopc.cinova.torrenthub.providers.MegaPeer
import com.shintopc.cinova.torrenthub.providers.Mikan
import com.shintopc.cinova.torrenthub.providers.MyPornClub
import com.shintopc.cinova.torrenthub.providers.NekoBT
import com.shintopc.cinova.torrenthub.providers.NoNameClub
import com.shintopc.cinova.torrenthub.providers.Nyaa
import com.shintopc.cinova.torrenthub.providers.OxTorrent
import com.shintopc.cinova.torrenthub.providers.Rutor
import com.shintopc.cinova.torrenthub.providers.SubsPlease
import com.shintopc.cinova.torrenthub.providers.Sukebei
import com.shintopc.cinova.torrenthub.providers.ThePirateBay
import com.shintopc.cinova.torrenthub.providers.TheRarBg
import com.shintopc.cinova.torrenthub.providers.ThirteenThirtySevenX
import com.shintopc.cinova.torrenthub.providers.TokyoToshokan
import com.shintopc.cinova.torrenthub.providers.Torrent9
import com.shintopc.cinova.torrenthub.providers.TorrentDatabase
import com.shintopc.cinova.torrenthub.providers.TorrentDownload
import com.shintopc.cinova.torrenthub.providers.TorrentDownloads
import com.shintopc.cinova.torrenthub.providers.TorrentKitty
import com.shintopc.cinova.torrenthub.providers.TorrentsCSV
import com.shintopc.cinova.torrenthub.providers.Torrentz
import com.shintopc.cinova.torrenthub.providers.UIndex
import com.shintopc.cinova.torrenthub.providers.XXXClub
import com.shintopc.cinova.torrenthub.providers.XXXTracker
import com.shintopc.cinova.torrenthub.providers.Yts
import com.shintopc.cinova.torrenthub.providers.ZeroMagnet

object TorrentHubModule {
    @Volatile
    private var initialized = false

    lateinit var settings: TorrentHubSettings
        private set
    lateinit var repository: TorrentHubRepository
        private set
    lateinit var httpClient: TorrentHubHttpClient
        private set
    lateinit var registry: TorrentProviderRegistry
        private set
    lateinit var searchManager: TorrentSearchManager
        private set

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            settings = TorrentHubSettings(appCtx)
            repository = TorrentHubRepository(appCtx)
            httpClient = TorrentHubHttpClient(appCtx)
            val builtins = listOf(
                AniLibria(httpClient),
                AniRena(httpClient),
                AnimeTosho(httpClient),
                AudioBookBay(httpClient),
                BTDigg(httpClient),
                BangumiMoe(httpClient),
                BitSearch(httpClient),
                BlueRoms(httpClient),
                Bt4g(httpClient),
                Btsow(httpClient),
                Dmhy(httpClient),
                EpubLibre(httpClient),
                Ext(httpClient),
                Eztv(httpClient),
                FileMood(httpClient),
                FitGirlRepacks(httpClient),
                InternetArchiveProvider(httpClient),
                Knaben(httpClient),
                LimeTorrents(httpClient),
                LinuxTrackerProvider(httpClient),
                MegaPeer(httpClient),
                Mikan(httpClient),
                MyPornClub(httpClient),
                NekoBT(httpClient),
                NoNameClub(httpClient),
                Nyaa(httpClient),
                OxTorrent(httpClient),
                Rutor(httpClient),
                SubsPlease(httpClient),
                Sukebei(httpClient),
                ThePirateBay(httpClient),
                TheRarBg(httpClient),
                ThirteenThirtySevenX(httpClient),
                TokyoToshokan(httpClient),
                Torrent9(httpClient),
                TorrentDatabase(httpClient),
                TorrentDownload(httpClient),
                TorrentDownloads(httpClient),
                TorrentKitty(httpClient),
                TorrentsCSV(httpClient),
                Torrentz(httpClient),
                UIndex(httpClient),
                XXXClub(httpClient),
                XXXTracker(httpClient),
                Yts(httpClient),
                ZeroMagnet(httpClient),
            )
            registry = TorrentProviderRegistry(
                builtinProviders = builtins,
                repository = repository,
                settings = settings,
                httpClient = httpClient,
            )
            searchManager = TorrentSearchManager(
                registry = registry,
                settings = settings,
            )
            initialized = true
        }
    }
}
