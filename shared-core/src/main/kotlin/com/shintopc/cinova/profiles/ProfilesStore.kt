package com.shintopc.cinova.profiles

import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Platform-independent profile registry, PIN/recovery cryptography, lockout tracking, and
 * profile-scoped path/preference helpers preserving CINOVA's exact JSON and prefs schemas.
 */
class ProfilesStore {
    enum class ContentMode(val label: String, val detail: String) {
        STANDARD("Standard", "Normal movies, shows & anime"),
        STRICT_BLOCK("Strict block", "Block all 18+ & adult content everywhere"),
        NSFW_ONLY("NSFW only", "Show only 18+ / NSFW extensions"),
    }

    data class ProfileRecord(
        val id: String,
        val name: String,
        val toneName: String = DEFAULT_TONE,
        val pinHash: String? = null,
        val salt: String? = null,
        val biometric: Boolean = false,
        val recoveryQuestions: List<String> = emptyList(),
        val recoveryHash: String? = null,
        val recoverySalt: String? = null,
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
    }

    enum class PinCheck { OK, WRONG, LOCKED_OUT, NO_PIN }

    private val _all = MutableStateFlow<List<ProfileRecord>>(emptyList())
    val profiles: StateFlow<List<ProfileRecord>> = _all.asStateFlow()

    private val _current = MutableStateFlow(DEFAULT)
    val currentFlow: StateFlow<String> = _current.asStateFlow()

    @Volatile
    private var loaded = false

    private fun prefs(provider: KeyValueStoreProvider) = provider.store(PREFS)
    private fun guard(provider: KeyValueStoreProvider) = provider.store(GUARD_PREFS)
    private fun pass(provider: KeyValueStoreProvider) = provider.store(PASS_PREFS)

