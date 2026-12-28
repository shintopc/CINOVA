package com.shintopc.cinova.desktop

import com.shintopc.cinova.desktop.player.MpvConfiguration
import com.shintopc.cinova.desktop.player.MpvEmbeddedPlayer
import com.shintopc.cinova.desktop.player.PlaybackEvent
import com.shintopc.cinova.desktop.player.PlaybackSnapshot
import com.shintopc.cinova.desktop.player.PlaybackState
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Canvas
import java.awt.Color
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

/**
 * Real Windows x64 embedded libmpv compatibility & lifecycle test.
 * Skipped automatically if `libmpv-2.dll` or test media fixtures are not installed locally.
 */
class MpvCompatibilityIntegrationTest {

    private fun resolveDll(): File? {
        val localAppData = System.getenv("LOCALAPPDATA") ?: return null
        val dll = File(localAppData, "CINOVA\\native\\win-x64\\libmpv-2.dll")
        return dll.takeIf { it.isFile }
    }

    private fun testMedia(relative: String): File? {
        val localAppData = System.getenv("LOCALAPPDATA") ?: return null
        val f = File(localAppData, "CINOVA\\test-media\\$relative")
        return f.takeIf { it.isFile }
    }

    private fun withEmbeddedPlayer(
        hwdec: String = "auto-safe",
        extraOptions: Map<String, String> = emptyMap(),
        block: (player: MpvEmbeddedPlayer, latestState: AtomicReference<PlaybackState>, latestSnap: AtomicReference<PlaybackSnapshot>, sawPlaying: java.util.concurrent.atomic.AtomicBoolean) -> Unit,
    ) {
        assumeTrue(!GraphicsEnvironment.isHeadless())
        val dll = resolveDll()
        assumeTrue("libmpv-2.dll not found in %LOCALAPPDATA%\\CINOVA\\native\\win-x64", dll != null)

        val canvas = Canvas().apply { background = Color.BLACK }
        val frame = Frame("CINOVA Integration Test").apply {
            setSize(640, 360)
            add(canvas)
            isVisible = true
        }
        try {
            SwingUtilities.invokeAndWait { /* ensure AWT peer is realized */ }
            Thread.sleep(250)
            val player = MpvEmbeddedPlayer(
                canvas = canvas,
                config = MpvConfiguration(libraryPath = dll!!.absolutePath, hwdec = hwdec, extraOptions = extraOptions),
            )
            val stateRef = AtomicReference(PlaybackState.IDLE)
            val sawPlaying = java.util.concurrent.atomic.AtomicBoolean(false)
            val snapRef = AtomicReference(PlaybackSnapshot())
            player.observe { ev ->
                when (ev) {
                    is PlaybackEvent.StateChanged -> {
                        if (ev.state == PlaybackState.PLAYING) sawPlaying.set(true)
                        stateRef.set(ev.state)
                    }
                    is PlaybackEvent.SnapshotChanged -> snapRef.set(ev.snapshot)
                    else -> Unit
                }
            }
            if (!player.initialize()) {
                throw AssertionError("MpvEmbeddedPlayer.initialize() failed")
            }
            try {
                block(player, stateRef, snapRef, sawPlaying)
            } finally {
                player.release()
            }
        } finally {
            SwingUtilities.invokeAndWait { frame.dispose() }
        }
    }

