/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova

import androidx.compose.ui.graphics.toArgb
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shintopc.cinova.player.PipController
import com.shintopc.cinova.stream.IncomingMedia
import com.shintopc.cinova.stream.StreamRepository
import com.shintopc.cinova.ui.screens.MTPlayerApp
import com.shintopc.cinova.ui.theme.MTPlayerTheme
import com.shintopc.cinova.ui.theme.rememberMtPalette
import com.shintopc.cinova.ui.viewmodel.MainViewModel
import com.shintopc.cinova.update.UpdateManager
import com.shintopc.cinova.update.UpdateNotifier

/**
 * Extends CloudStream's compatible MainActivity (an AppCompatActivity) so extensions can show their
 * own dialogs and settings screens from the current activity.
 */
class MainActivity : com.lagradost.cloudstream3.MainActivity() {
    /**
     * ADR-014: when extension code asks for the window manager (it is about to build a dialog or a
     * pop-up), the window it opens next is checked against the extension pop-up policy. The
     * manager itself is never wrapped (the framework casts it). The stack is only read while an
     * extension is loaded.
     */
    override fun getSystemService(name: String): Any? {
        val service = super.getSystemService(name)
        if (name == WINDOW_SERVICE && service is android.view.WindowManager) {
            com.shintopc.cinova.online.ExtensionWindowWatch.onWindowServiceRequested(service)
        }
        return service
    }

    override fun getWindowManager(): android.view.WindowManager {
        val wm = super.getWindowManager()
        com.shintopc.cinova.online.ExtensionWindowWatch.onWindowServiceRequested(wm)
        return wm
    }

    override fun onDestroy() {
        com.shintopc.cinova.online.ExtensionPopups.clear()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // F-07: one result launcher for hand-offs to VLC / MX / mpv / Just (watched position comes back here).
        com.shintopc.cinova.player.ExternalPlayerHost.launcher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
            com.shintopc.cinova.player.ExternalPlayerHost.onResult(it.data)
        }
        com.shintopc.cinova.online.ExtensionPopups.init(this)
        com.shintopc.cinova.cast.CastSupport.warm(this)
        enableEdgeToEdge()
        // SPLASH-2: the window is the saved theme's page colour from the first pixel (it was always black).
        com.shintopc.cinova.ui.theme.LaunchLook.beforeFirstFrame(this)
        StreamRepository.init(this)
        // Non-critical plugin toasts are collected into a collapsed tray; critical errors/warnings surface immediately
        // unless extension pop-ups are strictly set to Block all.
        com.lagradost.cloudstream3.CommonActivity.toastHandler = { text, _ ->
            if (com.shintopc.cinova.online.ExtensionPopups.mode.value == com.shintopc.cinova.online.ExtensionPopups.Mode.BLOCK_ALL) {
                // Strictly block all extension toast pop-ups.
            } else if (com.shintopc.cinova.online.PluginNotifications.isCritical(text)) {
                com.shintopc.cinova.ui.components.AppMessages.error(this, text)
            } else {
                com.shintopc.cinova.online.PluginNotifications.record(text)
            }
        }

        // Background update check on app open (once per process; restores running downloads).
        // Re-signed / repackaged copies never auto-update (official APKs could not install over them).
        val unofficial = com.shintopc.cinova.security.IntegrityGuard.isUnofficial(this)
        UpdateManager.get(this).onAppStart(autoCheckAllowedForBuild = BuildConfig.AUTO_UPDATE_CHECK && !unofficial)
        handleIntent(intent)
        com.shintopc.cinova.ui.tv.TvMode.init(this)

