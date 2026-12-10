package com.shintopc.cinova.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

class OkHttpClientProviderTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `get request with custom headers and response parsing`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("X-Server", "CINOVA-Test")
                .body("""{"ok":true}""")
                .build(),
        )
        val client = OkHttpClientProvider()
        val res = client.execute(
            HttpRequest.get(
                url = server.url("/api/info").toString(),
                headers = mapOf("X-Client" to "Windows"),
            ),
        )
        assertTrue(res is NetworkResult.Success)
        val response = (res as NetworkResult.Success).value
        assertEquals(200, response.code)
        assertEquals("""{"ok":true}""", response.bodyText())
        assertEquals("CINOVA-Test", response.header("x-server"))

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("Windows", recorded.headers["X-Client"])
    }

    @Test
    fun `post request sends body and content type`() = runTest {
        server.enqueue(MockResponse.Builder().code(201).body("created").build())
        val client = OkHttpClientProvider()
        val res = client.execute(
            HttpRequest.postText(
                url = server.url("/api/items").toString(),
                body = """{"name":"Solaris"}""",
            ),
        )
        val response = (res as NetworkResult.Success).value
        assertEquals(201, response.code)
        assertEquals("created", response.bodyText())

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertTrue(recorded.headers["Content-Type"]!!.contains("application/json"))
        assertEquals("""{"name":"Solaris"}""", recorded.body?.utf8())
    }

    @Test
    fun `cookies persist across redirects and merge with caller cookies`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "/final")
                .addHeader("Set-Cookie", "sid=abc123; Path=/")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body("done").build())

        val client = OkHttpClientProvider()
        val res = client.execute(
            HttpRequest.get(
                url = server.url("/start").toString(),
                headers = mapOf("Cookie" to "theme=dark"),
            ),
        )
        assertEquals("done", (res as NetworkResult.Success).value.bodyText())

        server.takeRequest()
        val second = server.takeRequest()
        val cookieHeader = second.headers["Cookie"].orEmpty()
        assertTrue(cookieHeader.contains("theme=dark"))
        assertTrue(cookieHeader.contains("sid=abc123"))

        client.clearCookies()
        server.enqueue(MockResponse.Builder().code(200).body("clean").build())
        client.execute(HttpRequest.get(server.url("/after-clear").toString()))
        val third = server.takeRequest()
        assertEquals(null, third.headers["Cookie"])
    }

    @Test
    fun `redirect override can disable following redirects`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "/next")
                .build(),
        )
        val client = OkHttpClientProvider()
        val res = client.execute(
            HttpRequest(
                url = server.url("/redirect").toString(),
                followRedirects = false,
            ),
        )
        assertEquals(302, (res as NetworkResult.Success).value.code)
    }

    @Test
    fun `getText maps non 2xx to NetworkError HttpError`() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("missing").build())
        val client = OkHttpClientProvider()
        val res = client.getText(server.url("/missing").toString())
        assertTrue(res is NetworkResult.Failure)
        val err = (res as NetworkResult.Failure).error
        assertTrue(err is NetworkError.HttpError)
        assertEquals(404, (err as NetworkError.HttpError).code)
        assertEquals("missing", err.responseBody)
    }

    @Test
    fun `connection failure returns NetworkError ConnectionFailure`() = runTest {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val client = OkHttpClientProvider(
            NetworkConfiguration(connectTimeoutMs = 1000L, readTimeoutMs = 1000L, retryOnConnectionFailure = false),
        )
        val res = client.execute(HttpRequest.get("http://127.0.0.1:$unusedPort/down"))
        assertTrue(res is NetworkResult.Failure)
        assertTrue((res as NetworkResult.Failure).error is NetworkError.ConnectionFailure)
    }

    @Test
    fun `slow response returns NetworkError Timeout`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .headersDelay(600, TimeUnit.MILLISECONDS)
                .body("too-late")
                .build(),
        )
        val client = OkHttpClientProvider(
            NetworkConfiguration(connectTimeoutMs = 500L, readTimeoutMs = 150L),
        )
        val res = client.execute(HttpRequest.get(server.url("/slow").toString()))
        assertTrue(res is NetworkResult.Failure)
        assertTrue((res as NetworkResult.Failure).error is NetworkError.Timeout)
    }

    @Test
    fun `coroutine cancellation aborts in-flight request`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .headersDelay(2000, TimeUnit.MILLISECONDS)
                .body("late")
                .build(),
        )
        val client = OkHttpClientProvider()
        var cancelled = false
        val job = launch {
            try {
                client.execute(HttpRequest.get(server.url("/cancel").toString()))
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        delay(50)
        job.cancel()
        job.join()
        assertTrue(cancelled)
    }

    @Test
    fun `http proxy configuration routes traffic through configured proxy`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("via-proxy").build())
        val client = OkHttpClientProvider(
            NetworkConfiguration(
                proxy = ProxyConfiguration(
                    type = ProxyType.HTTP,
                    host = server.hostName,
                    port = server.port,
                ),
            ),
        )
        val res = client.getText("http://example.invalid/proxy-test")
        assertTrue(res is NetworkResult.Success)
        assertEquals("via-proxy", (res as NetworkResult.Success).value)
    }

    @Test
    fun `concurrent requests complete reliably`() = runTest {
        repeat(16) { i ->
            server.enqueue(MockResponse.Builder().code(200).body("item-$i").build())
        }
        val client = OkHttpClientProvider()
        val results = (0 until 16).map { i ->
            async { client.getText(server.url("/c/$i").toString()) }
        }.awaitAll()

        assertTrue(results.all { it is NetworkResult.Success })
        assertEquals(16, results.map { (it as NetworkResult.Success).value }.toSet().size)
    }
}
