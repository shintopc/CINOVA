/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.data

import android.content.Context
import com.shintopc.cinova.storage.AndroidKeyValueStoreProvider
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

/**
 * How often each video was started — device files, Yumix titles and YouTube videos — so Home's
 * "Most played" can rank videos next to songs (songs already carry a play count in the media
 * database). Stored only on this phone (prefs "play_counts"), capped, and never written while
 * incognito is on.
 */
object PlayCounts {
    typealias Kind = PlayCountsStore.Kind
    typealias Entry = PlayCountsStore.Entry

    private val core = PlayCountsStore()
    val entries: StateFlow<List<Entry>> get() = core.entries

    private fun store(context: Context) = AndroidKeyValueStoreProvider(context).store(PlayCountsStore.PREFS)

    fun ensureLoaded(context: Context) = core.ensureLoaded(store(context))

    /** Counts one start of a video. Ignored while incognito is on. */
    fun record(
        context: Context,
        kind: Kind,
        id: String,
        title: String,
        subtitle: String,
        thumbnail: String?,
        headers: Map<String, String> = emptyMap(),
        api: String? = null,
        url: String? = null,
        now: Long = System.currentTimeMillis(),
        adult: Boolean? = null,
    ) {
        if (id.isBlank() || com.shintopc.cinova.security.Privacy.incognito.value) return
        com.shintopc.cinova.stats.ActivityLog.addPlay(
            context,
            when (kind) {
                Kind.DEVICE -> com.shintopc.cinova.stats.StatsMath.Kind.DEVICE
                Kind.ONLINE -> com.shintopc.cinova.stats.StatsMath.Kind.ONLINE
                Kind.YOUTUBE -> com.shintopc.cinova.stats.StatsMath.Kind.YOUTUBE
            },
        )
        core.record(store(context), kind, id, title, subtitle, thumbnail, headers, api, url, now, adult)
    }

    /**
     * NBUG-11 (ADR-023): entries saved before the 18+ mark get it once [resolve] can tell (the
     * extension has loaded, or Continue watching knows the title). Saved only if something changed.
     * Call off the main thread.
     */
    fun learnAdult(context: Context, resolve: (Entry) -> Boolean?) =
        core.learnAdult(store(context), resolve)

    /** Most played first; ties go to the most recent. */
    fun rank(list: List<Entry>): List<Entry> = core.rank(list)

    fun remove(context: Context, kind: Kind, id: String) =
        core.remove(store(context), kind, id)

    fun clear(context: Context) =
        core.clear(store(context))

    internal fun parse(a: JSONArray): List<Entry> = core.parse(a)

    internal fun resetForTests() = core.resetForReload()
}
