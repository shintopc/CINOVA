package com.shintopc.cinova.cast

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.CastStatusCodes
import com.google.android.gms.cast.MediaError
import com.shintopc.cinova.data.model.VideoItem
import com.shintopc.cinova.stream.DrmScheme
import com.shintopc.cinova.ui.screens.video.VideoPlayerTopBar
import com.shintopc.cinova.ui.theme.MTPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastCompatibilityTest {
    @get:Rule
    val rule = createComposeRule()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `CastOptionsProvider configures Default Media Receiver and ExpandedController`() {
        val opts = CastOptionsProvider().getCastOptions(ctx)
        assertEquals(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID, opts.receiverApplicationId)
        assertTrue(opts.stopReceiverApplicationWhenEndingSession)
        assertTrue(opts.resumeSavedSession)
        assertTrue(opts.enableReconnectionService)
        val media = opts.castMediaOptions
        assertNotNull(media)
        assertEquals(CastExpandedControllerActivity::class.qualifiedName, media?.expandedControllerActivityClassName)
        assertNotNull(media?.notificationOptions)
    }

    @Test
    fun `checkStreamCompatibility validates mp4 hls dash headers drm and protocols`() {
        val mp4 = CastSupport.checkStreamCompatibility("https://cdn.example.com/movie.mp4")
        assertTrue(mp4.supported)
        assertNull(mp4.blockingReason)
        assertNull(mp4.warning)

        val hls = CastSupport.checkStreamCompatibility("https://cdn.example.com/live/master.m3u8", isHls = true)
        assertTrue(hls.supported)
        assertNotNull(hls.warning)

        val dash = CastSupport.checkStreamCompatibility("http://cdn.example.com/manifest.mpd", isDash = true)
        assertTrue(dash.supported)
        assertNotNull(dash.warning)

        val protected = CastSupport.checkStreamCompatibility(
            "https://cdn.example.com/video.mp4",
            headers = mapOf("Referer" to "https://site.example", "Cookie" to "a=b"),
        )
        assertTrue(protected.supported)
        assertTrue(protected.requiresProxy)
        assertNotNull(protected.warning)

        val drm = CastSupport.checkStreamCompatibility("https://cdn.example.com/stream.mpd", drmScheme = DrmScheme.WIDEVINE)
        assertFalse(drm.supported)
        assertTrue(drm.blockingReason!!.contains("DRM"))

        val rtsp = CastSupport.checkStreamCompatibility("rtsp://cam.example.com/live")
        assertFalse(rtsp.supported)
        assertTrue(rtsp.blockingReason!!.contains("HTTP/HTTPS"))

        val loopback = CastSupport.checkStreamCompatibility("http://127.0.0.1:8090/stream/movie.mkv")
        assertFalse(loopback.supported)
        assertTrue(loopback.blockingReason!!.contains("loopback"))
    }

    @Test
    fun `decodeCastError translates SDK and media errors clearly`() {
        assertTrue(
            CastSupport.decodeCastError(
                CastStatusCodes.FAILED,
                MediaError.DetailedErrorCode.HLS_NETWORK_MASTER_PLAYLIST,
                null,
            ).contains("network/CORS"),
        )
        assertTrue(
            CastSupport.decodeCastError(
                CastStatusCodes.FAILED,
                MediaError.DetailedErrorCode.MEDIA_DECODE,
                null,
            ).contains("codec"),
        )
        assertTrue(
            CastSupport.decodeCastError(
                CastStatusCodes.FAILED,
                MediaError.DetailedErrorCode.MEDIA_SRC_NOT_SUPPORTED,
                null,
            ).contains("not supported"),
        )
        assertTrue(
            CastSupport.decodeCastError(CastStatusCodes.TIMEOUT, null, null).contains("timed out"),
        )
    }

    @Test
    fun `VideoPlayerTopBar exposes Cast button when handler provided`() {
        rule.setContent {
            MTPlayerTheme {
                VideoPlayerTopBar(
                    video = VideoItem(id = "v1", title = "Sample", durationMs = 1000L, uri = "https://cdn.example.com/a.mp4", folderName = "Yumix"),
                    currentSpeed = 1f,
                    isPipSupported = false,
                    onBackClick = {},
                    onAudioTrackClick = {},
                    onSubtitleClick = {},
                    onSpeedClick = {},
                    onAspectRatioClick = {},
                    onPipClick = {},
                    onInfoClick = {},
                    onLockClick = {},
                    onCastClick = {},
                )
            }
        }
        rule.onNodeWithTag("video_cast_btn").assertIsDisplayed()
    }
}
