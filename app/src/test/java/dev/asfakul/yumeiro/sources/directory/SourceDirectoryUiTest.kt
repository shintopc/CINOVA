package dev.asfakul.yumeiro.sources.directory

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.asfakul.yumeiro.ui.screens.sources.AddSourceScreen
import dev.asfakul.yumeiro.ui.screens.sources.MySourcesScreen
import dev.asfakul.yumeiro.ui.theme.MTPlayerTheme
import dev.asfakul.yumeiro.ui.tv.LocalTvMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class SourceDirectoryPhoneUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun addSourceScreenShowsDirectoryFiltersAndThirdPartyWarning() {
        rule.setContent {
            MTPlayerTheme {
                AddSourceScreen(onBack = {}, onOpenMySources = {})
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("add_source_screen").assertIsDisplayed()
        rule.onNodeWithTag("add_source_search").assertIsDisplayed()
        rule.onNodeWithText("Cloudstream Providers (Official)").assertIsDisplayed()
        rule.onNodeWithText("Cinemeta (Official Stremio)").assertIsDisplayed()

        // Search filters down to Nuvio Providers
        rule.onNodeWithTag("add_source_search").performTextInput("Nuvio")
        rule.waitForIdle()
        rule.onNodeWithText("Nuvio Providers").assertIsDisplayed()

        // Clicking Add Source on community repo shows third-party security notice
        val nuvioId = SourceDirectoryCatalog.idFor("https://raw.githubusercontent.com/tapframe/nuvio-providers/HEAD/manifest.json")
        rule.onNodeWithTag("repo_add_btn_$nuvioId").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Third-party repository").assertIsDisplayed()
    }

    @Test
    fun mySourcesScreenShowsEmptyStateAndBrowseAction() {
        rule.setContent {
            MTPlayerTheme {
                MySourcesScreen(onBack = {}, onOpenAddSource = {})
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("my_sources_screen").assertIsDisplayed()
        rule.onNodeWithTag("my_sources_empty").assertIsDisplayed()
        rule.onNodeWithTag("my_sources_browse_btn").assertIsDisplayed()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w960dp-h540dp-xhdpi")
class SourceDirectoryTvUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun addSourceAndMySourcesRenderOnAndroidTv() {
        rule.setContent {
            CompositionLocalProvider(LocalTvMode provides true) {
                MTPlayerTheme {
                    AddSourceScreen(onBack = {}, onOpenMySources = {})
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("add_source_screen").assertIsDisplayed()
        rule.onNodeWithTag("add_source_grid").assertIsDisplayed()
        rule.onNodeWithText("Cinemeta (Official Stremio)").assertIsDisplayed()
        rule.onNodeWithTag("add_source_my_sources_btn").assertIsDisplayed()
    }
}
