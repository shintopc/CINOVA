/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.developer.installer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shintopc.cinova.developer.installer.AdultContentPolicy
import com.shintopc.cinova.developer.installer.InstallerCatalogs
import com.shintopc.cinova.developer.installer.InstallerProfile
import com.shintopc.cinova.developer.installer.RegionalPriority
import com.shintopc.cinova.developer.installer.SafetyPolicy
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary

private val PROFILE_SECTIONS = listOf(
    "1. Basic Info",
    "2. Country & Lang",
    "3. Regional",
    "4. Ecosystems",
    "5. Categories",
    "6. Safety",
    "7. Behaviour",
    "8. Summary",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FullProfileEditorDialog(
    initial: InstallerProfile,
    supportedEcosystems: List<SourceEcosystem>,
    onDismiss: () -> Unit,
    onSave: (InstallerProfile) -> Unit,
) {
    var sectionIndex by remember(initial.id) { mutableIntStateOf(0) }

    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var description by remember(initial.id) { mutableStateOf(initial.description) }
    var iconKey by remember(initial.id) { mutableStateOf(initial.iconKey) }

    var countryCode by remember(initial.id) { mutableStateOf(initial.countryCode) }
    var countryQuery by remember { mutableStateOf("") }
    var languages by remember(initial.id) { mutableStateOf(initial.preferredLanguages.toSet()) }
    var langQuery by remember { mutableStateOf("") }

    var regionalPriority by remember(initial.id) { mutableStateOf(initial.regionalPriority) }
    var customCountries by remember(initial.id) { mutableStateOf(initial.customPriorityCountries) }
    var customRegions by remember(initial.id) { mutableStateOf(initial.customPriorityRegions) }

    var ecosystems by remember(initial.id) { mutableStateOf(initial.ecosystems) }
    var ecoQuery by remember { mutableStateOf("") }

    var categories by remember(initial.id) { mutableStateOf(initial.categories) }

    var adultPolicy by remember(initial.id) { mutableStateOf(initial.adultContentPolicy) }
    var nsfwStrictMode by remember(initial.id) { mutableStateOf(initial.nsfwStrictMode) }
    var includeLimitedCompat by remember(initial.id) { mutableStateOf(initial.includeLimitedCompatibility) }
    var includeUnverifiedReview by remember(initial.id) { mutableStateOf(initial.includeUnverifiedReposInReview) }

    var autoSelectRepos by remember(initial.id) { mutableStateOf(initial.autoSelectRepositories) }
    var autoDiscoverExts by remember(initial.id) { mutableStateOf(initial.autoDiscoverExtensions) }
    var autoSelectExts by remember(initial.id) { mutableStateOf(initial.autoSelectExtensions) }
    var requireReview by remember(initial.id) { mutableStateOf(initial.requireReviewBeforeInstall) }

    var showConsentConfirm by remember { mutableStateOf(false) }

    fun buildDraft(): InstallerProfile = initial.copy(
        name = name.trim().ifBlank { "Custom Profile" },
        description = description.trim(),
        iconKey = iconKey,
        countryCode = countryCode,
        preferredLanguages = languages.toList(),
        regionalPriority = regionalPriority,
        customPriorityCountries = customCountries,
        customPriorityRegions = customRegions,
        prioritizeIndianRegional = regionalPriority == RegionalPriority.INDIA ||
            (regionalPriority == RegionalPriority.CUSTOM && ("IN" in customCountries || "India" in customRegions)),
        categories = categories,
        ecosystems = ecosystems,
        adultContentPolicy = if (nsfwStrictMode) AdultContentPolicy.SAFE_ONLY else adultPolicy,
        safetyPolicy = if (nsfwStrictMode) SafetyPolicy.STRICT_SAFE else adultPolicy.safetyPolicy,
        nsfwStrictMode = nsfwStrictMode,
        includeLimitedCompatibility = includeLimitedCompat,
        includeUnverifiedReposInReview = includeUnverifiedReview,
        autoSelectRepositories = autoSelectRepos,
        autoDiscoverExtensions = autoDiscoverExts,
        autoSelectExtensions = autoSelectExts,
        requireReviewBeforeInstall = requireReview,
    )

    if (showConsentConfirm) {
        AlertDialog(
            onDismissRequest = { showConsentConfirm = false },
            title = { Text("Confirm Adult Content Policy", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "You configured '${name.ifBlank { "Custom Profile" }}' with '${adultPolicy.label}'. " +
                        "UNKNOWN extensions will still remain in the manual Review queue and will never be auto-installed.",
                    color = TextPrimary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConsentConfirm = false
                        onSave(buildDraft())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandCoral, contentColor = OnAccent),
                ) {
                    Text("Confirm & Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConsentConfirm = false }) { Text("Cancel") }
            },
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxSize().testTag("profile_editor_dialog")) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (initial.id.isBlank()) "Create Installation Profile" else "Edit Profile: ${initial.name}",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                        Text(
                            "Section ${sectionIndex + 1} of ${PROFILE_SECTIONS.size}",
                            color = TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                // Section tabs
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PROFILE_SECTIONS.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = sectionIndex == idx,
                            onClick = { sectionIndex = idx },
                            label = { Text(label, fontSize = 11.sp) },
                        )
                    }
                }

                // Section body
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (sectionIndex) {
                        0 -> item("sec_basic") {
                            Text("1. Basic Information", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text("Profile Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = description,
                                onValueChange = { description = it },
                                label = { Text("Description (optional)") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text("Profile Icon", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                InstallerCatalogs.PROFILE_ICONS.forEach { (key, label) ->
                                    FilterChip(
                                        selected = iconKey == key,
                                        onClick = { iconKey = key },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }

                        1 -> item("sec_country_lang") {
                            Text("2. Country & Languages", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                "Selected Country: ${InstallerCatalogs.countryName(countryCode)} ($countryCode) · Independent of language selection.",
                                color = TextSecondary,
                                fontSize = 12.sp,
                            )
                            OutlinedTextField(
                                value = countryQuery,
                                onValueChange = { countryQuery = it },
                                label = { Text("Search countries") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val cq = countryQuery.trim().lowercase()
                            val matchingCountries = remember(cq) {
                                InstallerCatalogs.ALL_COUNTRIES.filter {
                                    cq.isEmpty() || it.name.lowercase().contains(cq) || it.code.lowercase().contains(cq)
                                }.take(30)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                matchingCountries.forEach { c ->
                                    FilterChip(
                                        selected = countryCode == c.code,
                                        onClick = { countryCode = c.code },
                                        label = { Text("${c.name} (${c.code})", fontSize = 11.sp) },
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Preferred Languages (${languages.size} selected — empty = all languages)",
                                color = BrandGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { languages = InstallerCatalogs.PINNED_LANGUAGE_CODES.toSet() }) {
                                    Text("Select Common", fontSize = 11.sp)
                                }
                                OutlinedButton(onClick = { languages = emptySet() }) {
                                    Text("Clear (All)", fontSize = 11.sp)
                                }
                            }
                            OutlinedTextField(
                                value = langQuery,
                                onValueChange = { langQuery = it },
                                label = { Text("Search languages") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val lq = langQuery.trim().lowercase()
                            val matchingLangs = remember(lq) {
                                InstallerCatalogs.ALL_LANGUAGES.filter {
                                    lq.isEmpty() || it.name.lowercase().contains(lq) || it.code.lowercase().contains(lq)
                                }.take(45)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                matchingLangs.forEach { l ->
                                    val sel = l.code in languages
                                    FilterChip(
                                        selected = sel,
                                        onClick = { languages = if (sel) languages - l.code else languages + l.code },
                                        label = { Text("${l.name} (${l.code.uppercase()})", fontSize = 11.sp) },
                                    )
                                }
                            }
                        }

                        2 -> item("sec_regional") {
                            Text("3. Regional Priority", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            RegionalPriority.entries.forEach { rp ->
                                val sel = regionalPriority == rp
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) BrandGold.copy(alpha = 0.14f) else GlassFill)
                                        .border(1.dp, if (sel) BrandGold else Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                                        .clickable { regionalPriority = rp }
                                        .padding(10.dp),
                                ) {
                                    Text(rp.label, color = if (sel) BrandGold else TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(rp.description, color = TextSecondary, fontSize = 11.sp)
                                }
                            }
                            if (regionalPriority == RegionalPriority.CUSTOM) {
                                Text("Custom Priority Regions", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    InstallerCatalogs.REGIONS.forEach { reg ->
                                        val sel = reg in customRegions
                                        FilterChip(
                                            selected = sel,
                                            onClick = { customRegions = if (sel) customRegions - reg else customRegions + reg },
                                            label = { Text(reg) },
                                        )
                                    }
                                }
                                Text("Custom Priority Countries", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    InstallerCatalogs.ALL_COUNTRIES.take(18).forEach { c ->
                                        val sel = c.code in customCountries
                                        FilterChip(
                                            selected = sel,
                                            onClick = { customCountries = if (sel) customCountries - c.code else customCountries + c.code },
                                            label = { Text("${c.name} (${c.code})", fontSize = 11.sp) },
                                        )
                                    }
                                }
                            }
                        }

                        3 -> item("sec_ecosystems") {
                            Text(
                                "4. Ecosystems (${if (ecosystems.isEmpty()) "All ${supportedEcosystems.size} Selected" else "${ecosystems.size} of ${supportedEcosystems.size} Selected"})",
                                color = BrandGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { ecosystems = supportedEcosystems.toSet() }) { Text("Select All", fontSize = 11.sp) }
                                OutlinedButton(onClick = { ecosystems = emptySet() }) { Text("Clear (All)", fontSize = 11.sp) }
                            }
                            OutlinedTextField(
                                value = ecoQuery,
                                onValueChange = { ecoQuery = it },
                                label = { Text("Search ecosystems") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val eq = ecoQuery.trim().lowercase()
                            supportedEcosystems.filter { eq.isEmpty() || it.label.lowercase().contains(eq) }.forEach { eco ->
                                val sel = eco in ecosystems
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) BrandGold.copy(alpha = 0.14f) else GlassFill)
                                        .border(1.dp, if (sel) BrandGold else Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                                        .clickable { ecosystems = if (sel) ecosystems - eco else ecosystems + eco }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(eco.label, color = if (sel) BrandGold else TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    CompatibilityBadge(eco.defaultCompatibility)
                                }
                            }
                        }

                        4 -> item("sec_categories") {
                            Text(
                                "5. Content Types (${if (categories.isEmpty()) "All Categories" else "${categories.size} Selected"})",
                                color = BrandGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    categories = InstallerCatalogs.CONTENT_CATEGORIES.map { it.id }.toSet()
                                    adultPolicy = AdultContentPolicy.COMPLETE
                                }) {
                                    Text("Select All", fontSize = 11.sp)
                                }
                                OutlinedButton(onClick = { categories = emptySet() }) {
                                    Text("Clear (All)", fontSize = 11.sp)
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                InstallerCatalogs.CONTENT_CATEGORIES.forEach { cat ->
                                    val sel = cat.id in categories || cat.aliases.any { it in categories.map(String::lowercase) }
                                    FilterChip(
                                        selected = sel,
                                        onClick = {
                                            categories = if (sel) {
                                                categories - cat.id - cat.aliases
                                            } else {
                                                categories + cat.id
                                            }
                                            if (!sel) {
                                                when (cat.id) {
                                                    "nsfw" -> if (adultPolicy != AdultContentPolicy.COMPLETE) {
                                                        adultPolicy = AdultContentPolicy.COMPLETE
                                                    }
                                                    "18_plus" -> if (adultPolicy == AdultContentPolicy.SAFE_ONLY) {
                                                        adultPolicy = AdultContentPolicy.INCLUDE_18_PLUS
                                                    }
                                                }
                                            }
                                        },
                                        label = { Text(cat.label) },
                                    )
                                }
                            }
                            if (InstallerCatalogs.isAdultOnlyCategorySelection(categories)) {
                                Text(
                                    "Adult-only mode: this profile will only keep 18+ / NSFW repositories and extensions.",
                                    color = BrandCoral,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        5 -> item("sec_safety") {
                            Text("6. Adult Content & Safety", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            BehaviourToggle("NSFW Strict Mode (Fail-Closed)", nsfwStrictMode) { on ->
                                nsfwStrictMode = on
                                if (on) adultPolicy = AdultContentPolicy.SAFE_ONLY
                            }
                            Text(
                                if (nsfwStrictMode) {
                                    "STRICT MODE ENABLED: Adult, NSFW, and unknown/unverified repositories and extensions are completely blocked."
                                } else {
                                    "UNKNOWN extensions always remain in the manual Review queue and are never auto-installed."
                                },
                                color = if (nsfwStrictMode) BrandCoral else TextSecondary,
                                fontSize = 11.sp,
                            )
                            AdultContentPolicy.entries.forEach { ap ->
                                val sel = (if (nsfwStrictMode) AdultContentPolicy.SAFE_ONLY else adultPolicy) == ap
                                val enabledOption = !nsfwStrictMode || ap == AdultContentPolicy.SAFE_ONLY
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) BrandGold.copy(alpha = 0.14f) else GlassFill)
                                        .border(1.dp, if (sel) BrandGold else Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                                        .clickable(enabled = enabledOption) { adultPolicy = ap }
                                        .padding(10.dp),
                                ) {
                                    Text(
                                        ap.label,
                                        color = when {
                                            sel -> BrandGold
                                            enabledOption -> TextPrimary
                                            else -> TextTertiary
                                        },
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                    )
                                    Text(ap.description, color = TextSecondary, fontSize = 11.sp)
                                }
                            }
                            BehaviourToggle("Include Limited Compatibility Ecosystems", includeLimitedCompat) { includeLimitedCompat = it }
                            BehaviourToggle("Include Unverified Repositories in Review", includeUnverifiedReview) { includeUnverifiedReview = it }
                        }

                        6 -> item("sec_behaviour") {
                            Text("7. Installation Behaviour", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            BehaviourToggle("Automatically select eligible repositories", autoSelectRepos) { autoSelectRepos = it }
                            BehaviourToggle("Automatically discover extensions", autoDiscoverExts) { autoDiscoverExts = it }
                            BehaviourToggle("Automatically select eligible SAFE extensions", autoSelectExts) { autoSelectExts = it }
                            BehaviourToggle("Require unified review before installation", requireReview) { requireReview = it }
                        }

                        7 -> item("sec_summary") {
                            val draft = buildDraft()
                            Text("8. Final Profile Summary", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            SummaryLine("Name", draft.name)
                            if (draft.description.isNotBlank()) SummaryLine("Description", draft.description)
                            SummaryLine("Country", "${InstallerCatalogs.countryName(draft.countryCode)} (${draft.countryCode})")
                            SummaryLine(
                                "Languages",
                                if (draft.preferredLanguages.isEmpty()) "All supported languages"
                                else draft.preferredLanguages.joinToString(", ") { it.uppercase() },
                            )
                            SummaryLine("Regional Priority", draft.regionalPriority.label)
                            SummaryLine(
                                "Ecosystems",
                                if (draft.ecosystems.isEmpty()) "All ${supportedEcosystems.size} supported ecosystems"
                                else draft.ecosystems.joinToString(", ") { it.label },
                            )
                            SummaryLine(
                                "Content Types",
                                if (draft.categories.isEmpty()) "All content categories"
                                else draft.categories.joinToString(", ") { InstallerCatalogs.categoryLabel(it) },
                            )
                            SummaryLine("Adult Content & Safety", draft.adultContentPolicy.label)
                            SummaryLine("NSFW Strict Mode", if (draft.nsfwStrictMode) "STRICT MODE ENABLED" else "Off")
                            SummaryLine(
                                "Installation Behaviour",
                                listOfNotNull(
                                    if (draft.autoSelectRepositories) "Auto-select repos" else "Manual repos",
                                    if (draft.autoDiscoverExtensions) "Auto-discover" else "Manual scan",
                                    if (draft.autoSelectExtensions) "Auto-select SAFE" else "Manual selection",
                                    if (draft.requireReviewBeforeInstall) "Review required" else "Direct review",
                                ).joinToString(" · "),
                            )
                        }
                    }
                }

                // Footer navigation
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (sectionIndex > 0) {
                        OutlinedButton(onClick = { sectionIndex-- }) { Text("Previous") }
                    } else {
                        OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (sectionIndex < PROFILE_SECTIONS.lastIndex) {
                            OutlinedButton(onClick = { sectionIndex++ }) { Text("Next") }
                        }
                        Button(
                            onClick = {
                                if (adultPolicy != AdultContentPolicy.SAFE_ONLY) {
                                    showConsentConfirm = true
                                } else {
                                    onSave(buildDraft())
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                            modifier = Modifier.testTag("profile_editor_save_btn"),
                        ) {
                            Text("Save Profile", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BehaviourToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GlassFill)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GlassFill)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, color = BrandGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(value, color = TextPrimary, fontSize = 12.sp)
    }
}