        // PR-1: decided before the first frame, so nothing of the app is drawn (or reachable with the
        // remote) behind "Who's watching?" (Plex fixed exactly that bypass on Android TV).
        com.shintopc.cinova.ui.screens.profiles.ProfileSession.decide(this)
        // A11Y-EXT-1: an extension's invisible 1 px WebView stays out of screen readers and remote focus.
        com.shintopc.cinova.online.ForeignViewGuard.attach(this)
        setContent {
            val palette = rememberMtPalette()
            LaunchedEffect(palette.isDark, palette.background) {
                // SPLASH-2: a theme change also changes the window colour and the next cold start's splash.
                com.shintopc.cinova.ui.theme.LaunchLook.apply(
                    this@MainActivity,
                    com.shintopc.cinova.ui.theme.LaunchLook.lookFor(palette.isDark, palette.background == androidx.compose.ui.graphics.Color.Black),
                    palette.background.toArgb(),
                )
                val style = if (palette.isDark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            // TV layout: what the device reports, unless Settings → Navigation bar → Layout overrides it.
            val tvDetected = androidx.compose.runtime.remember { com.shintopc.cinova.ui.tv.TvMode.detect(this@MainActivity) }
            val tvPref by com.shintopc.cinova.ui.tv.TvMode.pref.collectAsState()
            val tv = com.shintopc.cinova.ui.tv.TvMode.resolve(tvPref, tvDetected)
            androidx.compose.runtime.CompositionLocalProvider(com.shintopc.cinova.ui.tv.LocalTvMode provides tv) {
                MTPlayerTheme(palette = palette) {
                    val viewModel: MainViewModel = viewModel()
                    val profileChosen by com.shintopc.cinova.ui.screens.profiles.ProfileSession.chosen.collectAsState()
                    val showGateSplash = androidx.compose.runtime.saveable.rememberSaveable {
                        androidx.compose.runtime.mutableStateOf(!profileChosen)
                    }
                    if (profileChosen) {
                        MTPlayerApp(viewModel = viewModel)
                    } else {
                        com.shintopc.cinova.ui.screens.profiles.ProfileGate(this@MainActivity) // PR-1
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showGateSplash.value,
                            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(0)),
                            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)),
                        ) {
                            com.shintopc.cinova.ui.screens.splash.SplashScreen(
                                onSplashFinished = { showGateSplash.value = false },
                            )
                        }
                    }
                    com.shintopc.cinova.ui.screens.extras.AppLockGate(this@MainActivity)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        com.shintopc.cinova.security.Privacy.onStart(this)
    }

    override fun onResume() {
        super.onResume()
        com.shintopc.cinova.cast.CastSupport.restoreSession(this)
    }

    override fun onStop() {
        super.onStop()
        com.shintopc.cinova.security.Privacy.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    @Deprecated("Only for the Android 7–8 app-lock screen (no BiometricPrompt there).")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == com.shintopc.cinova.security.Privacy.REQ_CONFIRM_CREDENTIAL) {
            com.shintopc.cinova.security.Privacy.onCredentialResult(resultCode == RESULT_OK)
        }
    }

    /** Android 9–11: enter picture-in-picture when the user presses Home during video playback. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        PipController.onUserLeaveHint?.invoke()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == UpdateNotifier.ACTION_OPEN_UPDATE) {
            // Opened from the "update ready" notification: bring the update dialog back.
            UpdateManager.get(this).showDialog()
            return
        }
        if (intent?.action == com.shintopc.cinova.online.download.DownloadWorker.ACTION_OPEN_DOWNLOADS) {
            com.shintopc.cinova.ui.screens.downloads.DownloadsNav.open()
            return
        }
        if (intent?.action == com.shintopc.cinova.notify.AppNotifier.ACTION_OPEN_INBOX) {
            // Opened from a Yumeiro notification: show the inbox and mark that item as read.
            intent.getStringExtra(com.shintopc.cinova.notify.AppNotifier.EXTRA_ITEM)?.let {
                com.shintopc.cinova.notify.Inbox.markRead(this, it)
            }
            // A notice with a deep link opens its target straight away (validated again here: the
            // intent could come from an old notification). Anything else lands in the inbox.
            val link = com.shintopc.cinova.notify.FcmPlan.safeLink(intent.getStringExtra(com.shintopc.cinova.notify.AppNotifier.EXTRA_LINK))
            val pages = com.shintopc.cinova.ui.screens.extras.AppPages
            when {
                link == null || link == "inbox" -> pages.open(com.shintopc.cinova.ui.screens.extras.AppPages.Page.INBOX)
                link.startsWith("https://") -> if (!com.shintopc.cinova.ui.screens.extras.Links.open(this, link, tell = false)) pages.open(com.shintopc.cinova.ui.screens.extras.AppPages.Page.INBOX)
                else -> pages.runAction(link)
            }
            return
        }
        com.shintopc.cinova.widget.ContinueWidget.itemFrom(intent)?.let { com.shintopc.cinova.widget.TitleNav.open(it); return }
        intent?.data?.let { uri ->
            if (com.shintopc.cinova.online.anime.AnimeSync.handleRedirect(this, uri) { msg -> runOnUiThread { com.shintopc.cinova.ui.components.AppMessages.show(this, msg) } }) return
        }
        // Extension, repository and add-on links / files (any ecosystem) go to "Add anything".
        val incoming = intent?.data ?: intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            @Suppress("DEPRECATION") (it.getParcelableExtra(Intent.EXTRA_STREAM) as? android.net.Uri)
                ?: it.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { t -> !t.contains(' ') }?.let(android.net.Uri::parse)
        }
        val incomingName = incoming?.takeIf { it.scheme == "content" }?.let { u ->
            runCatching { contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull()
        }
        if (incoming != null && com.shintopc.cinova.ui.screens.sources.UniversalAddInbox.offer(incoming, incomingName)) return
        IncomingMedia.handle(this, intent)
    }
}
