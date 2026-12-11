package com.shintopc.cinova.stream

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FavoriteChannelsTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        FavoriteChannels.resetForTests()
    }

    @Test
    fun togglesPersistsAcrossRestartAndRemovesChannel() {
        val url = "https://stream.example.com/news.m3u8"
        FavoriteChannels.init(context)
        assertFalse(FavoriteChannels.isFavorite(url))

        assertTrue(FavoriteChannels.toggle(context, url))
        assertTrue(FavoriteChannels.isFavorite(url))
        assertEquals(setOf(url), FavoriteChannels.favorites.value)

        // Simulate app restart
        FavoriteChannels.resetForTests()
        FavoriteChannels.init(context)
        assertTrue(FavoriteChannels.isFavorite(url))

        // Remove via toggle
        assertFalse(FavoriteChannels.toggle(context, url))
        assertFalse(FavoriteChannels.isFavorite(url))
        assertTrue(FavoriteChannels.favorites.value.isEmpty())
    }
}
