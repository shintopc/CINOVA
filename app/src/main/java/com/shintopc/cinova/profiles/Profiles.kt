package com.shintopc.cinova.profiles

import android.content.Context
import com.shintopc.cinova.storage.AndroidAppPaths
import com.shintopc.cinova.storage.AndroidKeyValueStoreProvider
import com.shintopc.cinova.ui.theme.AccentTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * PR-1 (ADR-041): local profiles, each with its own watch history and progress, My List and Favorites,
 * YouTube history, adult-content switch and private downloads. Settings, extensions and the local library
 * are shared. The default profile ("0") reads the files from before profiles, so nothing moves on update;
 * every other profile keeps its files in `filesDir/profiles/<id>/` and its preferences in `<name>@p<id>`.
 *
 * Delegates core registry, cryptography, lockout, and JSON serialization to [ProfilesStore] in `:shared-core`.
 */
object Profiles {
    const val DEFAULT = ProfilesStore.DEFAULT
    const val PREFS = ProfilesStore.PREFS
    const val LOCKOUT_MS = ProfilesStore.LOCKOUT_MS
    const val MAX_PROFILES = ProfilesStore.MAX_PROFILES
    const val PASS_PREFS = ProfilesStore.PASS_PREFS
    const val GUARD_PREFS = ProfilesStore.GUARD_PREFS
    const val RECOVERY_QUESTIONS = ProfilesStore.RECOVERY_QUESTIONS
    val PROFILE_FILES = ProfilesStore.PROFILE_FILES
    val SCOPED_PREFS = ProfilesStore.SCOPED_PREFS

    typealias ContentMode = ProfilesStore.ContentMode
    typealias PinCheck = ProfilesStore.PinCheck

    /** Supported desired languages in Profile settings (ISO 639-1 code to display label). */
    val DESIRED_LANGUAGES = listOf(
        "ml" to "Malayalam",
        "ta" to "Tamil",
        "en" to "English",
        "hi" to "Hindi",
        "te" to "Telugu",
        "kn" to "Kannada",
        "ja" to "Japanese",
        "ko" to "Korean",
    )

    data class Profile(
        val id: String,
        val name: String,
        val tone: AccentTone,
        internal val pinHash: String? = null,
        internal val salt: String? = null,
        val biometric: Boolean = false,
        val recoveryQuestions: List<String> = emptyList(),
        internal val recoveryHash: String? = null,
        internal val recoverySalt: String? = null,
        val photo: Long = 0L,
        val contentMode: ContentMode = ContentMode.STANDARD,
        val allowAnime: Boolean = true,
        val allowMovies: Boolean = true,
        val allowSeries: Boolean = true,
        val preferredLanguages: List<String> = emptyList(),
    ) {
        val hasPin: Boolean get() = pinHash != null
        val hasRecovery: Boolean get() = recoveryHash != null && recoveryQuestions.size == RECOVERY_QUESTIONS
        val locked: Boolean get() = pinHash != null || biometric
        val initial: String get() = name.trim().firstOrNull()?.uppercase() ?: "?"

        /** Returns true if an item with [type] is enabled for this profile. */
        fun allowsType(type: String?): Boolean {
            if (allowAnime && allowMovies && allowSeries) return true
            val t = type?.trim()?.lowercase().orEmpty()
            return when {
                t.contains("anime") || t == "ova" -> allowAnime
                t.contains("movie") -> allowMovies
                t.contains("series") || t.contains("drama") || t == "cartoon" || t == "tv" -> allowSeries
                else -> true
            }
        }
    }

    private val core = ProfilesStore()
    private val _all = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _all.asStateFlow()
    val currentFlow: StateFlow<String> get() = core.currentFlow

    private fun provider(context: Context) = AndroidKeyValueStoreProvider(context, syncCommit = true)

    private fun ProfilesStore.ProfileRecord.toUi() = Profile(
        id = id,
        name = name,
        tone = AccentTone.from(toneName),
        pinHash = pinHash,
        salt = salt,
        biometric = biometric,
        recoveryQuestions = recoveryQuestions,
        recoveryHash = recoveryHash,
        recoverySalt = recoverySalt,
        photo = photo,
        contentMode = contentMode,
        allowAnime = allowAnime,
        allowMovies = allowMovies,
        allowSeries = allowSeries,
        preferredLanguages = preferredLanguages,
    )

    private fun sync() {
        _all.value = core.profiles.value.map { it.toUi() }
    }

    @Synchronized
    fun init(context: Context) {
        core.init(provider(context))
        sync()
    }

    fun all(context: Context): List<Profile> {
        init(context)
        return _all.value
    }

    fun find(context: Context, id: String): Profile? = all(context).firstOrNull { it.id == id }
    fun currentId(context: Context): String = core.currentId(provider(context)).also { sync() }
    fun current(context: Context): Profile = find(context, currentId(context)) ?: all(context).first()
    fun askAtStart(context: Context): Boolean = core.askAtStart(provider(context)).also { sync() }

    @Synchronized
    fun add(context: Context, name: String, tone: AccentTone): Profile {
        val added = core.add(provider(context), name, tone.name).toUi()
        sync()
        return added
    }

    @Synchronized
    fun rename(context: Context, id: String, name: String): Boolean =
        core.rename(provider(context), id, name).also { if (it) sync() }

    @Synchronized
    fun setTone(context: Context, id: String, tone: AccentTone): Boolean =
        core.setTone(provider(context), id, tone.name).also { if (it) sync() }

    @Synchronized
    fun setContentMode(context: Context, id: String, mode: ContentMode): Boolean =
        core.setContentMode(provider(context), id, mode).also { if (it) sync() }

    fun currentContentMode(): ContentMode = core.currentContentMode()

