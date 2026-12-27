package com.sdmusic.app

import androidx.compose.ui.unit.dp
import com.sdmusic.app.ui.theme.SdWidthClass
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveLayoutTest {

    @Test
    fun widthClasses_matchDefinedBreakpoints() {
        assertEquals(SdWidthClass.NARROW, calculateResponsiveSpec(320.dp, 640.dp).widthClass)
        assertEquals(SdWidthClass.NARROW, calculateResponsiveSpec(359.dp, 640.dp).widthClass)
        assertEquals(SdWidthClass.COMPACT, calculateResponsiveSpec(360.dp, 800.dp).widthClass)
        assertEquals(SdWidthClass.COMPACT, calculateResponsiveSpec(599.dp, 800.dp).widthClass)
        assertEquals(SdWidthClass.MEDIUM, calculateResponsiveSpec(600.dp, 960.dp).widthClass)
        assertEquals(SdWidthClass.MEDIUM, calculateResponsiveSpec(839.dp, 960.dp).widthClass)
        assertEquals(SdWidthClass.EXPANDED, calculateResponsiveSpec(840.dp, 1080.dp).widthClass)
        assertEquals(SdWidthClass.EXPANDED, calculateResponsiveSpec(1440.dp, 900.dp).widthClass)
    }

    @Test
    fun maxWidths_preventExcessiveStretchingOnMediumAndExpandedScreens() {
        val medium = calculateResponsiveSpec(800.dp, 1024.dp)
        assertEquals(780.dp, medium.contentMaxWidth)
        assertEquals(720.dp, medium.detailMaxWidth)
        assertEquals(560.dp, medium.formMaxWidth)
        assertEquals(600.dp, medium.overlayMaxWidth)

        val tablet = calculateResponsiveSpec(1280.dp, 800.dp)
        assertEquals(1080.dp, tablet.contentMaxWidth)
        assertEquals(880.dp, tablet.detailMaxWidth)
        assertEquals(640.dp, tablet.formMaxWidth)
        assertEquals(640.dp, tablet.overlayMaxWidth)

        val ultraWide = calculateResponsiveSpec(1920.dp, 1080.dp)
        assertEquals(1080.dp, ultraWide.contentMaxWidth)
        assertEquals(880.dp, ultraWide.detailMaxWidth)
        assertEquals(640.dp, ultraWide.formMaxWidth)
        assertEquals(640.dp, ultraWide.overlayMaxWidth)

        // Never exceed available container width.
        listOf(320.dp, 360.dp, 412.dp, 600.dp, 720.dp, 840.dp, 1280.dp, 1920.dp).forEach { w ->
            val spec = calculateResponsiveSpec(w, 900.dp)
            assertTrue("contentMaxWidth exceeded $w", spec.contentMaxWidth <= w)
            assertTrue("detailMaxWidth exceeded $w", spec.detailMaxWidth <= w)
            assertTrue("formMaxWidth exceeded $w", spec.formMaxWidth <= w)
            assertTrue("overlayMaxWidth exceeded $w", spec.overlayMaxWidth <= w)
        }
    }

    @Test
    fun proportionalScaling_isMonotonicAndClampedWithoutDistortion() {
        val narrow = calculateResponsiveSpec(320.dp, 720.dp)
        val phone = calculateResponsiveSpec(412.dp, 915.dp)
        val medium = calculateResponsiveSpec(700.dp, 1024.dp)
        val expanded = calculateResponsiveSpec(1440.dp, 1024.dp)

        assertTrue(narrow.scaleFactor >= 0.88f)
        assertEquals(1f, phone.scaleFactor, 0.001f)
        assertTrue(medium.scaleFactor > phone.scaleFactor)
        assertTrue(expanded.scaleFactor <= 1.18f)

        assertTrue(narrow.shelfCardSize <= phone.shelfCardSize)
        assertTrue(phone.shelfCardSize <= medium.shelfCardSize)
        assertTrue(medium.shelfCardSize <= expanded.shelfCardSize)
        assertTrue(expanded.shelfCardSize <= 176.dp)

        assertTrue(narrow.artistCircleSize <= phone.artistCircleSize)
        assertTrue(phone.artistCircleSize <= expanded.artistCircleSize)
        assertTrue(expanded.artistCircleSize <= 104.dp)

        assertTrue(narrow.heroArtSize <= phone.heroArtSize)
        assertTrue(phone.heroArtSize <= expanded.heroArtSize)
        assertTrue(expanded.heroArtSize <= 136.dp)

        assertEquals(12.dp, narrow.proportionalDp(12.dp, 12.dp, 20.dp))
        assertEquals(20.dp, expanded.proportionalDp(19.dp, 12.dp, 20.dp))
    }

    @Test
    fun trackColumnsAndNavRail_adaptAcrossBreakpoints() {
        val portraitPhone = calculateResponsiveSpec(412.dp, 915.dp)
        assertEquals(1, portraitPhone.trackColumns)
        assertTrue(!portraitPhone.useNavigationRail)

        val landscapePhone = calculateResponsiveSpec(560.dp, 360.dp)
        assertEquals(2, landscapePhone.trackColumns)
        assertTrue(landscapePhone.useNavigationRail)

        val foldable = calculateResponsiveSpec(700.dp, 840.dp)
        assertEquals(2, foldable.trackColumns)
        assertTrue(foldable.useNavigationRail)

        val tablet = calculateResponsiveSpec(1024.dp, 768.dp)
        assertEquals(3, tablet.trackColumns)
        assertTrue(tablet.useNavigationRail)
    }
}
