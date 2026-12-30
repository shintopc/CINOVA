/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.online

import com.shintopc.cinova.ui.components.Suggestion.Kind as SuggestionKind
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.OnlineItem
import kotlinx.coroutines.flow.collectLatest
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.ui.components.StateMessage
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.theme.DarkOutline
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface ProviderResult {
    data object Searching : ProviderResult
    data class Done(val items: List<OnlineItem>) : ProviderResult
    data class Failed(val message: String) : ProviderResult
}

/**
 * Last finished search, so coming back from a title page shows the same results instantly
 * instead of clearing the list and asking every extension again.
 */
private object OnlineSearchMemory {
    var key: String? = null
    var results: Map<String, ProviderResult> = emptyMap()
}

/**
 * Pure disposal decision for CINOVA NEXUS search sessions (P1-6).
 * Cancels obsolete search work when leaving Search, while preserving it across
 * configuration changes and verified pushes to [detailRoute].
 */
internal fun shouldCancelNexusSessionOnDispose(
    nexusOn: Boolean,
    isChangingConfigurations: Boolean,
    currentDestinationRoute: String?,
    detailRoute: String = com.shintopc.cinova.ui.navigation.Screen.OnlineTitle.route,
): Boolean = nexusOn && !isChangingConfigurations && currentDestinationRoute != detailRoute

private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext?.findActivity()
    else -> null
}

