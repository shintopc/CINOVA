package com.shintopc.cinova.desktop.player

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketHandler
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.awt.Canvas
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/** Opt-in integration tests against a local HTTP server and the real embedded libmpv DLL. */
class MpvLocalHttpIntegrationTest {
    private lateinit var server: MockWebServer
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var frame: Frame? = null
    private var player: MpvEmbeddedPlayer? = null
    private val states = CopyOnWriteArrayList<PlaybackState>()
    private val errors = CopyOnWriteArrayList<PlaybackError>()
    private val snapshots = CopyOnWriteArrayList<PlaybackSnapshot>()
    private val sample = File(System.getProperty("user.dir"), "../CINOVA-Test/sample.mp4").absoluteFile.normalize()

    @Before fun setUp() {
        assumeTrue("Set CINOVA_MPV_INTEGRATION=1 to run native playback integration checks",
            System.getenv("CINOVA_MPV_INTEGRATION") == "1")
        assumeTrue("Native UI tests need a Windows desktop", !GraphicsEnvironment.isHeadless())
        val library = (System.getProperty("mpv.library.path") ?: System.getenv("MPV_LIBRARY_PATH"))
            ?.takeIf { it.isNotBlank() && File(it).isFile }
        assumeTrue("Set -Pmpv.library.path or MPV_LIBRARY_PATH to an external libmpv DLL", library != null)
        System.setProperty("mpv.library.path", requireNotNull(library))
        assumeTrue("Local MP4 fixture is missing", sample.isFile)

        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return when (request.url.encodedPath) {
                    "/redirect" -> MockResponse.Builder().code(302).addHeader("Location", "/auth").build()
                    "/auth" -> if (request.headers["Authorization"] == "Bearer local-test" &&
                        request.headers["X-Fixture-Key"] == "fixture-only" &&
                        request.headers["User-Agent"] == "CINOVA-Local-Qualification/1") media()
                        else MockResponse.Builder().code(403).body("request headers did not match").build()
                    "/plain", "/c" -> media()
                    "/slow" -> MockResponse.Builder()
                        .setHeader("Content-Type", "video/mp4")
                        .throttleBody(32L * 1024L, 250, TimeUnit.MILLISECONDS)
                        .body(Buffer().write(sample.readBytes()))
                        .build()
                    "/403" -> MockResponse.Builder().code(403).body("forbidden").build()
                    "/404" -> MockResponse.Builder().code(404).body("not found").build()
                    "/unsupported" -> MockResponse.Builder().code(200).setHeader("Content-Type", "application/octet-stream").body("not a media container").build()
                    "/timeout" -> MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).body("slow").build()
                    "/disconnect" -> MockResponse.Builder().socketHandler(object : SocketHandler {
                        override fun handle(socket: okio.Socket) { socket.cancel() }
                    }).build()
                    else -> MockResponse.Builder().code(404).body("not found").build()
                }
            }
        }
        server.start()
        val canvasRef = arrayOfNulls<Canvas>(1)
        val windowRef = arrayOfNulls<Frame>(1)
        SwingUtilities.invokeAndWait {
            val canvas = Canvas()
            val window = Frame("CINOVA local IPTV qualification").apply {
                add(canvas)
                setSize(800, 480)
                isVisible = true
            }
            canvasRef[0] = canvas
            windowRef[0] = window
        }
        val canvas = requireNotNull(canvasRef[0])
        frame = requireNotNull(windowRef[0])
        val config = MpvConfiguration(extraOptions = mapOf("network-timeout" to "2"))
        val engine = MpvEmbeddedPlayer(canvas, config)
        player = engine
        engine.observe {
            if (it is PlaybackEvent.StateChanged) states += it.state
            if (it is PlaybackEvent.Error) errors += it.error
            if (it is PlaybackEvent.SnapshotChanged) snapshots += it.snapshot
        }
        assertTrue("libmpv failed to initialize", engine.initialize())
    }

    @After fun tearDown() {
        player?.release()
        frame?.let { window -> SwingUtilities.invokeAndWait { window.dispose() } }
        if (::server.isInitialized) server.close()
    }

    @Test fun followsRedirectAndScopesAuthHeadersAndUserAgentToOneLoad() {
        val engine = requireNotNull(player)
        val base = server.url("/").toString().removeSuffix("/")
        engine.load(PlaybackRequest(
            "$base/redirect",
            mapOf("Authorization" to "Bearer local-test", "X-Fixture-Key" to "fixture-only"),
            "CINOVA-Local-Qualification/1",
        ))
        engine.play()
        val first = server.takeRequest(8, TimeUnit.SECONDS)
        assertNotNull("No request reached local redirect fixture", first)
        assertEquals("/redirect", first!!.url.encodedPath)
        val redirected = server.takeRequest(8, TimeUnit.SECONDS)
        assertNotNull("libmpv did not follow the local redirect", redirected)
        assertEquals("/auth", redirected!!.url.encodedPath)
        assertEquals("Bearer local-test", redirected.headers["Authorization"])
        assertEquals("fixture-only", redirected.headers["X-Fixture-Key"])
        assertEquals("CINOVA-Local-Qualification/1", redirected.headers["User-Agent"])
        assertTrue("libmpv did not enter an active playback state", waitUntil(10_000) {
            engine.state in setOf(PlaybackState.PLAYING, PlaybackState.BUFFERING)
        })

        // A -> B -> C -> A -> B using the same native context.
        val sequence = listOf("/plain", "/c", "/auth", "/plain")
        sequence.forEachIndexed { index, path ->
            val request = when (path) {
                "/auth" -> PlaybackRequest("$base$path", mapOf("Authorization" to "Bearer local-test", "X-Fixture-Key" to "fixture-only"), "CINOVA-Local-Qualification/1")
                "/c" -> PlaybackRequest("$base$path", userAgent = "CINOVA-Channel-C/1")
                else -> PlaybackRequest("$base$path")
            }
            engine.load(request)
            engine.play()
            val channelRequest = server.takeRequest(8, TimeUnit.SECONDS)
            assertNotNull("No request reached switched channel $path", channelRequest)
            assertEquals(path, channelRequest!!.url.encodedPath)
            if (path == "/plain") {
                assertFalse("Authorization leaked from the prior channel", channelRequest.headers["Authorization"] != null)
                assertFalse("Custom User-Agent leaked from the prior channel",
                    channelRequest.headers["User-Agent"] == "CINOVA-Local-Qualification/1" || channelRequest.headers["User-Agent"] == "CINOVA-Channel-C/1")
            }
            if (path == "/c") assertEquals("CINOVA-Channel-C/1", channelRequest.headers["User-Agent"])
            assertTrue("Channel sequence index $index did not start", waitUntil(10_000) {
                engine.state in setOf(PlaybackState.PLAYING, PlaybackState.BUFFERING)
            })
        }

        engine.stop()
        engine.load(PlaybackRequest("$base/plain"))
        engine.play()
        assertNotNull("Playback did not restart after stop", server.takeRequest(8, TimeUnit.SECONDS))
        assertTrue(waitUntil(10_000) { engine.state in setOf(PlaybackState.PLAYING, PlaybackState.BUFFERING) })

        engine.release()
        states.clear()
        assertTrue("Reinitializing a released player did not restart event polling", engine.initialize())
        engine.load(PlaybackRequest("$base/plain"))
        engine.play()
        assertNotNull("Reopened native player did not request media", server.takeRequest(8, TimeUnit.SECONDS))
        assertTrue("Reopened native player did not resume playback", waitUntil(10_000) {
            engine.state in setOf(PlaybackState.PLAYING, PlaybackState.BUFFERING)
        })
    }

    @Test fun surfacesLocalHttpFailuresAndInterruptedConnections() {
        val engine = requireNotNull(player)
        val base = server.url("/").toString().removeSuffix("/")
        listOf("/403", "/404", "/timeout", "/unsupported", "/disconnect").forEach { path ->
            states.clear()
            errors.clear()
            engine.load(PlaybackRequest("$base$path"))
            engine.play()
            assertTrue("$path did not finish in an error state: ${engine.state}",
                waitUntil(10_000) { engine.state == PlaybackState.ERROR })
            val message = errors.lastOrNull()?.message.orEmpty()
            assertTrue("$path did not provide a useful failure message", message.isNotBlank())
            assertFalse("$path error leaked its URL", message.contains("$base"))
            if (path == "/403" || path == "/404") assertTrue("$path status was hidden: $message", message.contains(path.removePrefix("/")))
            if (path == "/timeout") assertTrue("Timeout did not return a safe playback failure: $message",
                message.contains("Playback failed", ignoreCase = true) || message.contains("timed out", ignoreCase = true))
        }
        engine.load(PlaybackRequest("$base/plain"))
        engine.play()
        assertNotNull("Switching to a healthy channel after an error did not request media", server.takeRequest(8, TimeUnit.SECONDS))
        assertTrue("Switching to a healthy channel after an error did not recover", waitUntil(10_000) {
            engine.state in setOf(PlaybackState.PLAYING, PlaybackState.BUFFERING)
        })
        errors.clear()
        engine.load(PlaybackRequest("not-a-valid-stream-url"))
        engine.play()
        assertTrue("Invalid stream URL did not fail cleanly", waitUntil(10_000) { engine.state == PlaybackState.ERROR })
        assertTrue(errors.lastOrNull()?.message?.isNotBlank() == true)
    }

    @Test fun localMp4PlaybackSeekPauseStopRegression() {
        val engine = requireNotNull(player)
        engine.load(PlaybackRequest(sample.absolutePath))
        engine.play()
        assertTrue("Local MP4 did not start", waitUntil(10_000) { engine.state == PlaybackState.PLAYING })
        assertTrue("Local MP4 duration was not reported", waitUntil(5_000) { snapshots.lastOrNull()?.durationMs?.let { it > 0L } == true })
        assertTrue("Local MP4 was not seekable", snapshots.lastOrNull()?.seekable == true)
        engine.pause()
        assertTrue("Pause was not reflected", waitUntil(3_000) { engine.state == PlaybackState.PAUSED })
        engine.play()
        engine.seek(5_000)
        assertTrue("Seek position did not advance", waitUntil(5_000) { (snapshots.lastOrNull()?.positionMs ?: 0L) >= 4_000L })
        engine.stop()
        assertTrue("Stop was not reflected", waitUntil(3_000) { engine.state == PlaybackState.STOPPED })
    }

    @Test fun slowHttpMediaEntersBufferingAndRecoversAfterChannelSwitch() {
        val engine = requireNotNull(player)
        val base = server.url("/").toString().removeSuffix("/")
        states.clear()
        snapshots.clear()
        engine.load(PlaybackRequest("$base/slow"))
        engine.play()
        assertTrue("Slow HTTP media did not start", waitUntil(20_000) {
            engine.state in setOf(PlaybackState.PLAYING, PlaybackState.BUFFERING)
        })
        val slowRequest = server.takeRequest(8, TimeUnit.SECONDS)
        assertNotNull("Slow fixture did not receive a request", slowRequest)
        assertEquals("/slow", slowRequest!!.url.encodedPath)
        assertTrue("Throttled media did not produce an observed buffering state", waitUntil(30_000) {
            states.contains(PlaybackState.BUFFERING) || snapshots.any { it.buffering }
        })

        engine.load(PlaybackRequest("$base/plain"))
        engine.play()
        val recoveredRequest = server.takeRequest(8, TimeUnit.SECONDS)
        assertNotNull("The player did not request the healthy channel after slow delivery", recoveredRequest)
        assertEquals("/plain", recoveredRequest!!.url.encodedPath)
        assertTrue("Player did not recover after switching away from the slow stream", waitUntil(10_000) {
            engine.state in setOf(PlaybackState.PLAYING, PlaybackState.BUFFERING)
        })
    }

    private fun media() = MockResponse.Builder()
        .setHeader("Content-Type", "video/mp4")
        .body(Buffer().write(sample.readBytes()))
        .build()

    private fun waitUntil(timeoutMs: Long, predicate: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (predicate()) return true
            Thread.sleep(50)
        }
        return predicate()
    }
}
