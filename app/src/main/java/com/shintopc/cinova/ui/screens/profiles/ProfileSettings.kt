package com.shintopc.cinova.ui.screens.profiles

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.security.Privacy
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.components.DialogTone
import com.shintopc.cinova.ui.components.TsukiDialog
import com.shintopc.cinova.ui.theme.AccentTone
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.launch

/**
 * PR-1: Settings → Privacy → Profiles. Lists the profiles; tap one to rename it, pick its colour, set a
 * PIN or the phone's lock, switch to it, or delete it. Another profile's settings open only after its
 * own lock, so a child's profile can not remove a parent's PIN.
 */
@Composable
fun ProfilesSettings(activity: Activity?) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Profiles.init(context) }
    val list by Profiles.profiles.collectAsState()
    val current by Profiles.currentFlow.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    var unlocking by remember { mutableStateOf<Profiles.Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var mainCheck by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    Column(Modifier.testTag("profiles_settings")) {
        list.forEach { p ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable { if (p.id != current && p.locked) unlocking = p else editing = p.id }
                    .padding(vertical = 8.dp).testTag("profile_row_${p.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileAvatar(p, 40.dp, selected = p.id == current)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(if (p.id == current) "Watching now" else null, if (p.hasPin) "PIN" else null, if (p.biometric) "Screen lock" else null, if (!p.locked) "No lock" else null).joinToString(" · "),
                        color = TextTertiary, fontSize = 12.sp,
                    )
                }
                Icon(Icons.Default.ChevronRight, null, tint = TextTertiary)
            }
        }
        if (list.size < Profiles.MAX_PROFILES) Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { if (Profiles.needsMainUnlock(context)) mainCheck = true else adding = true }.padding(vertical = 10.dp).testTag("profile_add"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).border(1.dp, TextTertiary, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Default.Add, null, tint = TextPrimary) }
            Spacer(Modifier.width(12.dp))
            Text("Add profile", color = TextPrimary, fontSize = 15.sp)
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { confirmSignOut = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                contentColor = OnAccent,
            ),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.horizontalGradient(listOf(BrandCoral, BrandGold)))
                .testTag("profile_sign_out"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = OnAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Sign out & switch profile",
                    color = OnAccent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("Each profile has its own history, Continue watching, My List, favorites, YouTube history, adult-content switch and private downloads. Extensions, settings and the phone's library are shared.",
            color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
    }
    if (adding) NameAndColourDialog("New profile", "", AccentTone.entries[list.size % AccentTone.entries.size], onDismiss = { adding = false }) { name, tone ->
        adding = false
        val p = Profiles.add(context, name, tone)
        AppMessages.success(context, "${p.name} added. Open it from Who's watching? or here.")
    }
    // Netflix's "require PIN to add profiles": with the main profile locked, a child's profile can't add one.
    if (mainCheck && activity != null) Profiles.find(context, Profiles.DEFAULT)?.let { main ->
        UnlockProfileDialog(activity, main, title = "${main.name}'s lock is needed to add a profile", onDismiss = { mainCheck = false }, onUnlocked = { mainCheck = false; adding = true })
    }
    unlocking?.let { p -> if (activity != null) UnlockProfileDialog(activity, p, title = "Edit ${p.name}", onDismiss = { unlocking = null }, onUnlocked = { unlocking = null; editing = p.id }) }
    editing?.let { id -> list.firstOrNull { it.id == id }?.let { p -> EditProfileDialog(activity, p, isCurrent = p.id == current, onDismiss = { editing = null }) } }
    if (confirmSignOut) {
        TsukiDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out & switch profile?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("You will return to the Who's watching? screen to choose another profile.", color = TextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmSignOut = false
                        ProfileSession.signOut()
                    },
                    modifier = Modifier.testTag("profile_sign_out_confirm"),
                ) {
                    Text("Sign out", color = BrandCoral, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun ProfileToggleRow(
    label: String,
    checked: Boolean,
    tag: String,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextPrimary, fontSize = 14.sp)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = TextTertiary, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun EditProfileDialog(activity: Activity?, p: Profiles.Profile, isCurrent: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        com.shintopc.cinova.developer.DeveloperMode.init(context)
        com.shintopc.cinova.online.OnlineSettings.init(context)
    }
    val allowNsfwOnly by com.shintopc.cinova.developer.DeveloperMode.allowNsfwOnlyProfileMode.collectAsState()
    val currentAdult by com.shintopc.cinova.online.OnlineSettings.adult.collectAsState()
    val currentAdultPrivate by com.shintopc.cinova.online.OnlineSettings.adultPrivate.collectAsState()
    var profileAdult by remember(p.id) { mutableStateOf(com.shintopc.cinova.online.OnlineSettings.isAdultForProfile(context, p.id)) }
    var profileAdultPrivate by remember(p.id) { mutableStateOf(com.shintopc.cinova.online.OnlineSettings.isAdultPrivateForProfile(context, p.id)) }
    val adultOn = if (isCurrent) currentAdult else profileAdult
    val adultPrivate = if (isCurrent) currentAdultPrivate else profileAdultPrivate

    var rename by remember { mutableStateOf(false) }
    var pinStep by remember { mutableStateOf(0) } // 1 = new PIN, 2 = repeat
    var firstPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var questions by remember { mutableStateOf(false) }
    // OWN-12: an action that waits for the current PIN; settingFirst: the PIN being set is the profile's first.
    var guard by remember { mutableStateOf<(() -> Unit)?>(null) }
    var settingFirst by remember { mutableStateOf(false) }
    var mainUnlockMode by remember { mutableStateOf<Profiles.ContentMode?>(null) }
    var promptNsfwLock by remember { mutableStateOf(false) }
    var confirmAdult by remember { mutableStateOf(false) }
    var adultMainCheck by remember { mutableStateOf(false) }
    fun guarded(action: () -> Unit) { if (ProfilePinGuard.needsCurrentPin(p)) guard = action else action() }
    fun applyContentMode(mode: Profiles.ContentMode) {
        Profiles.setContentMode(context, p.id, mode)
        if (mode == Profiles.ContentMode.STRICT_BLOCK) {
            com.shintopc.cinova.online.OnlineSettings.setAdultForProfile(context, p.id, false)
            profileAdult = false
        }
        if (mode == Profiles.ContentMode.NSFW_ONLY && !p.locked) {
            promptNsfwLock = true
        }
    }
    fun requestContentMode(mode: Profiles.ContentMode) {
        if (mode == p.contentMode) return
        val main = Profiles.find(context, Profiles.DEFAULT)
        when {
            p.id != Profiles.DEFAULT && main?.locked == true && activity != null -> mainUnlockMode = mode
            p.id == Profiles.DEFAULT && p.locked -> guarded { applyContentMode(mode) }
            else -> applyContentMode(mode)
        }
    }
    // PROFILE-PIC-1: the system photo picker (no storage permission); the copy is kept with the profile.
    val photoScope = androidx.compose.runtime.rememberCoroutineScope()
    var photoBusy by remember { mutableStateOf(false) }
    val photoPicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) photoScope.launch {
            photoBusy = true
            val err = com.shintopc.cinova.profiles.ProfilePhotos.import(context, p.id, uri)
            photoBusy = false
            if (err == null) AppMessages.success(context, "Picture updated for ${p.name}") else AppMessages.error(context, err)
        }
    }
    val pickPhoto = { photoPicker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    TsukiDialog(
        onDismissRequest = onDismiss,
        icon = { ProfileAvatar(p, 56.dp) },
        title = { Text(p.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { pickPhoto() }, enabled = !photoBusy, modifier = Modifier.testTag("profile_photo_pick")) {
                        Text(when { photoBusy -> "Saving…"; p.photo > 0L -> "Change picture"; else -> "Choose a picture" }, color = SpotifyGreen)
                    }
                    if (p.photo > 0L) TextButton(onClick = { photoScope.launch { com.shintopc.cinova.profiles.ProfilePhotos.remove(context, p.id); AppMessages.success(context, "Picture removed") } },
                        enabled = !photoBusy, modifier = Modifier.testTag("profile_photo_remove")) { Text("Remove picture", color = TextSecondary) }
                }
                ToneRow(p.tone) { Profiles.setTone(context, p.id, it) }
                Spacer(Modifier.height(8.dp))
                ActionRow("Rename", "profile_rename") { rename = true }
                ActionRow(if (p.hasPin) "Change PIN" else "Set a PIN", "profile_pin") { guarded { pinError = null; settingFirst = !p.hasPin; pinStep = 1 } }
                if (p.hasPin) ActionRow("Remove PIN", "profile_pin_remove") { guarded { Profiles.setPin(context, p.id, null); AppMessages.success(context, "PIN removed") } }
                if (p.hasPin) ActionRow(if (p.hasRecovery) "Change security questions" else "Set security questions", "profile_recovery") { guarded { questions = true } }
                if (p.hasRecovery) ActionRow("Remove security questions", "profile_recovery_remove") { guarded { Profiles.setRecovery(context, p.id, emptyList(), emptyList()); AppMessages.success(context, "Security questions removed") } }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Unlock with the phone's lock", color = TextPrimary, fontSize = 14.sp)
                        Text(if (Privacy.canAuthenticate(context)) "Fingerprint, face or screen lock" else "Set a screen lock in Android settings first", color = TextTertiary, fontSize = 12.sp)
                    }
                    Switch(p.biometric, onCheckedChange = { on ->
                        if (!on) Profiles.setBiometric(context, p.id, false)
                        else if (activity != null) Privacy.verify(activity, "Lock ${p.name}") { ok -> if (ok) Profiles.setBiometric(context, p.id, true) else AppMessages.error(context, "Not turned on") }
                    }, modifier = Modifier.testTag("profile_bio"))
                }
                if (!isCurrent && activity != null) ActionRow("Switch to ${p.name}", "profile_switch") { ProfileSession.open(activity, p.id) }
                Spacer(Modifier.height(8.dp))
                Text("Content filter", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Profiles.ContentMode.entries
                    .filter { it != Profiles.ContentMode.NSFW_ONLY || allowNsfwOnly }
                    .forEach { mode ->
                    val selected = p.contentMode == mode
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { requestContentMode(mode) }
                            .testTag("profile_mode_${mode.name.lowercase()}")
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(mode.label, color = if (selected) SpotifyGreen else TextPrimary, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                            Text(mode.detail, color = TextTertiary, fontSize = 11.sp)
                        }
                        if (selected) Text("Active", color = SpotifyGreen, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("18+ content", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                if (p.contentMode == Profiles.ContentMode.STRICT_BLOCK) {
                    ProfileToggleRow(
                        label = "Show 18+ content",
                        checked = false,
                        tag = "setting_adult",
                        subtitle = "Blocked by this profile's Strict block mode.",
                    ) {
                        AppMessages.error(context, "Blocked by Strict block mode")
                    }
                } else {
                    ProfileToggleRow(
                        label = "Show 18+ content",
                        checked = adultOn,
                        tag = "setting_adult",
                        subtitle = "Adult extensions and titles for this profile. Off by default.",
                    ) { on ->
                        if (!on) {
                            com.shintopc.cinova.online.OnlineSettings.setAdultForProfile(context, p.id, false)
                            profileAdult = false
                        } else if (p.id != Profiles.DEFAULT && Profiles.find(context, Profiles.DEFAULT)?.locked == true && activity != null) {
                            adultMainCheck = true
                        } else {
                            confirmAdult = true
                        }
                    }
                    if (adultOn) {
                        ProfileToggleRow(
                            label = "Keep 18+ activity private",
                            checked = adultPrivate,
                            tag = "setting_adult_private",
                            subtitle = "18+ titles are hidden from Home, feeds, suggestions and Continue watching. Find them with search.",
                        ) { on ->
                            com.shintopc.cinova.online.OnlineSettings.setAdultPrivateForProfile(context, p.id, on)
                            profileAdultPrivate = on
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Content types", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                ProfileToggleRow("Anime", p.allowAnime, "profile_type_anime") { on ->
                    Profiles.setMediaTypes(context, p.id, on, p.allowMovies, p.allowSeries)
                }
                ProfileToggleRow("Movies", p.allowMovies, "profile_type_movies") { on ->
                    Profiles.setMediaTypes(context, p.id, p.allowAnime, on, p.allowSeries)
                }
                ProfileToggleRow("Series", p.allowSeries, "profile_type_series") { on ->
                    Profiles.setMediaTypes(context, p.id, p.allowAnime, p.allowMovies, on)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (p.preferredLanguages.isEmpty()) "Desired languages (All)" else "Desired languages",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Profiles.DESIRED_LANGUAGES.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { (code, label) ->
                                val selected = code in p.preferredLanguages
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) SpotifyGreen.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                        .border(1.dp, if (selected) SpotifyGreen else Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            val next = if (selected) p.preferredLanguages - code else p.preferredLanguages + code
                                            Profiles.setPreferredLanguages(context, p.id, next)
                                        }
                                        .padding(vertical = 7.dp, horizontal = 6.dp)
                                        .testTag("profile_lang_$code"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) SpotifyGreen else TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                    )
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (p.id != Profiles.DEFAULT) ActionRow("Delete profile", "profile_delete", danger = true) { confirmDelete = true }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
    if (questions) SecurityQuestionsDialog(p) { questions = false }
    if (rename) NameAndColourDialog("Rename", p.name, null, onDismiss = { rename = false }) { name, _ -> rename = false; Profiles.rename(context, p.id, name) }
    if (pinStep > 0) PinPadDialog(
        title = if (pinStep == 1) "New PIN for ${p.name}" else "Repeat the PIN",
        subtitle = "4 to 8 digits", error = pinError,
        onDismiss = { pinStep = 0 },
        onPin = { pin ->
            if (pinStep == 1) { firstPin = pin; pinError = null; pinStep = 2 }
            else if (pin != firstPin) { pinError = "The PINs don't match"; pinStep = 1 }
            else {
                val askQuestions = ProfilePinGuard.askQuestionsAfterSet(settingFirst, p)
                Profiles.setPin(context, p.id, pin); pinStep = 0; AppMessages.success(context, "PIN set for ${p.name}")
                if (askQuestions) questions = true
            }
        },
    )
    guard?.let { action ->
        val title = "Current PIN for ${p.name}"
        if (activity != null) UnlockProfileDialog(activity, p, title = title, onDismiss = { guard = null }, onUnlocked = { guard = null; action() })
        else {
            var err by remember { mutableStateOf<String?>(null) }
            PinPadDialog(title = title, subtitle = "Enter the PIN", error = err, onDismiss = { guard = null }, onPin = { pin ->
                when (Profiles.checkPin(context, p.id, pin)) {
                    Profiles.PinCheck.OK, Profiles.PinCheck.NO_PIN -> { guard = null; action() }
                    Profiles.PinCheck.WRONG -> err = "Wrong PIN"
                    Profiles.PinCheck.LOCKED_OUT -> err = "Too many tries. Wait ${Profiles.waitText(Profiles.lockoutLeft(context, p.id))}"
                }
            })
        }
    }
    mainUnlockMode?.let { mode ->
        val main = Profiles.find(context, Profiles.DEFAULT)
        if (main != null && activity != null) {
            UnlockProfileDialog(
                activity,
                main,
                title = "${main.name}'s lock is needed",
                onDismiss = { mainUnlockMode = null },
                onUnlocked = { mainUnlockMode = null; applyContentMode(mode) },
            )
        }
    }
    if (adultMainCheck && activity != null) Profiles.find(context, Profiles.DEFAULT)?.let { main ->
        UnlockProfileDialog(
            activity,
            main,
            title = "${main.name}'s lock is needed for 18+",
            onDismiss = { adultMainCheck = false },
            onUnlocked = { adultMainCheck = false; confirmAdult = true },
        )
    }
    if (confirmAdult) TsukiDialog(
        tone = DialogTone.WARNING,
        onDismissRequest = { confirmAdult = false },
        title = { Text("Show 18+ content?") },
        text = { Text("Adult extensions and titles will appear in the market, home and search. Confirm you are 18 or older and that this content is legal where you live.") },
        confirmButton = {
            TextButton(
                onClick = {
                    com.shintopc.cinova.online.OnlineSettings.setAdultForProfile(context, p.id, true)
                    profileAdult = true
                    confirmAdult = false
                },
                modifier = Modifier.testTag("adult_confirm"),
            ) { Text("I'm 18 or older") }
        },
        dismissButton = { TextButton(onClick = { confirmAdult = false }) { Text("Cancel") } },
    )
    if (promptNsfwLock) TsukiDialog(
        onDismissRequest = { promptNsfwLock = false },
        title = { Text("Lock ${p.name}?") },
        text = { Text("This profile is now NSFW only. Add a PIN so nobody else can open it.") },
        confirmButton = {
            TextButton(onClick = {
                promptNsfwLock = false
                pinError = null
                settingFirst = !p.hasPin
                pinStep = 1
            }) { Text("Set PIN") }
        },
        dismissButton = { TextButton(onClick = { promptNsfwLock = false }) { Text("Not now") } },
    )
    val deleteScope = androidx.compose.runtime.rememberCoroutineScope()
    if (confirmDelete) TsukiDialog(
        tone = DialogTone.DANGER,
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${p.name}?") },
        text = { Text("Its history, lists, favorites, private downloads and the extensions only it added are removed from this phone. This can't be undone.") },
        confirmButton = { TextButton(onClick = {
            confirmDelete = false
            val wasCurrent = isCurrent
            // F-19-EXT: the removal writes files (profile data, extension owners): off the main thread.
            deleteScope.launch {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Profiles.remove(context, p.id) }
                onDismiss()
                if (wasCurrent && activity != null) com.shintopc.cinova.backup.Restart.now(activity)
            }
        }, modifier = Modifier.testTag("profile_delete_confirm")) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ActionRow(label: String, tag: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(label, color = if (danger) com.shintopc.cinova.ui.theme.DangerTone else TextPrimary, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 12.dp).testTag(tag))
}

@Composable
private fun ToneRow(selected: AccentTone, onPick: (AccentTone) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        AccentTone.entries.forEach { t ->
            val on = t == selected
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = t.label) { onPick(t) }
                    .semantics { this.selected = on }.testTag("profile_tone_${t.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(t.swatch).border(if (on) 3.dp else 0.dp, if (on) TextPrimary else Color.Transparent, CircleShape))
            }
        }
    }
}

@Composable
private fun NameAndColourDialog(title: String, initial: String, tone: AccentTone?, onDismiss: () -> Unit, onDone: (String, AccentTone) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var pick by remember { mutableStateOf(tone ?: AccentTone.GOLD) }
    TsukiDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(24) }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth().testTag("profile_name"))
                if (tone != null) { Spacer(Modifier.height(12.dp)); ToneRow(pick) { pick = it } }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(name, pick) }, enabled = name.isNotBlank(), modifier = Modifier.testTag("profile_name_ok")) { Text("Save", color = if (name.isNotBlank()) SpotifyGreen else TextTertiary) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