    private fun awaitPlaying(
        stateRef: AtomicReference<PlaybackState>,
        sawPlaying: java.util.concurrent.atomic.AtomicBoolean? = null,
        timeoutMs: Long = 8_000L,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (sawPlaying?.get() == true || stateRef.get() == PlaybackState.PLAYING) return true
            if (stateRef.get() == PlaybackState.ERROR) return false
            Thread.sleep(50)
        }
        return sawPlaying?.get() == true
    }

    @Test
    fun playsMp4MpegTsHlsAndSoftwareFallbackAndSurvivesRepeatedLifecycle() {
        val mp4 = testMedia("sample.mp4")
        val ts = testMedia("sample.ts")
        val hls = testMedia("hls\\index.m3u8")
        assumeTrue("Test media fixtures not generated", mp4 != null && ts != null && hls != null)

        // Repeated init + load + release (3 cycles) + MP4, MPEG-TS, HLS, Software fallback
        withEmbeddedPlayer(hwdec = "auto-safe") { player, stateRef, _, sawPlaying ->
            player.load(mp4!!.absolutePath)
            player.play()
            assert(awaitPlaying(stateRef, sawPlaying)) { "MP4 failed to reach PLAYING, state=${stateRef.get()}" }

            player.pause()
            Thread.sleep(150)
            player.setVolume(45)
            player.play()

            sawPlaying.set(false)
            player.load(ts!!.absolutePath)
            assert(awaitPlaying(stateRef, sawPlaying)) { "MPEG-TS failed to reach PLAYING, state=${stateRef.get()}" }

            sawPlaying.set(false)
            player.load(hls!!.absolutePath)
            assert(awaitPlaying(stateRef, sawPlaying)) { "HLS failed to reach PLAYING, state=${stateRef.get()}" }
        }

        // Software decoding fallback (hwdec = no)
        withEmbeddedPlayer(hwdec = "no") { player, stateRef, snapRef, sawPlaying ->
            player.load(mp4!!.absolutePath)
            player.play()
            assert(awaitPlaying(stateRef, sawPlaying)) { "Software fallback failed to reach PLAYING" }
            Thread.sleep(300)
            val hw = snapRef.get().hardwareDecoder
            assert(hw == null || hw == "no" || hw == "software") { "Expected software decode, got $hw" }
        }

        // Third init/release cycle
        withEmbeddedPlayer(hwdec = "auto-safe") { player, stateRef, _, sawPlaying ->
            player.load(mp4!!.absolutePath)
            assert(awaitPlaying(stateRef, sawPlaying)) { "Third lifecycle cycle failed" }
        }
    }

    @Test
    fun mkvSelectsAudioAndSubtitleTracks() {
        val mkv = testMedia("sample.mkv")
        assumeTrue("sample.mkv fixture not generated", mkv != null)

        withEmbeddedPlayer { player, stateRef, snapRef, sawPlaying ->
            player.load(mkv!!.absolutePath)
            player.play()
            assert(awaitPlaying(stateRef, sawPlaying)) { "MKV failed to reach PLAYING" }
            Thread.sleep(400)
            val tracks = snapRef.get().tracks
            val audioTracks = tracks.filter { it.type == "audio" }
            val subTracks = tracks.filter { it.type == "sub" }
            assert(audioTracks.size >= 2) { "Expected >= 2 audio tracks, got ${audioTracks.size}" }
            assert(subTracks.size >= 2) { "Expected >= 2 subtitle tracks, got ${subTracks.size}" }

            player.selectAudioTrack(audioTracks[1].id)
            player.selectSubtitleTrack(subTracks[1].id)
            Thread.sleep(200)
        }
    }

    @Test
    fun httpStreamSendsCustomUserAgentAndHeaders() {
        val ts = testMedia("sample.ts")
        assumeTrue("sample.ts fixture not generated", ts != null)

        val server = MockWebServer()
        val firstRequest = AtomicReference<RecordedRequest?>()
        val bytes = ts!!.readBytes()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                firstRequest.compareAndSet(null, request)
                return MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "video/mp2t")
                    .body(Buffer().write(bytes))
                    .build()
            }
        }
        server.start()
        try {
            withEmbeddedPlayer(extraOptions = mapOf("http-proxy" to "")) { player, stateRef, _, sawPlaying ->
                player.load(
                    url = server.url("/stream.ts").toString(),
                    headers = mapOf("X-Cinova-Token" to "poc-123"),
                    userAgent = "CINOVA-PoC-UA/4.3",
                )
                player.play()
                assert(awaitPlaying(stateRef, sawPlaying)) { "HTTP stream failed to reach PLAYING, state=${stateRef.get()}" }
            }
            val recorded = firstRequest.get()
            assert(recorded != null) { "Expected HTTP request to MockWebServer" }
            assert(recorded!!.headers["User-Agent"] == "CINOVA-PoC-UA/4.3") {
                "Unexpected User-Agent: ${recorded.headers["User-Agent"]}"
            }
            assert(recorded.headers["X-Cinova-Token"] == "poc-123") {
                "Unexpected X-Cinova-Token: ${recorded.headers["X-Cinova-Token"]}"
            }
        } finally {
            server.close()
        }
    }
}
