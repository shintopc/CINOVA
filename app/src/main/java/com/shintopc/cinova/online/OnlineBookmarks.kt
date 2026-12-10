/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import android.content.Context
import com.shintopc.cinova.storage.AndroidCoreLogger
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * "My List": saved online titles, grouped by status like CloudStream's library (Watching,
 * Plan to watch, Completed…). Also remembers the episode count seen last, so the new-episode
 * check can tell what's new. Small JSON file in app storage.
 */
object OnlineBookmarks {
    private const val MAX = OnlineBookmarksStore.MAX

    typealias Status = OnlineBookmarksStore.Status
    typealias Mark = OnlineBookmarksStore.Mark
    typealias Change = OnlineBookmarksStore.Change
    typealias Bookmark = OnlineBookmarksStore.Bookmark

    private val core = OnlineBookmarksStore(AndroidCoreLogger)
    @Volatile private var loaded = false

    /** Most recently added first. */
    val items: StateFlow<List<Bookmark>> get() = core.items

    /** F-09: key ("api|url") to the poster mark, rebuilt on every change. Screens read it once, not per card. */
    val marks: StateFlow<Map<String, Mark>> get() = core.marks

    private fun fileFor(context: Context) =
        com.shintopc.cinova.profiles.Profiles.file(context, OnlineBookmarksStore.FILE_NAME)

    fun ensureLoaded(context: Context) {
        core.ensureLoaded(fileFor(context))
        loaded = true
    }

    fun get(api: String, url: String): Bookmark? = core.get(api, url)

    /** In My List. F-09: a Favorite-only title (status NONE) is saved but not listed. */
    fun isSaved(api: String, url: String): Boolean = core.isSaved(api, url)

    fun save(context: Context, item: OnlineItem, status: Status = Status.PLAN, episodes: Int = -1) =
        core.save(fileFor(context), item.api, item.url, item.name, item.posterUrl, item.posterHeaders, item.type, status, episodes)

    /** Adds or removes [item]; returns true when it's saved afterwards. */
    fun toggle(context: Context, item: OnlineItem, episodes: Int = -1): Boolean =
        core.toggle(fileFor(context), item.api, item.url, item.name, item.posterUrl, item.posterHeaders, item.type, episodes)

    /**
     * F-09 poster action. Not saved or Favorite-only: Watch later. Watch later: off again (a Favorite stays).
     * Another status (Watching, Completed…): moved to Watch later.
     */
    fun toggleWatchLater(context: Context, item: OnlineItem): Change =
        core.toggleWatchLater(fileFor(context), item.api, item.url, item.name, item.posterUrl, item.posterHeaders, item.type)

    /** F-09 poster action: flips Favorite. A new Favorite outside My List has no status and no alerts. */
    fun toggleFavorite(context: Context, item: OnlineItem): Change =
        core.toggleFavorite(fileFor(context), item.api, item.url, item.name, item.posterUrl, item.posterHeaders, item.type)

    fun setStatus(context: Context, api: String, url: String, status: Status) =
        core.setStatus(fileFor(context), api, url, status)

    fun setNotify(context: Context, api: String, url: String, notify: Boolean) =
        core.setNotify(fileFor(context), api, url, notify)

    /** The title was opened: remember its episode count and clear its "new" badge. */
    fun seen(context: Context, api: String, url: String, episodes: Int) =
        core.seen(fileFor(context), api, url, episodes)

    /** Background check result: [episodes] now available. Returns how many are new. */
    fun checked(context: Context, api: String, url: String, episodes: Int): Int =
        core.checked(fileFor(context), api, url, episodes)

    fun remove(context: Context, api: String, url: String) =
        core.remove(fileFor(context), api, url)

    internal fun from(o: JSONObject): Bookmark? = core.from(o)

    /** For tests. */
    internal fun reset() {
        core.reset()
        loaded = true
    }

    /** For tests: forget the loaded state, so the next call reads the file again. */
    internal fun unloadForTests() {
        core.unloadForTests()
        loaded = false
    }
}

fun OnlineBookmarks.Bookmark.toItem() = OnlineItem(name, url, api, posterUrl, posterHeaders, type)
