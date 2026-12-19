package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.profiles.ProfilesStore
import com.shintopc.cinova.storage.KeyValueStoreProvider

@Stable
class DesktopProfilesController(
    private val storeProvider: () -> ProfilesStore = { DesktopStorage.profiles },
    private val prefsProvider: () -> KeyValueStoreProvider? = {
        if (DesktopStorage.isInitialized()) DesktopStorage.prefs else null
    },
    private val onProfileSwitched: () -> Unit = {
        if (DesktopStorage.isInitialized()) DesktopStorage.reloadProfileStores()
    },
) {
    var profiles by mutableStateOf<List<ProfilesStore.ProfileRecord>>(emptyList())
        private set

    var activeProfileId by mutableStateOf(ProfilesStore.DEFAULT)
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    val activeProfile: ProfilesStore.ProfileRecord?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()

    fun refresh() {
        val prefs = prefsProvider() ?: run {
            profiles = listOf(ProfilesStore.ProfileRecord(ProfilesStore.DEFAULT, "Me"))
            activeProfileId = ProfilesStore.DEFAULT
            return
        }
        val store = storeProvider()
        profiles = store.all(prefs)
        activeProfileId = store.currentId(prefs)
    }

    fun addProfile(name: String, toneName: String = ProfilesStore.DEFAULT_TONE): Boolean {
        val prefs = prefsProvider() ?: return false
        val clean = name.trim()
        if (clean.isEmpty()) {
            errorMessage = "Profile name cannot be empty."
            return false
        }
        val store = storeProvider()
        if (store.all(prefs).size >= ProfilesStore.MAX_PROFILES) {
            errorMessage = "Maximum of ${ProfilesStore.MAX_PROFILES} profiles reached."
            return false
        }
        val created = store.add(prefs, clean, toneName)
        refresh()
        errorMessage = null
        statusMessage = "Created profile \"${created.name}\"."
        return true
    }

    fun switchProfile(id: String, pin: String? = null): ProfilesStore.PinCheck {
        val prefs = prefsProvider() ?: return ProfilesStore.PinCheck.OK
        val store = storeProvider()
        val target = store.find(prefs, id) ?: run {
            errorMessage = "Profile not found."
            return ProfilesStore.PinCheck.WRONG
        }
        if (target.pinHash != null) {
            val check = store.checkPin(prefs, id, pin.orEmpty())
            if (check != ProfilesStore.PinCheck.OK) {
                errorMessage = when (check) {
                    ProfilesStore.PinCheck.WRONG -> "Incorrect PIN."
                    ProfilesStore.PinCheck.LOCKED_OUT -> "Too many attempts. Wait ${store.waitText(store.lockoutLeft(prefs, id))}."
                    else -> "PIN required."
                }
                return check
            }
        }
        if (store.select(prefs, id)) {
            onProfileSwitched()
            refresh()
            errorMessage = null
            statusMessage = "Switched to ${target.name}."
            return ProfilesStore.PinCheck.OK
        }
        return ProfilesStore.PinCheck.WRONG
    }

    fun setContentMode(id: String, mode: ProfilesStore.ContentMode): Boolean {
        val prefs = prefsProvider() ?: return false
        val ok = storeProvider().setContentMode(prefs, id, mode)
        if (ok) {
            refresh()
            errorMessage = null
            statusMessage = "Updated content mode to ${mode.label}."
        }
        return ok
    }

    fun setPin(id: String, pin: String?): Boolean {
        val prefs = prefsProvider() ?: return false
        val store = storeProvider()
        if (!pin.isNullOrEmpty() && !store.validPin(pin)) {
            errorMessage = "PIN must be 4–8 digits."
            return false
        }
        val ok = store.setPin(prefs, id, pin)
        if (ok) {
            refresh()
            errorMessage = null
            statusMessage = if (pin.isNullOrEmpty()) "PIN removed." else "PIN updated."
        }
        return ok
    }

    fun renameProfile(id: String, newName: String): Boolean {
        val prefs = prefsProvider() ?: return false
        val clean = newName.trim()
        if (clean.isEmpty()) {
            errorMessage = "Profile name cannot be empty."
            return false
        }
        val store = storeProvider()
        val duplicate = store.all(prefs).any { it.id != id && it.name.equals(clean, ignoreCase = true) }
        if (duplicate) {
            errorMessage = "A profile named \"$clean\" already exists."
            return false
        }
        val ok = store.rename(prefs, id, clean)
        if (ok) {
            refresh()
            errorMessage = null
            statusMessage = "Renamed profile to \"$clean\"."
        } else {
            errorMessage = "Could not rename profile."
        }
        return ok
    }

    fun setProfileTone(id: String, toneName: String): Boolean {
        val prefs = prefsProvider() ?: return false
        val ok = storeProvider().setTone(prefs, id, toneName)
        if (ok) {
            refresh()
            errorMessage = null
            statusMessage = "Updated profile avatar style."
        }
        return ok
    }

    fun deleteProfile(id: String): Boolean {
        val prefs = prefsProvider() ?: return false
        if (id == ProfilesStore.DEFAULT) {
            errorMessage = "The default profile cannot be deleted."
            return false
        }
        val ok = storeProvider().remove(prefs, id)
        if (ok) {
            onProfileSwitched()
            refresh()
            errorMessage = null
            statusMessage = "Profile deleted."
        }
        return ok
    }

    fun clearMessages() {
        statusMessage = null
        errorMessage = null
    }
}
