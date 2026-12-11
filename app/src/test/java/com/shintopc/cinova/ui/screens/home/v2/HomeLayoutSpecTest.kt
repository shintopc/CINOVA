package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutSpecTest {

    @Test
    fun windowSizeClass_matchesExpectedBreakpoints() {
        assertEquals(HomeWindowSizeClass.COMPACT, HomeLayoutSpec.windowSizeClass(360.dp))
        assertEquals(HomeWindowSizeClass.COMPACT, HomeLayoutSpec.windowSizeClass(599.dp))
        assertEquals(HomeWindowSizeClass.MEDIUM, HomeLayoutSpec.windowSizeClass(600.dp))
        assertEquals(HomeWindowSizeClass.MEDIUM, HomeLayoutSpec.windowSizeClass(839.dp))
        assertEquals(HomeWindowSizeClass.EXPANDED, HomeLayoutSpec.windowSizeClass(840.dp))
        assertEquals(HomeWindowSizeClass.EXPANDED, HomeLayoutSpec.windowSizeClass(1199.dp))
        assertEquals(HomeWindowSizeClass.LARGE, HomeLayoutSpec.windowSizeClass(1200.dp))
    }

    @Test
    fun largeWindowWithoutTvMode_staysTabletNotTv() {
        val spec = HomeLayoutSpec.from(maxWidth = 1280.dp, maxHeight = 800.dp, isTv = false)
        assertFalse(spec.isTv)
        assertEquals(HomeDeviceCategory.TABLET, spec.deviceCategory)
        assertEquals(HomeWindowSizeClass.LARGE, spec.sizeClass)
        assertEquals(8, spec.spaceColumns)
        assertEquals(6, spec.randomColumns)
    }

    @Test
    fun tvMode_usesTvDeviceCategoryRegardlessOfWidth() {
        val spec = HomeLayoutSpec.from(maxWidth = 960.dp, maxHeight = 540.dp, isTv = true)
        assertTrue(spec.isTv)
        assertEquals(HomeDeviceCategory.TV, spec.deviceCategory)
        assertEquals(32.dp, spec.horizontalGutter)
    }

    @Test
    fun compactPhone_usesMobileCategoryAndCompactHeightAdaptation() {
        val portrait = HomeLayoutSpec.from(maxWidth = 411.dp, maxHeight = 891.dp, isTv = false)
        val landscape = HomeLayoutSpec.from(maxWidth = 891.dp, maxHeight = 411.dp, isTv = false)
        assertEquals(HomeDeviceCategory.MOBILE, portrait.deviceCategory)
        assertFalse(portrait.isCompactHeight)
        assertTrue(landscape.isCompactHeight)
        assertEquals(4, portrait.spaceColumns)
        assertEquals(3, portrait.randomColumns)
    }
}