    @Synchronized
    fun init(provider: KeyValueStoreProvider) {
        if (loaded) return
        val p = prefs(provider)
        val list = runCatching { JSONArray(p.getString("list") ?: "[]") }.getOrDefault(JSONArray()).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::from) }
        }.distinctBy { it.id }
        val withDefault = if (list.none { it.id == DEFAULT }) {
            listOf(ProfileRecord(DEFAULT, "Me", DEFAULT_TONE)) + list
        } else {
            list.sortedBy { it.id != DEFAULT }
        }
        _all.value = withDefault
        _current.value = p.getString("current")?.takeIf { id -> withDefault.any { it.id == id } } ?: DEFAULT
        loaded = true
    }

    fun all(provider: KeyValueStoreProvider): List<ProfileRecord> {
        init(provider)
        return _all.value
    }

    fun find(provider: KeyValueStoreProvider, id: String): ProfileRecord? =
        all(provider).firstOrNull { it.id == id }

    fun currentId(provider: KeyValueStoreProvider): String {
        init(provider)
        return _current.value
    }

    fun current(provider: KeyValueStoreProvider): ProfileRecord =
        find(provider, currentId(provider)) ?: all(provider).first()

    fun askAtStart(provider: KeyValueStoreProvider): Boolean =
        all(provider).size > 1 || current(provider).locked

    @Synchronized
    fun add(provider: KeyValueStoreProvider, name: String, toneName: String): ProfileRecord {
        init(provider)
        val p = prefs(provider)
        val next = maxOf(p.getInt("next", 1), (_all.value.mapNotNull { it.id.toIntOrNull() }.maxOrNull() ?: 0) + 1)
        val clean = name.trim().take(24).ifBlank { "Profile $next" }
        val profile = ProfileRecord(next.toString(), clean, toneName)
        _all.value = _all.value + profile
        save(p)
        p.putInt("next", next + 1)
        return profile
    }

    @Synchronized
    fun rename(provider: KeyValueStoreProvider, id: String, name: String): Boolean {
        val clean = name.trim().take(24)
        if (clean.isEmpty() || find(provider, id) == null) return false
        replace(provider, id) { it.copy(name = clean) }
        return true
    }

    @Synchronized
    fun setTone(provider: KeyValueStoreProvider, id: String, toneName: String): Boolean {
        if (find(provider, id) == null) return false
        replace(provider, id) { it.copy(toneName = toneName) }
        return true
    }

    @Synchronized
    fun setContentMode(provider: KeyValueStoreProvider, id: String, mode: ContentMode): Boolean {
        if (find(provider, id) == null) return false
        replace(provider, id) { it.copy(contentMode = mode) }
        return true
    }

    @Synchronized
    fun setMediaTypes(
        provider: KeyValueStoreProvider,
        id: String,
        anime: Boolean,
        movies: Boolean,
        series: Boolean,
    ): Boolean {
        if (find(provider, id) == null) return false
        replace(provider, id) { it.copy(allowAnime = anime, allowMovies = movies, allowSeries = series) }
        return true
    }

    @Synchronized
    fun setPreferredLanguages(
        provider: KeyValueStoreProvider,
        id: String,
        languages: List<String>,
    ): Boolean {
        if (find(provider, id) == null) return false
        val clean = languages.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct()
        replace(provider, id) { it.copy(preferredLanguages = clean) }
        return true
    }

    fun currentContentMode(): ContentMode {
        val id = _current.value
        return _all.value.firstOrNull { it.id == id }?.contentMode ?: ContentMode.STANDARD
    }

    @Synchronized
    fun setPhoto(provider: KeyValueStoreProvider, id: String, version: Long): Boolean {
        if (find(provider, id) == null) return false
        replace(provider, id) { it.copy(photo = version.coerceAtLeast(0L)) }
        return true
    }

    @Synchronized
    fun setBiometric(provider: KeyValueStoreProvider, id: String, on: Boolean): Boolean {
        if (find(provider, id) == null) return false
        replace(provider, id) { it.copy(biometric = on) }
        return true
    }

    fun normalizeAnswer(a: String): String =
        a.trim().lowercase(Locale.ROOT).replace(SPACES, " ")

    fun validRecovery(questions: List<String>, answers: List<String>): Boolean =
        questions.size == RECOVERY_QUESTIONS && answers.size == RECOVERY_QUESTIONS &&
            questions.all { it.isNotBlank() } &&
            questions.map { it.trim().lowercase(Locale.ROOT) }.toSet().size == RECOVERY_QUESTIONS &&
            answers.all { normalizeAnswer(it).length >= 2 }

    private fun answersKey(answers: List<String>) = answers.joinToString("\u0000") { normalizeAnswer(it) }

    @Synchronized
    fun setRecovery(provider: KeyValueStoreProvider, id: String, questions: List<String>, answers: List<String>): Boolean {
        if (find(provider, id) == null) return false
        if (questions.isEmpty() && answers.isEmpty()) {
            replace(provider, id) { it.copy(recoveryQuestions = emptyList(), recoveryHash = null, recoverySalt = null) }
            return true
        }
        if (!validRecovery(questions, answers)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val h = hash(answersKey(answers), salt)
        replace(provider, id) {
            it.copy(
                recoveryQuestions = questions.map { q -> q.trim() },
                recoveryHash = h,
                recoverySalt = Base64.getEncoder().encodeToString(salt),
            )
        }
        return true
    }

    @Synchronized
    fun recoverWithAnswers(
        provider: KeyValueStoreProvider,
        id: String,
        answers: List<String>,
        now: Long = System.currentTimeMillis(),
    ): PinCheck {
        val p = find(provider, id) ?: return PinCheck.WRONG
        if (!p.hasRecovery) return PinCheck.NO_PIN
        val g = guard(provider)
        if (g.getLong("u_$id", 0L) > now) return PinCheck.LOCKED_OUT
        val salt = runCatching { Base64.getDecoder().decode(p.recoverySalt) }.getOrNull() ?: return PinCheck.WRONG
        if (answers.size == RECOVERY_QUESTIONS &&
            MessageDigest.isEqual(hash(answersKey(answers), salt).toByteArray(), p.recoveryHash!!.toByteArray())
        ) {
            replace(provider, id) { it.copy(pinHash = null, salt = null) }
            clearGuard(g, id)
            return PinCheck.OK
        }
        failed(g, id, now)
        return PinCheck.WRONG
    }

    fun validPin(pin: String): Boolean = pin.length in 4..8 && pin.all { it in '0'..'9' }

    @Synchronized
    fun setPin(provider: KeyValueStoreProvider, id: String, pin: String?): Boolean {
        if (find(provider, id) == null) return false
        if (pin.isNullOrEmpty()) {
            replace(provider, id) { it.copy(pinHash = null, salt = null) }
            return true
        }
        if (!validPin(pin)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val h = hash(pin, salt)
        replace(provider, id) {
            it.copy(pinHash = h, salt = Base64.getEncoder().encodeToString(salt))
        }
        clearGuard(guard(provider), id)
        return true
    }

    private fun clearGuard(g: KeyValueStore, id: String) {
        g.remove("n_$id")
        g.remove("u_$id")
        g.remove("k_$id")
    }

    @Synchronized
    fun checkPin(
        provider: KeyValueStoreProvider,
        id: String,
        pin: String,
        now: Long = System.currentTimeMillis(),
    ): PinCheck {
        val p = find(provider, id) ?: return PinCheck.WRONG
        val stored = p.pinHash ?: return PinCheck.NO_PIN
        val g = guard(provider)
        if (g.getLong("u_$id", 0L) > now) return PinCheck.LOCKED_OUT
        val salt = runCatching { Base64.getDecoder().decode(p.salt) }.getOrNull() ?: return PinCheck.WRONG
        if (MessageDigest.isEqual(hash(pin, salt).toByteArray(), stored.toByteArray())) {
            clearGuard(g, id)
            return PinCheck.OK
        }
        failed(g, id, now)
        return PinCheck.WRONG
    }

    private fun failed(g: KeyValueStore, id: String, now: Long) {
        val n = g.getInt("n_$id", 0) + 1
        if (n >= MAX_FAILS) {
            val k = g.getInt("k_$id", 0)
            val ms = (LOCKOUT_MS shl k.coerceAtMost(7)).coerceAtMost(MAX_LOCKOUT_MS)
            g.putInt("n_$id", 0)
            g.putLong("u_$id", now + ms)
            g.putInt("k_$id", k + 1)
        } else {
            g.putInt("n_$id", n)
        }
    }

    fun lockoutLeft(provider: KeyValueStoreProvider, id: String, now: Long = System.currentTimeMillis()): Long =
        (guard(provider).getLong("u_$id", 0L) - now).coerceAtLeast(0L)

    @Synchronized
    fun select(provider: KeyValueStoreProvider, id: String): Boolean {
        if (find(provider, id) == null) return false
        _current.value = id
        prefs(provider).putString("current", id)
        return true
    }

    @Synchronized
    fun remove(
        provider: KeyValueStoreProvider,
        id: String,
        onCleanupProfile: (String) -> Unit = {},
    ): Boolean {
        if (id == DEFAULT || find(provider, id) == null) return false
        runCatching { onCleanupProfile(id) }
        _all.value = _all.value.filterNot { it.id == id }
        if (_current.value == id) _current.value = DEFAULT
        val p = prefs(provider)
        save(p)
        p.putString("current", _current.value)
        clearGuard(guard(provider), id)
        return true
    }

    fun needsMainUnlock(provider: KeyValueStoreProvider): Boolean =
        currentId(provider) != DEFAULT && find(provider, DEFAULT)?.locked == true

    fun hideFromWidget(provider: KeyValueStoreProvider): Boolean =
        current(provider).locked

    fun passRestart(provider: KeyValueStoreProvider, id: String, now: Long = System.currentTimeMillis()) {
        val p = pass(provider)
        p.putString("id", id)
        p.putLong("at", now)
    }

    fun consumePass(provider: KeyValueStoreProvider, now: Long = System.currentTimeMillis()): Boolean {
        val p = pass(provider)
        val id = p.getString("id") ?: return false
        val at = p.getLong("at", 0L)
        p.clear()
        return id == currentId(provider) && (now - at) in 0..60_000L
    }

    fun lockSnapshot(provider: KeyValueStoreProvider): String =
        JSONArray().apply { all(provider).forEach { put(json(it)) } }.toString()

    @Synchronized
    fun keepLocksAfterRestore(provider: KeyValueStoreProvider, before: String) {
        val local = runCatching { JSONArray(before) }.getOrNull()?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::from) }
        }.orEmpty()
        unload()
        init(provider)
        val restored = _all.value
        val merged = restored.map { r ->
            val l = local.firstOrNull { it.id == r.id } ?: return@map r
            if (l.locked) {
                r.copy(
                    pinHash = l.pinHash,
                    salt = l.salt,
                    biometric = l.biometric,
                    recoveryQuestions = l.recoveryQuestions,
                    recoveryHash = l.recoveryHash,
                    recoverySalt = l.recoverySalt,
                )
            } else {
                r
            }
        } + local.filter { l -> restored.none { it.id == l.id } }
        if (merged == restored) return
        _all.value = merged
        save(prefs(provider))
    }

    @Synchronized
    fun clearDefaultLock(provider: KeyValueStoreProvider): Boolean {
        init(provider)
        replace(provider, DEFAULT) { it.copy(pinHash = null, salt = null, biometric = false, photo = 0L) }
        clearGuard(guard(provider), DEFAULT)
        return true
    }

    fun lockedOthers(provider: KeyValueStoreProvider): Set<String> =
        all(provider).filter { it.locked && it.id != currentId(provider) }.map { it.id }.toSet()

    fun hiddenFromBackup(provider: KeyValueStoreProvider, zipName: String, others: Set<String> = lockedOthers(provider)): Boolean {
        if (others.isEmpty()) return false
        val rel = zipName.removePrefix("files/")
        if (rel.startsWith("profiles/")) return rel.removePrefix("profiles/").substringBefore('/') in others
        return DEFAULT in others && rel in PROFILE_FILES
    }

    fun prefsHiddenFromBackup(provider: KeyValueStoreProvider, name: String, others: Set<String> = lockedOthers(provider)): Boolean {
        if (others.isEmpty()) return false
        val at = name.lastIndexOf("@p")
        if (at > 0) return name.substring(at + 2) in others
        return DEFAULT in others && (name == "yt_history" || name == "private_vault")
    }

    fun file(paths: AppPaths, name: String): File {
        val id = _current.value
        if (id == DEFAULT) return paths.dataFile(name)
        val dir = paths.dataFile("profiles/$id").apply { mkdirs() }
        return File(dir, name)
    }

    fun prefsName(name: String): String = prefsNameForProfile(_current.value, name)

    fun prefsNameForProfile(profileId: String, name: String): String =
        if (profileId == DEFAULT) name else "$name@p$profileId"

    private fun replace(provider: KeyValueStoreProvider, id: String, change: (ProfileRecord) -> ProfileRecord) {
        _all.value = _all.value.map { if (it.id == id) change(it) else it }
        save(prefs(provider))
    }

    private fun save(p: KeyValueStore) {
        val a = JSONArray().apply { _all.value.forEach { put(json(it)) } }
        p.putString("list", a.toString())
    }

    fun json(p: ProfileRecord): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("tone", p.toneName)
        .put("bio", p.biometric)
        .apply { if (p.photo > 0L) put("ph", p.photo) }
        .apply { if (p.pinHash != null) { put("hash", p.pinHash); put("salt", p.salt) } }
        .apply { if (p.recoveryHash != null) { put("rq", JSONArray(p.recoveryQuestions)); put("rh", p.recoveryHash); put("rs", p.recoverySalt) } }
        .apply { if (p.contentMode != ContentMode.STANDARD) put("cm", p.contentMode.name) }
        .apply { if (!p.allowAnime) put("aa", false); if (!p.allowMovies) put("am", false); if (!p.allowSeries) put("as", false) }
        .apply { if (p.preferredLanguages.isNotEmpty()) put("langs", JSONArray(p.preferredLanguages)) }

    fun from(o: JSONObject): ProfileRecord? {
        val id = o.optString("id").ifBlank { return null }
        val cm = o.optString("cm").let { s -> ContentMode.entries.firstOrNull { it.name == s } } ?: ContentMode.STANDARD
        return ProfileRecord(
            id = id,
            name = o.optString("name").ifBlank { "Profile $id" },
            toneName = o.optString("tone").ifBlank { DEFAULT_TONE },
            pinHash = o.optString("hash").ifBlank { null },
            salt = o.optString("salt").ifBlank { null },
            biometric = o.optBoolean("bio"),
            recoveryQuestions = o.optJSONArray("rq")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(),
            recoveryHash = o.optString("rh").ifBlank { null },
            recoverySalt = o.optString("rs").ifBlank { null },
            photo = o.optLong("ph", 0L).coerceAtLeast(0L),
            contentMode = cm,
            allowAnime = o.optBoolean("aa", true),
            allowMovies = o.optBoolean("am", true),
            allowSeries = o.optBoolean("as", true),
            preferredLanguages = o.optJSONArray("langs")?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
            }.orEmpty(),
        )
    }

    private fun hash(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.getEncoder().encodeToString(bytes)
    }

    @Synchronized
    fun unload() {
        loaded = false
        _all.value = emptyList()
        _current.value = DEFAULT
    }

    fun waitText(ms: Long): String =
        if (ms < 60_000L) "${ms / 1000 + 1} s" else "${(ms + 59_999L) / 60_000L} min"

    companion object {
        const val DEFAULT = "0"
        const val DEFAULT_TONE = "GOLD"
        const val PREFS = "profiles"
        const val LOCKOUT_MS = 30_000L
        private const val MAX_FAILS = 5
        private const val ITERATIONS = 12_000
        const val MAX_PROFILES = 8
        const val PASS_PREFS = "_profile_pass"
        const val GUARD_PREFS = "_profile_guard"
        private const val MAX_LOCKOUT_MS = 60 * 60_000L
        const val RECOVERY_QUESTIONS = 3
        private val SPACES = Regex("\\s+")
        val PROFILE_FILES = listOf("online_history.json", "online_bookmarks.json")
        val SCOPED_PREFS = listOf("yt_history", "online_settings", "private_vault", "pinned_extensions", "pinned_playlists", "upcoming")
    }
}