/** Searches every enabled extension at once; results appear per source as they arrive. */
@Composable
fun OnlineSearchScreen(
    onBack: () -> Unit,
    onOpenTitle: (OnlineItem) -> Unit,
    onOpenExtensions: () -> Unit,
    onSearchTorrents: ((String) -> Unit)? = null,
    currentRoute: (() -> String?)? = null,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val engine by ExtensionManager.state.collectAsState()
    LaunchedEffect(Unit) { ExtensionManager.start(context) }
    // 18+ off: adult-only extensions that are still installed (18+ was on earlier) are not searched,
    // and NSFW-typed items from mixed sources are dropped. With 18+ on (private or not) search finds them.
    val adultOn by com.shintopc.cinova.online.OnlineSettings.adult.collectAsState()
    val adultPrivate by com.shintopc.cinova.online.OnlineSettings.adultPrivate.collectAsState()
    val allProfiles by com.shintopc.cinova.profiles.Profiles.profiles.collectAsState()
    val currentProfileId by com.shintopc.cinova.profiles.Profiles.currentFlow.collectAsState()
    val contentMode = remember(allProfiles, currentProfileId) {
        allProfiles.firstOrNull { it.id == currentProfileId }?.contentMode ?: com.shintopc.cinova.profiles.Profiles.ContentMode.STANDARD
    }
    // SPEED-4: search starts with the extensions loaded so far (engine.usable), like Yumix; before it waited for
    // every installed extension to load (engine.ready).
    val providers = remember(engine.generation, engine.usable, adultOn, adultPrivate, contentMode) {
        if (!engine.usable) emptyList()
        else ExtensionManager.providers().filter {
            com.shintopc.cinova.online.AdultContent.allowProvider(it.name, adultOn, adultPrivate, forFeed = false, mode = contentMode)
        }
    }

    // F-08: a search started from Upcoming arrives with its title already typed and submitted.
    val pending = remember { OnlineSearchPending.take() }
    var text by rememberSaveable { mutableStateOf(pending.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(pending.orEmpty()) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var retryQuery by rememberSaveable { mutableStateOf<String?>(null) }
    val results = remember { mutableStateMapOf<String, ProviderResult>() }
    val history = remember { mutableStateListOf<String>().apply { addAll(SearchHistory.load(context)) } }
    val focus = remember { FocusRequester() }
    // True while the user is typing: shows the typeahead list until a search is committed.
    var typing by remember { mutableStateOf(false) }
    val bookmarks by com.shintopc.cinova.online.OnlineBookmarks.items.collectAsState()
    val watched by com.shintopc.cinova.online.OnlineHistory.entries.collectAsState()
    LaunchedEffect(Unit) { if (submitted.isEmpty()) runCatching { focus.requestFocus() } }

    val nexusOn = remember { com.shintopc.cinova.FeatureFlags.on(context, com.shintopc.cinova.FeatureFlags.Flag.NEXUS_SEARCH) }
    val unifiedOn = remember { nexusOn || com.shintopc.cinova.FeatureFlags.on(context, com.shintopc.cinova.FeatureFlags.Flag.UNIFIED_SEARCH) }
    val nexusState by com.shintopc.cinova.online.nexus.NexusSearchEngine.state.collectAsState()
    val latestCurrentRoute = androidx.compose.runtime.rememberUpdatedState(currentRoute)
    androidx.compose.runtime.DisposableEffect(nexusOn) {
        onDispose {
            // P1-6: only preserve the NEXUS session on configuration change or when the back stack
            // actually moved to Screen.OnlineTitle (never from a pre-click boolean flag).
            val changingConfigs = context.findActivity()?.isChangingConfigurations == true
            val destRoute = latestCurrentRoute.value?.invoke()
            if (shouldCancelNexusSessionOnDispose(nexusOn, changingConfigs, destRoute)) {
                com.shintopc.cinova.online.nexus.NexusSearchEngine.cancel()
            }
        }
    }
    LaunchedEffect(nexusOn, providers.isNotEmpty()) {
        if (nexusOn && providers.isNotEmpty()) {
            val pins = com.shintopc.cinova.online.PinnedExtensions.pins.value
            val top = com.shintopc.cinova.online.nexus.ProviderScheduler.schedule(providers, pins).map { it.api }
            OnlineRepository.warmSearchProviders(top)
        }
    }

    // Debounced live search; pressing Search submits immediately.
    // CINOVA NEXUS uses adaptive debouncing (avoids hammering providers on 2-3 char prefixes).
    LaunchedEffect(text, nexusOn) {
        val q = text.trim()
        if (nexusOn) {
            val wait = com.shintopc.cinova.online.nexus.NexusSearchEngine.adaptiveDebounceMs(q, explicitSubmit = false)
            if (q.isEmpty()) {
                submitted = ""
            } else if (wait < 0L) {
                // Local-only stage handled inside NexusSearchEngine when submitted changes
                return@LaunchedEffect
            } else if (q != submitted) {
                delay(wait)
                submitted = q
            }
        } else {
            if (q.length >= 2 && q != submitted) { delay(450); submitted = q }
            if (q.isEmpty()) submitted = ""
        }
    }
    // Keyed on the *names* of the sources: a new engine snapshot (another extension finished
    // loading) used to clear the results mid-search and start over.
    val providerNames = remember(providers) { providers.map { it.name }.sorted() }
    // SPEED-4: the search is keyed on the words only. Extensions that finish loading during a search join it
    // (SearchJoin.plan); before, every newly loaded extension cancelled the whole search and started it again.
    val latestProviders = androidx.compose.runtime.rememberUpdatedState(providers)
    LaunchedEffect(submitted, attempt, providerNames.isEmpty(), nexusOn) {
        val isRetry = com.shintopc.cinova.online.nexus.NexusSearchEngine.shouldRetryQuery(retryQuery, submitted)
        retryQuery = null
        if (nexusOn) {
            if (submitted.isBlank()) {
                com.shintopc.cinova.online.nexus.NexusSearchEngine.search(
                    context = context, rawQuery = "", apis = emptyList(),
                    adultOn = adultOn, adultPrivate = adultPrivate, contentMode = contentMode,
                )
                return@LaunchedEffect
            }
            // Reuse existing NEXUS session when returning from Details for the same non-retry query.
            if (!isRetry && com.shintopc.cinova.online.nexus.NexusSearchEngine.hasSessionFor(submitted)) {
                return@LaunchedEffect
            }
            if (submitted.length >= 2) {
                val qSave = submitted
                launch(kotlinx.coroutines.Dispatchers.IO) {
                    SearchHistory.add(context, qSave)
                    val loaded = SearchHistory.load(context)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                        history.clear(); history.addAll(loaded)
                    }
                }
            }
            com.shintopc.cinova.online.nexus.NexusSearchEngine.search(
                context = context,
                rawQuery = submitted,
                apis = latestProviders.value,
                adultOn = adultOn,
                adultPrivate = adultPrivate,
                contentMode = contentMode,
                retry = isRetry,
            )
            return@LaunchedEffect
        }
        val key = "$submitted|" + providerNames.joinToString(",")
        // Retry always asks again; otherwise a finished search for the same words is reused.
        if (!isRetry && submitted.isNotBlank() && OnlineSearchMemory.key == key && OnlineSearchMemory.results.values.none { it is ProviderResult.Searching }) {
            if (results.isEmpty()) results.putAll(OnlineSearchMemory.results)
            return@LaunchedEffect
        }
        results.clear()
        if (submitted.isBlank() || providers.isEmpty()) return@LaunchedEffect
        SearchHistory.add(context, submitted); history.clear(); history.addAll(SearchHistory.load(context))
        val q = submitted
        val started = mutableSetOf<String>()
        val jobs = mutableMapOf<String, kotlinx.coroutines.Job>()
        kotlinx.coroutines.coroutineScope {
            androidx.compose.runtime.snapshotFlow { latestProviders.value }.collect { now ->
                val step = com.shintopc.cinova.online.SearchJoin.plan(started, now.map { it.name })
                step.drop.forEach { name ->
                    jobs.remove(name)?.cancel()
                    results.remove(name)
                    started.remove(name)
                }
                val batch = now.filter { it.name in step.start }
                if (batch.isEmpty()) return@collect
                started += step.start
                batch.forEach { api ->
                    results[api.name] = ProviderResult.Searching
                    jobs[api.name] = launch {
                        OnlineRepository.search(q, listOf(api), retry = isRetry).collect { u ->
                            if (u.api !in started) return@collect
                            results[u.api] = if (u.error != null) ProviderResult.Failed(u.error)
                                else ProviderResult.Done(u.items.filter {
                                    com.shintopc.cinova.online.AdultContent.allowItem(u.api, it.name, it.type, feed = false, adultOn = adultOn, adultPrivate = adultPrivate, mode = contentMode)
                                })
                            if (results.values.none { it is ProviderResult.Searching }) {
                                OnlineSearchMemory.key = "$q|" + results.keys.sorted().joinToString(",")
                                OnlineSearchMemory.results = results.toMap()
                            }
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding().testTag("online_search_screen")) {
        SubPageHeader(title = "Search online", onBack = onBack, subtitle = if (providers.isEmpty()) null else "${providers.size} source${if (providers.size == 1) "" else "s"}")
        OutlinedTextField(
            value = text, onValueChange = { text = it.take(120); typing = true },
            placeholder = { Text("Title, series or anime", color = TextTertiary, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp)) },
            trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = ""; submitted = "" }) { Icon(Icons.Default.Close, "Clear", tint = TextSecondary) } },
            singleLine = true, shape = RoundedCornerShape(24.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitted = text.trim(); typing = false; keyboard?.hide() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SpotifyGreen, unfocusedBorderColor = DarkOutline,
                focusedContainerColor = GlassFill, unfocusedContainerColor = GlassFill,
                focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus).testTag("online_search_input"),
        )
        val activeTorrentQuery = submitted.ifBlank { text }.trim()
        if (onSearchTorrents != null && activeTorrentQuery.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyGreen.copy(alpha = 0.14f))
                    .clickable {
                        keyboard?.hide()
                        onSearchTorrents(activeTorrentQuery)
                    }
                    .padding(horizontal = 14.dp, vertical = 9.dp)
                    .testTag("online_search_torrents_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                Text(
                    text = "Search \"$activeTorrentQuery\" in Torrents",
                    color = SpotifyGreen,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        val searching = if (nexusOn) nexusState.searchingCount else results.values.count { it is ProviderResult.Searching }
        val pinnedNames by com.shintopc.cinova.online.PinnedExtensions.pins.collectAsState()
        LaunchedEffect(unifiedOn) { if (unifiedOn) com.shintopc.cinova.online.PinnedExtensions.init(context) }
        var pickerGroup by remember { mutableStateOf<com.shintopc.cinova.online.UnifiedTitleGroup?>(null) }
        // Ranked by match quality across every Hue (stable while results stream in), unique keys.
        val order = remember(providers) { providers.map { it.name } }
        // FE-S2 (docs/FEED-ENGINE-2.1.md FE-6): skipped when NEXUS is on (NEXUS runs IncrementalSearchAggregator directly).
        val ranked by androidx.compose.runtime.produceState(Triple(0, emptyList<OnlineItem>(), emptyList<com.shintopc.cinova.online.UnifiedTitleGroup>()), submitted, order, unifiedOn, nexusOn, pinnedNames) {
            if (nexusOn) return@produceState
            androidx.compose.runtime.snapshotFlow {
                results.entries.mapNotNull { (n, r) -> (r as? ProviderResult.Done)?.let { n to it.items } }.toMap()
            }.collectLatest { done ->
                // Coalesce rapid bursts of incoming provider answers when Unified Search is ON
                // (first answer still appears immediately; original search path OFF is untouched).
                if (unifiedOn && done.size > 1) delay(120)
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val scored = com.shintopc.cinova.online.SearchRanker.rank(submitted, done, order)
                    val items = scored.map { it.item }
                    val groups = if (unifiedOn) {
                        com.shintopc.cinova.online.UnifiedSearchGrouper.group(
                            ranked = scored,
                            sourceOrder = order,
                            pinnedNames = pinnedNames,
                        ).also { com.shintopc.cinova.online.UnifiedSearchMemory.put(it) }
                    } else {
                        emptyList()
                    }
                    Triple(done.size, items, groups)
                }
            }
        }
        val all = if (nexusOn) remember(nexusState.groups) { nexusState.groups.flatMap { it.variants }.distinctBy { it.key } } else ranked.second
        val unifiedGroups = if (nexusOn) nexusState.groups else ranked.third
        // Answers that arrived but are not ranked yet: never say "No results" in that gap.
        val rankingBehind = if (nexusOn) false else ranked.first != results.values.count { it is ProviderResult.Done }
        // Typeahead: recent searches, My List, watched titles, titles seen while browsing and the live results.
        // FE-S2: the typeahead folds ~400 titles with regexes; it used to do that in composition on every keystroke.
        val historyNow = history.toList()
        val suggestions by androidx.compose.runtime.produceState(emptyList<com.shintopc.cinova.ui.components.Suggestion>(), text, historyNow, bookmarks, watched, all.size) {
            if (text.isBlank()) { value = emptyList(); return@produceState }
            val liveTitles = all.take(60)
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                fun S(t: String, k: SuggestionKind, d: String?) = com.shintopc.cinova.ui.components.Suggestion(t, k, d)
                val c = buildList {
                    historyNow.forEach { add(S(it, SuggestionKind.RECENT, null)) }
                    bookmarks.forEach { add(S(it.name, SuggestionKind.TITLE, (if (it.listed) "My List" else "Favorites") + " · ${it.api}")) }
                    watched.forEach { add(S(it.name, SuggestionKind.TITLE, "Watched · ${it.api}")) }
                    liveTitles.forEach { add(S(it.name, SuggestionKind.TITLE, it.api)) }
                    OnlineRepository.previews.values.take(300).forEach { add(S(it.name, SuggestionKind.TITLE, it.api)) }
                }
                com.shintopc.cinova.ui.components.SearchSuggest.rank(text, c, limit = 6)
            }
        }
        if (typing && text.isNotBlank()) {
            com.shintopc.cinova.ui.components.SuggestionList(
                query = text, suggestions = suggestions,
                onPick = { sg -> text = sg.text; submitted = sg.text; typing = false; keyboard?.hide() },
                onFill = { sg -> text = sg.text },
                tag = "online_search_suggestions",
            )
        }
        when {
            !engine.ready && providers.isEmpty() -> PosterGridSkeleton(rows = 3)
            providers.isEmpty() -> StateMessage(
                Icons.Default.Extension, "No sources to search", "Install or turn on an extension first.",
                primary = "Extensions" to onOpenExtensions, testTag = "online_search_no_sources",
            )
            submitted.isBlank() -> LazyColumn(contentPadding = PaddingValues(horizontal = 8.dp)) {
                if (history.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recent searches", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { SearchHistory.clear(context); history.clear() }) { Text("Clear", color = TextTertiary) }
                    }
                }
                items(history, key = { it }) { h -> SearchHistoryRow(h) { text = h; submitted = h } }
            }
            else -> {
                val names = if (nexusOn) nexusState.providers.keys.sorted() else results.keys.sorted()
                val totalCount = if (unifiedOn && filter == null) unifiedGroups.size else all.size
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { OnlineChip("All ($totalCount)", filter == null, { filter = null }) }
                    items(names, key = { it }) { n ->
                        val label = if (nexusOn) {
                            when (val r = nexusState.providers[n]) {
                                null -> n
                                else -> when (r.status) {
                                    com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.QUEUED,
                                    com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.SEARCHING -> "$n …"
                                    com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.DONE -> "$n (${r.count})"
                                    com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.STALE -> "$n (${r.count}·cached)"
                                    com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.FAILED -> "$n (!)"
                                }
                            }
                        } else {
                            when (val r = results[n]) {
                                ProviderResult.Searching -> "$n …"
                                is ProviderResult.Done -> "$n (${r.items.size})"
                                is ProviderResult.Failed -> "$n (!)"
                                null -> n
                            }
                        }
                        OnlineChip(label, filter == n, { filter = if (filter == n) null else n }, Modifier.testTag("online_search_source_$n"))
                    }
                }
                val shown = if (filter == null) all else all.filter { it.api == filter }
                val failed = if (nexusOn) {
                    nexusState.providers[filter]?.takeIf { it.status == com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.FAILED }?.error
                } else {
                    (results[filter] as? ProviderResult.Failed)?.message
                }
                val filterSearching = if (nexusOn) {
                    val st = nexusState.providers[filter]?.status
                    st == com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.QUEUED ||
                        st == com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.SEARCHING
                } else {
                    results[filter] is ProviderResult.Searching
                }
                val anyFailed = if (nexusOn) {
                    nexusState.providers.values.any { it.status == com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.FAILED }
                } else {
                    results.values.any { it is ProviderResult.Failed }
                }
                val failCount = if (nexusOn) {
                    nexusState.providers.values.count { it.status == com.shintopc.cinova.online.nexus.NexusSearchEngine.ProviderStatus.FAILED }
                } else {
                    results.values.count { it is ProviderResult.Failed }
                }
                when {
                    shown.isEmpty() && (rankingBehind || searching > 0 && (filter == null || filterSearching)) ->
                        Column(Modifier.fillMaxWidth()) {
                            if (searching > 0) Text("Searching $searching extension${if (searching == 1) "" else "s"}…", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                            PosterGridSkeleton(rows = 3)
                        }
                    failed != null -> StateMessage(Icons.Default.SearchOff, "$filter couldn't search", failed, tint = WarnColor,
                        primary = "Retry" to { retryQuery = submitted; attempt++ }, testTag = "online_search_failed")
                    shown.isEmpty() && anyFailed -> {
                        val canLoadMore = nexusOn && nexusState.canLoadMore && nexusState.remainingProviders > 0 && searching == 0
                        val nextWave = minOf(com.shintopc.cinova.online.nexus.NexusSearchEngine.DEFAULT_WAVE_LIMIT, nexusState.remainingProviders)
                        StateMessage(
                            Icons.Default.SearchOff,
                            "No results for “$submitted”",
                            if (canLoadMore) {
                                "$failCount source${if (failCount == 1) "" else "s"} failed or timed out · ${nexusState.remainingProviders} more available."
                            } else {
                                "$failCount source${if (failCount == 1) "" else "s"} failed or timed out."
                            },
                            tint = WarnColor,
                            primary = "Retry" to { retryQuery = submitted; attempt++ },
                            secondary = if (canLoadMore) {
                                "Search next $nextWave" to { com.shintopc.cinova.online.nexus.NexusSearchEngine.searchMoreProviders() }
                            } else {
                                null
                            },
                            testTag = "online_search_failed_all",
                        )
                    }
                    shown.isEmpty() -> {
                        val canLoadMore = nexusOn && nexusState.canLoadMore && nexusState.remainingProviders > 0
                        StateMessage(
                            Icons.Default.SearchOff,
                            "No results for “$submitted”",
                            if (canLoadMore) "Searched top ${nexusState.totalProviders} sources · ${nexusState.remainingProviders} more available." else "Try another spelling or a shorter title.",
                            primary = if (canLoadMore) ("Search next ${minOf(com.shintopc.cinova.online.nexus.NexusSearchEngine.DEFAULT_WAVE_LIMIT, nexusState.remainingProviders)}" to { com.shintopc.cinova.online.nexus.NexusSearchEngine.searchMoreProviders() }) else null,
                            testTag = "online_search_empty",
                        )
                    }
                    else -> {
                        if (searching > 0) {
                            Text("Still searching $searching source${if (searching == 1) "" else "s"}…", color = TextTertiary, fontSize = 11.sp, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
                        } else if (nexusOn && nexusState.canLoadMore && nexusState.remainingProviders > 0) {
                            val nextWave = minOf(com.shintopc.cinova.online.nexus.NexusSearchEngine.DEFAULT_WAVE_LIMIT, nexusState.remainingProviders)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "Top ${nexusState.totalProviders} searched · ${nexusState.remainingProviders} more",
                                    color = TextTertiary,
                                    fontSize = 11.sp,
                                )
                                Text(
                                    "Search next $nextWave",
                                    color = SpotifyGreen,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { com.shintopc.cinova.online.nexus.NexusSearchEngine.searchMoreProviders() }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("nexus_search_more_btn"),
                                )
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(gridColumns()),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize().testTag("online_search_results"),
                        ) {
                            if (unifiedOn && filter == null) {
                                items(unifiedGroups, key = { it.groupId }) { group ->
                                    val item = group.primary
                                    PosterCard(
                                        item = item,
                                        onClick = {
                                            OnlineRepository.previews[item.key] = item
                                            onOpenTitle(item)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        showSource = names.size > 1,
                                        sourceCount = group.sourceCount,
                                        onSourceCountClick = if (group.variants.size > 1) ({ pickerGroup = group }) else null,
                                    )
                                }
                            } else {
                                items(shown, key = { it.key }) { item ->
                                    PosterCard(item, onClick = { OnlineRepository.previews[item.key] = item; onOpenTitle(item) }, modifier = Modifier.fillMaxWidth(), showSource = filter == null && names.size > 1)
                                }
                            }
                        }
                    }
                }
            }
        }
        pickerGroup?.let { group ->
            QuickSourcePickerSheet(
                group = group,
                onDismiss = { pickerGroup = null },
                onPick = { picked ->
                    pickerGroup = null
                    com.shintopc.cinova.online.UnifiedSearchMemory.markManualPick(picked.api, picked.url)
                    OnlineRepository.previews[picked.key] = picked
                    onOpenTitle(picked)
                },
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun QuickSourcePickerSheet(
    group: com.shintopc.cinova.online.UnifiedTitleGroup,
    onDismiss: () -> Unit,
    onPick: (OnlineItem) -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("unified_source_picker")) {
            Text(
                text = group.primary.name,
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
            )
            Text(
                text = "${group.sourceCount} source${if (group.sourceCount == 1) "" else "s"} available",
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
            )
            group.variants.forEachIndexed { idx, variant ->
                val isPreferred = idx == 0
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isPreferred) SpotifyGreen.copy(alpha = 0.14f) else GlassFill)
                        .clickable { onPick(variant) }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("unified_source_picker_item"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (isPreferred) "${variant.api} · Preferred" else variant.api,
                            color = if (isPreferred) SpotifyGreen else TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = listOfNotNull(variant.type, variant.year?.toString(), variant.quality).joinToString(" · ").ifBlank { variant.name },
                            color = TextTertiary,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** One recent search. SEARCH-ML-1: shown whole (every line), at least one row high. */
@Composable
internal fun SearchHistoryRow(h: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 44.dp)
            .then(Modifier.testTag("online_search_history")),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.History, null, tint = TextTertiary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        TextButton(onClick = onClick, modifier = Modifier.weight(1f)) {
            Text(h, color = TextPrimary, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().testTag("online_search_history_text"))
        }
    }
}

/** Last searches, kept on the device. */
internal object SearchHistory {
    private const val KEY = "online_search_history"
    private fun prefs(c: Context) = c.getSharedPreferences("online", Context.MODE_PRIVATE)
    // SEARCH-ML-1: kept as a JSON array, so a search with line breaks stays one search (see SearchHistoryCodec).
    fun load(c: Context): List<String> = com.shintopc.cinova.ui.components.SearchHistoryCodec.decode(prefs(c).getString(KEY, ""))
    fun add(c: Context, q: String) {
        val t = com.shintopc.cinova.ui.components.SearchHistoryCodec.clean(q).ifEmpty { return }
        val list = com.shintopc.cinova.ui.components.SearchHistoryCodec.push(load(c), t, 12)
        prefs(c).edit().putString(KEY, com.shintopc.cinova.ui.components.SearchHistoryCodec.encode(list)).apply()
    }
    fun clear(c: Context) = prefs(c).edit().remove(KEY).apply()
}