    @Synchronized
    fun setPhoto(context: Context, id: String, version: Long): Boolean =
        core.setPhoto(provider(context), id, version).also { if (it) sync() }

    @Synchronized
    fun setBiometric(context: Context, id: String, on: Boolean): Boolean =
        core.setBiometric(provider(context), id, on).also { if (it) sync() }

    fun normalizeAnswer(a: String): String = core.normalizeAnswer(a)
    fun validRecovery(questions: List<String>, answers: List<String>): Boolean = core.validRecovery(questions, answers)

    @Synchronized
    fun setRecovery(context: Context, id: String, questions: List<String>, answers: List<String>): Boolean =
        core.setRecovery(provider(context), id, questions, answers).also { if (it) sync() }

    @Synchronized
    fun recoverWithAnswers(context: Context, id: String, answers: List<String>, now: Long = System.currentTimeMillis()): PinCheck =
        core.recoverWithAnswers(provider(context), id, answers, now).also { sync() }

    fun validPin(pin: String): Boolean = core.validPin(pin)

    @Synchronized
    fun setPin(context: Context, id: String, pin: String?): Boolean =
        core.setPin(provider(context), id, pin).also { if (it) sync() }

    @Synchronized
    fun checkPin(context: Context, id: String, pin: String, now: Long = System.currentTimeMillis()): PinCheck =
        core.checkPin(provider(context), id, pin, now)

    fun lockoutLeft(context: Context, id: String, now: Long = System.currentTimeMillis()): Long =
        core.lockoutLeft(provider(context), id, now)

    @Synchronized
    fun setMediaTypes(context: Context, id: String, anime: Boolean, movies: Boolean, series: Boolean) {
        if (core.setMediaTypes(provider(context), id, anime, movies, series)) sync()
    }

    @Synchronized
    fun setPreferredLanguages(context: Context, id: String, languages: List<String>) {
        if (core.setPreferredLanguages(provider(context), id, languages)) sync()
    }

    /** Makes [id] current. Saved with commit(): the caller restarts the app right after. */
    @Synchronized
    fun select(context: Context, id: String): Boolean =
        core.select(provider(context), id).also { switched ->
            if (switched) {
                runCatching { com.shintopc.cinova.online.nexus.SmartSearchCache.clear() }
                runCatching { com.shintopc.cinova.online.UnifiedSearchMemory.clear() }
                runCatching { com.shintopc.cinova.online.nexus.NexusSearchEngine.cancel() }
            }
        }

    @Synchronized
    fun remove(context: Context, id: String): Boolean {
        val removed = core.remove(provider(context), id) { profileId ->
            runCatching { com.shintopc.cinova.online.download.PrivateDownloads.removeProfile(context, profileId) }
            File(root(context), profileId).deleteRecursively()
            SCOPED_PREFS.forEach { name -> runCatching { context.applicationContext.deleteSharedPreferences("$name@p$profileId") } }
            runCatching { ProfileScope.dropProfile(context, profileId) }
        }
        if (removed) sync()
        return removed
    }

    fun needsMainUnlock(context: Context): Boolean = core.needsMainUnlock(provider(context))
    fun hideFromWidget(context: Context): Boolean = core.hideFromWidget(provider(context))
    fun passRestart(context: Context, id: String) = core.passRestart(provider(context), id)
    fun consumePass(context: Context): Boolean = core.consumePass(provider(context))
    fun lockSnapshot(context: Context): String = core.lockSnapshot(provider(context))

    @Synchronized
    fun keepLocksAfterRestore(context: Context, before: String) {
        core.keepLocksAfterRestore(provider(context), before)
        sync()
    }

    @Synchronized
    fun clearDefaultLock(context: Context): Boolean {
        runCatching { ProfilePhotos.file(context, DEFAULT).delete() }
        return core.clearDefaultLock(provider(context)).also { sync() }
    }

    @Synchronized
    fun resetForgotten(context: Context, id: String): Boolean {
        if (id != DEFAULT) return remove(context, id)
        runCatching { com.shintopc.cinova.online.download.PrivateDownloads.removeProfile(context, DEFAULT) }
        PROFILE_FILES.forEach { name -> runCatching { File(context.applicationContext.filesDir, name).delete() } }
        SCOPED_PREFS.forEach { name -> runCatching { context.applicationContext.deleteSharedPreferences(name) } }
        runCatching { ProfileScope.dropProfile(context, DEFAULT) }
        return clearDefaultLock(context)
    }

    fun lockedOthers(context: Context): Set<String> = core.lockedOthers(provider(context))

    fun hiddenFromBackup(context: Context, zipName: String, others: Set<String> = lockedOthers(context)): Boolean =
        core.hiddenFromBackup(provider(context), zipName, others)

    fun prefsHiddenFromBackup(context: Context, name: String, others: Set<String> = lockedOthers(context)): Boolean =
        core.prefsHiddenFromBackup(provider(context), name, others)

    fun file(context: Context, name: String): File = core.file(AndroidAppPaths.from(context), name)
    fun prefsName(context: Context, name: String): String = core.prefsName(name)
    fun prefsNameForProfile(profileId: String, name: String): String = core.prefsNameForProfile(profileId, name)
    internal fun root(context: Context) = File(context.applicationContext.filesDir, "profiles")

    @androidx.annotation.VisibleForTesting
    internal fun resetForTests(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        context.applicationContext.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        context.applicationContext.getSharedPreferences(PASS_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        root(context).deleteRecursively()
        unloadForTests()
    }

    @androidx.annotation.VisibleForTesting
    internal fun unloadForTests() {
        core.unload()
        _all.value = emptyList()
    }

    fun waitText(ms: Long): String = core.waitText(ms)
}
