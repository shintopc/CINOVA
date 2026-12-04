/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.shintopc.cinova.ui.image.VideoThumbnailFetcher

class MTApplication : Application(), ImageLoaderFactory {
    /**
     * ST-20: extensions keep the application context (`context.applicationContext`) for their
     * settings, so the guard sits here, where every lookup ends (the Activity hands its own lookups
     * here too, X2-3). Device run 43825449454 (api33-lowram): `DonationManager.recordShown` still
     * committed on main with the guard only on the Activity. Yumeiro's own files come back unwrapped.
     */
    override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences =
        com.shintopc.cinova.online.ExtensionPrefs.wrapIfExtension(name, super.getSharedPreferences(name, mode), MTApplication::class.java.classLoader!!)

    override fun onCreate() {
        super.onCreate()
        // The helper process that restarts the app after a restore does nothing else.
        if (com.shintopc.cinova.backup.Restart.isRestartProcess(this)) return
        // Round 12: a staged restore / reset is applied before anything reads a setting or file.
        com.shintopc.cinova.backup.PendingRestore.applyIfAny(this)
        // FF-LOAD: flags read without a context load the saved file (not the defaults); no disk read here.
        FeatureFlags.attach(this)
        // G12 X11-2: the first network request loads the user's DNS settings (not the defaults).
        com.shintopc.cinova.network.NetworkSettings.attach(this)
        // NBUG-13 (ADR-045): proxy settings load with the first request; WebView set-up only when it is on, at idle.
        com.shintopc.cinova.network.AppProxy.attach(this)
        runCatching { com.shintopc.cinova.network.AppProxy.applyWhenIdle(this) }
        // R15: load the settings files the first screen reads, off the main thread.
        com.shintopc.cinova.startup.PrefsWarmup.start(this)
        // Round 2: crash reports are written to the phone (Settings → Crash reports) before anything else can fail.
        runCatching { com.shintopc.cinova.diagnostics.CrashLog.install(this) }
        com.shintopc.cinova.cache.DataCache.init(this)
        DeviceClass.init(this)
        // Must come first: a crashing extension must never take the whole app down.
        com.shintopc.cinova.online.ExtensionGuard.install()
        // FINAL-17 (ADR-049): a full disk inside WorkManager's own threads no longer takes the app down.
        com.shintopc.cinova.diagnostics.DiskFullGuard.install()
        com.shintopc.cinova.security.Privacy.load(this)
        // Foreground/background tracking for seamless (Messenger-style) background updates.
        com.shintopc.cinova.update.AppVisibility.install(this)
        // Round 2: thermal status + battery saver slow polling and extension work down.
        runCatching { com.shintopc.cinova.player.HeatGuard.install(this) }
        // Per-host header profiles that unlocked refused (HTTP 403) streams before.
        runCatching { com.shintopc.cinova.online.AccessLadder.attach(this) }
        // YouTube / YouTube Music (no login): NewPipe init + fresh-link refresher for 403/expiry.
        runCatching { com.shintopc.cinova.youtube.YouTubePlayback.install(this) }
        // F-02 / F-03 (ADR-042): fresh-link refreshers for Telegram posts and TeraBox / DiskWala pages (no I/O here).
        runCatching { com.shintopc.cinova.online.telegram.TelegramPlayback.install(this) }
        runCatching { com.shintopc.cinova.stream.CloudRecapture.install(this) }
        // B-29: TeraBox's API reuses the sign-in the user made in the web view (read lazily, off the main thread).
        com.shintopc.cinova.stream.TeraBoxApi.canPlayAv1 = {
            runCatching {
                android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos
                    .any { !it.isEncoder && it.supportedTypes.any { t -> t.equals("video/av01", true) } }
            }.getOrDefault(false)
        }
        com.shintopc.cinova.stream.TeraBoxApi.cookieSource = { url -> runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull() }
        // DW-BOT-1: DiskWala shares open through a Telegram downloader bot once an account is signed in (read when a link resolves, off the main thread).
        com.shintopc.cinova.stream.StreamResolver.telegramSignedIn = {
            runCatching { com.shintopc.cinova.FeatureFlags.on(this, com.shintopc.cinova.FeatureFlags.Flag.TELEGRAM_LOGIN) && com.shintopc.cinova.online.telegram.td.TgAccounts.signedInHint(this) }.getOrDefault(false)
        }
        runCatching { com.shintopc.cinova.network.Connectivity.start(this) }
        runCatching { com.shintopc.cinova.player.AudioQuality.init(this) }
        runCatching { com.shintopc.cinova.player.VideoPrefs.init(this) }
        runCatching { com.shintopc.cinova.player.Anime4kV2.init(this) }
        runCatching { com.shintopc.cinova.stream.TorrentSettings.init(this) }
        // R15: memory / thread breadcrumbs for crash reports, StrictMode in debug builds.
        runCatching { com.shintopc.cinova.diagnostics.MemoryWatch.install(this) }
        runCatching { com.shintopc.cinova.diagnostics.DevStrictMode.install() }
        // R15: everything below touches disk, Firebase or WorkManager and used to run on the main
        // thread before the first frame. None of it is needed to draw the first screen.
        Thread({
            val app = this
            // Precompile the big pattern tables (release tags, audio languages, source facts, Yumix
            // feed rules) here so the first list that shows a card never compiles them on the main thread.
            runCatching { com.shintopc.cinova.text.RegexWarmup.run() }
            // E4: measured extension speeds (prefs read, so here and not on main).
            runCatching { com.shintopc.cinova.online.ExtensionSpeed.init(app) }
            // FIND-2: remembered title → source matches (prefs read).
            runCatching { com.shintopc.cinova.sources.hub.SourceFinder2.init(app) }
            // TRACK-2: Tracking V2 switch and its queue file (disk read, so here and not on main).
            runCatching { com.shintopc.cinova.tracking.v2.TrackV2.init(app) }
            // ADCHAIN-2: the page browser's ad-filter / short-link switches (prefs read, so here and not on main).
            runCatching { com.shintopc.cinova.online.web.BrowserFilters.start(app) }
            // R16 (ST-7): build the source-menu icons (Material vectors, the Yumix logo) here, not in
            // the first composition on main. Icon getters cache what they build; a race only builds twice.
            runCatching {
                com.shintopc.cinova.ui.screens.online.videoSourceOptions(0, 0, true)
                com.shintopc.cinova.ui.screens.music.musicSourceOptions(0, true)
            }
            // Background work for online videos: new-episode checks and unfinished downloads.
            runCatching { com.shintopc.cinova.online.NewEpisodesWorker.schedule(app) }
            runCatching { com.shintopc.cinova.online.download.OnlineDownloads.resumeQueued(app) }
            runCatching {
                com.shintopc.cinova.online.download.OnlineDownloads.cleanup(app)
                com.shintopc.cinova.online.download.OnlineDownloads.scheduleCleanup(app)
            }
            runCatching { com.shintopc.cinova.backup.AutoBackupWorker.schedule(app) }
            // Time limits for saved pages and website cookies.
            runCatching { com.shintopc.cinova.cache.DataCache.runJanitor(app) }
        }, "yu-startup").apply { priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { com.shintopc.cinova.diagnostics.MemoryWatch.onTrim(this, level) }
        // A closed player kept for its short reopen grace goes at once when memory is tight.
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) runCatching { com.shintopc.cinova.player.PlaybackSession.releaseIfDetached() }
        // E4 part 2: background feed work steps back to one job for a minute when memory is short (FeedThrottle).
        // FE-T1: only when the trim is backed by a real shortage (FeedThrottle.confirmed).
        runCatching { com.shintopc.cinova.online.FeedThrottle.onTrim(this, level) }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { com.shintopc.cinova.diagnostics.MemoryWatch.onTrim(this, android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE) }
        com.shintopc.cinova.online.FeedThrottle.memoryLow()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        // R15: posters share the app's HTTP client (same DNS, pool and request cap) instead of Coil
        // building its own; at most a few bitmaps decode at once (each decode is a memory spike).
        // NBUG-14 (NB14-2): the same client with a named User-Agent (Wikimedia refuses okhttp's).
        .okHttpClient { com.shintopc.cinova.ui.image.ImageHttp.client(this) }
        .fetcherDispatcher(kotlinx.coroutines.Dispatchers.IO.limitedParallelism(if (DeviceClass.lowEnd) 4 else 8))
        .decoderDispatcher(kotlinx.coroutines.Dispatchers.IO.limitedParallelism(if (DeviceClass.lowEnd) 2 else 3))
        .components {
            com.shintopc.cinova.ui.image.ImageDecoders.factories().forEach { add(it) }
            add(VideoThumbnailFetcher.Keyer())
            add(VideoThumbnailFetcher.Factory(this@MTApplication))
        }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (DeviceClass.lowEnd && !Edition.isTv) 0.15 else Edition.imageMemoryShare).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("image_cache")).maxSizeBytes(com.shintopc.cinova.cache.ImageCacheSize.bytes(this)).build() }
        // TV: no crossfade (cheap TV GPUs drop frames while a rail scrolls) and 16-bit posters.
        // Round 13: the same on low-end phones (smooth scrolling over pretty fades).
        .crossfade(if (Edition.isTv || DeviceClass.lowEnd) 0 else 150)
        .allowRgb565(Edition.isTv || DeviceClass.lowEnd)
        .respectCacheHeaders(false)
        .build()
}
