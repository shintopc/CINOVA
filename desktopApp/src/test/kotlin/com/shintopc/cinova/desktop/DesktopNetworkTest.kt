package com.shintopc.cinova.desktop

import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.network.NetworkConfiguration
import com.shintopc.cinova.network.NetworkResult
import com.shintopc.cinova.storage.AppPaths
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopNetworkTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `desktop network initializes and performs HTTP GET`() = runBlocking {
        val data = File(temp.root, "CINOVA")
        DesktopStorage.init(AppPaths(data, File(data, "cache")))
        DesktopNetwork.init(NetworkConfiguration(connectTimeoutMs = 2000L, readTimeoutMs = 2000L))

        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(200).body("desktop-ok").build())
            val res = DesktopNetwork.client.getText(server.url("/ping").toString())
            assertTrue(res is NetworkResult.Success)
            assertEquals("desktop-ok", (res as NetworkResult.Success).value)
        }
    }
}
