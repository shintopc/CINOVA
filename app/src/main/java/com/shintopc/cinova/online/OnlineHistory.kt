/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import android.content.Context
import com.shintopc.cinova.storage.AndroidCoreLogger
import kotlinx.coroutines.flow.StateFlow

/**
 * Watch history + resume positions for online titles (one JSON file in app storage).
 */
object OnlineHistory {
    private const val MAX_TITLES = OnlineHistoryStore.MAX_TITLES
    private const val MAX_PROGRESS = OnlineHistoryStore.MAX_PROGRESS
    private const val DONE_FRACTION = OnlineHistoryStore.DONE_FRACTION

    typealias Entry = OnlineHistoryStore.Entry
    typealias Progress = OnlineHistoryStore.Progress

    private val core = OnlineHistoryStore(AndroidCoreLogger)

    /** Most recent first. */
    val entries: StateFlow<List<Entry>> get() = core.entries

    /** Bumps whenever progress changes (for recomposition). */
    val version: StateFlow<Int> get() = core.version

    fun progressKey(api: String, data: String) = core.progressKey(api, data)

    private fun fileFor(context: Context) =
        com.shintopc.cinova.profiles.Profiles.file(context, OnlineHistoryStore.FILE_NAME)

    fun ensureLoaded(context: Context) = core.ensureLoaded(fileFor(context))

    fun progressOf(api: String, data: String): Progress? = core.progressOf(api, data)

    fun entry(api: String, url: String): Entry? = core.entry(api, url)

    internal fun hostFree(s: String): String = core.hostFree(s)

    /** Records progress of what's playing. Finished movies leave "Continue watching". */
    fun record(context: Context, detail: OnlineDetail, version: String, episode: OnlineEpisode?, positionMs: Long, durationMs: Long) {
        ensureLoaded(context)
        if (com.shintopc.cinova.security.Privacy.incognito.value) return
        if (positionMs <= 0L) return
        if (detail.kind == OnlineKind.LIVE) return
        val data = episode?.data ?: detail.playData ?: return
        val entry = core.record(
            targetFile = fileFor(context),
            api = detail.api,
            url = detail.url,
            name = detail.name,
            posterUrl = detail.posterUrl,
            posterHeaders = detail.posterHeaders,
            type = detail.type,
            versionName = version,
            playData = data,
            episodeLabel = episode?.label,
            isEpisode = episode != null,
            positionMs = positionMs,
            durationMs = durationMs,
            adult = AdultContent.isAdult(detail.api, detail.type),
        ) ?: return
        com.shintopc.cinova.widget.ContinueWidget.maybeRefresh(context, "${entry.key}|${entry.episodeData}")
    }

    fun remove(context: Context, api: String, url: String) {
        core.remove(fileFor(context), api, url)
        com.shintopc.cinova.widget.ContinueWidget.refresh(context)
    }

    /** Removes only 18+ titles (and their resume positions). */
    fun clearAdult(context: Context) {
        core.clearWhere(
            targetFile = fileFor(context),
            removeEntry = { isAdult(it) },
            removeProgressKey = { k -> AdultContent.isAdultApi(k.substringBefore('|')) },
        )
    }

    fun isAdult(e: Entry): Boolean = e.adult || AdultContent.isAdult(e.api, e.type) || AdultContent.hasAdultKeyword(e.name)

    /**
     * What feeds, Home and Continue watching may show. 18+ titles are left out when 18+ content is
     * off, or when it is on but kept private; they stay saved and findable through search.
     */
    fun forFeed(
        list: List<Entry>,
        adultOn: Boolean = OnlineSettings.adult.value,
        private: Boolean = OnlineSettings.adultPrivate.value,
        mode: com.shintopc.cinova.profiles.Profiles.ContentMode = com.shintopc.cinova.profiles.Profiles.currentContentMode(),
    ): List<Entry> = when (mode) {
        com.shintopc.cinova.profiles.Profiles.ContentMode.STRICT_BLOCK -> list.filterNot { isAdult(it) }
        com.shintopc.cinova.profiles.Profiles.ContentMode.NSFW_ONLY -> list.filter { isAdult(it) }
        com.shintopc.cinova.profiles.Profiles.ContentMode.STANDARD -> if (adultOn && !private) list else list.filterNot { isAdult(it) }
    }

    fun clear(context: Context) {
        core.clear(fileFor(context))
        com.shintopc.cinova.widget.ContinueWidget.refresh(context)
    }

    /** Blocks until queued writes are on disk (backup, tests). */
    fun flush() = core.flush()

    internal fun resetForTests() = core.resetForTests()

    /** For tests: forget the loaded state, so the next call reads the file again. */
    internal fun unloadForTests() = core.unloadForTests()
}

fun OnlineHistory.Entry.toItem() = OnlineItem(name, url, api, posterUrl, posterHeaders, type)
