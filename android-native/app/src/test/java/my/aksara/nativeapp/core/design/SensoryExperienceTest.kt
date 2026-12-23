package my.aksara.nativeapp.core.design

import my.aksara.nativeapp.feature.chat.LiveWallpaperShaders
import my.aksara.nativeapp.feature.chat.centerCropScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SensoryExperienceTest {
    @Test fun tiltStartsCentredAndStaysBounded() {
        val filter = TiltFilter()
        filter.update(0.4f, -0.2f)
        assertEquals(0f, filter.x, 0f); assertEquals(0f, filter.y, 0f)
        repeat(200) { filter.update(2.0f, 2.0f) }
        assertTrue(filter.x in -1f..1f && filter.y in -1f..1f)
    }

    @Test fun tiltRecentresWhileThePhoneIsHeldStill() {
        val filter = TiltFilter()
        filter.update(0f, 0f)
        repeat(40) { filter.update(0.2f, 0.2f) }
        val moved = filter.x
        assertTrue(moved > .3f)
        repeat(3000) { filter.update(0.2f, 0.2f) }
        assertTrue("parallax must not drift away when the pose is held", filter.x < .05f)
    }

    @Test fun tiltIgnoresTremorBelowTheDeadZone() {
        val filter = TiltFilter()
        filter.update(0f, 0f)
        assertFalse(filter.update(0.0005f, 0.0005f))
        assertFalse(filter.update(Float.NaN, 0f))
    }

    @Test fun soundIsSuppressedBySilentModeCallsCaptureAndRepetition() {
        val ok = AksaraSoundPolicy.allowed(true, true, false, false, 1000, 0, 0)
        assertTrue(ok)
        assertFalse(AksaraSoundPolicy.allowed(false, true, false, false, 1000, 0, 0))
        assertFalse(AksaraSoundPolicy.allowed(true, false, false, false, 1000, 0, 0))
        assertFalse(AksaraSoundPolicy.allowed(true, true, true, false, 1000, 0, 0))
        assertFalse("never during dictation, notes or recognition", AksaraSoundPolicy.allowed(true, true, false, true, 1000, 0, 0))
        assertFalse(AksaraSoundPolicy.allowed(true, true, false, false, 1000, 1000 - AksaraSoundPolicy.SAME_SOUND_GAP_MS + 1, 0))
        assertFalse(AksaraSoundPolicy.allowed(true, true, false, false, 1000, 0, 1000 - AksaraSoundPolicy.ANY_SOUND_GAP_MS + 1))
    }

    @Test fun videoWallpaperAcceptsUpTo1080By1920InEitherOrientation() {
        assertEquals(1080 to 1920, VideoWallpaperImport.displaySize(1080, 1920, 0))
        assertEquals(1080 to 1920, VideoWallpaperImport.displaySize(1920, 1080, 90))
        assertEquals(1920 to 1080, VideoWallpaperImport.displaySize(1920, 1080, 0))
        assertNull(VideoWallpaperImport.displaySize(2160, 3840, 0))
        assertNull(VideoWallpaperImport.displaySize(1440, 1920, 0))
        assertNull(VideoWallpaperImport.displaySize(0, 0, 0))
    }

    @Test fun centreCropPreservesAspectRatio() {
        val (sx, sy) = centerCropScale(1080f, 2400f, 1080f, 1920f)
        // A 9:16 video on a 9:20 screen fills the height and crops the sides: 0.5625 / 0.45 = 1.25.
        assertEquals(1.25f, sx, 1e-4f)
        assertEquals(1f, sy, 0f)
        assertTrue(sx > 1f)
        assertEquals(1f to 1f, centerCropScale(0f, 0f, 1f, 1f))
    }

    @Test fun liveWallpapersFallBackToPackagedArtwork() {
        assertEquals("the_art_of_returning", liveWallpaperBase("live:the_art_of_returning"))
        assertEquals("veil_of_clouds", liveWallpaperBase("veil_of_clouds"))
        val missing = File("/nonexistent/aksara")
        assertTrue(wallpaperSupported("veil_of_clouds", missing, missing))
        assertFalse("an imported video that no longer exists is never selected", wallpaperSupported("video", missing, missing))
        assertFalse(wallpaperSupported("custom", missing, missing))
    }

    @Test fun onlyTheArtOfReturningIsLive() {
        assertEquals(listOf("live:the_art_of_returning"), liveWallpaperIds)
    }

    @Test fun retiredLiveWallpaperPreferencesBecomeTheirStaticArtwork() {
        assertEquals("veil_of_clouds", migratedWallpaperId("live:veil_of_clouds"))
        assertEquals("behind_the_rose_wall", migratedWallpaperId("live:behind_the_rose_wall"))
        assertEquals("moonlight_farewell", migratedWallpaperId("live:midnight_rain"))
        for (procedural in listOf("live:deep_into_space", "live:after_the_sunset", "live:the_last_train_home"))
            assertEquals(procedural, "the_art_of_returning", migratedWallpaperId(procedural))
        // Retained selections, static artwork and imports are untouched; a missing preference stays missing.
        for (kept in listOf("live:the_art_of_returning", "veil_of_clouds", "behind_the_rose_wall", "custom", "video"))
            assertEquals(kept, migratedWallpaperId(kept))
        assertNull(migratedWallpaperId(null))
        val missing = File("/nonexistent/aksara")
        for (retired in listOf("live:veil_of_clouds", "live:behind_the_rose_wall", "live:midnight_rain", "live:deep_into_space"))
            assertTrue(retired, wallpaperSupported(migratedWallpaperId(retired)!!, missing, missing))
        assertFalse("a retired id is never offered as is", wallpaperSupported("live:midnight_rain", missing, missing))
    }

    @Test fun aSavedQuietBetweenTidesBecomesTheArtOfReturningInTheSameForm() {
        assertEquals("the_art_of_returning", migratedWallpaperId("the_quiet_between_tides"))
        assertEquals("live:the_art_of_returning", migratedWallpaperId("live:the_quiet_between_tides"))
        assertFalse("the_quiet_between_tides" in builtInWallpaperIds)
        assertEquals("the_art_of_returning", AksaraAppearance().wallpaper)
        assertEquals("the_art_of_returning", builtInWallpaperIds.first())
    }

    @Test fun liveWaterFollowsTheThreeWaterLinesOfTheArtwork() {
        val lines = listOf(LiveWallpaperShaders.breaker, LiveWallpaperShaders.shallows, LiveWallpaperShaders.wash)
        val map = LiveWallpaperShaders.shoreline()
        for ((channel, line) in lines.withIndex()) {
            assertEquals(map.size, line.size)
            for (i in line.indices) {
                // What the shader reads back is within a quarter of an artwork pixel of the traced line.
                val value = (map[i] shr (16 - 8 * channel)) and 0xFF
                val read = LiveWallpaperShaders.mapStart[channel] + value / 255f * LiveWallpaperShaders.mapSpan[channel]
                assertEquals(line[i].toFloat(), read, .25f)
            }
        }
        // The lines never meet, even at the extremes of their travel, so the water between them never folds.
        for (i in map.indices) {
            assertTrue(lines[0][i] + 22 < lines[1][i] - 8)
            assertTrue(lines[1][i] + 24 < lines[2][i])
            assertTrue(lines[2][i] + 56 < LiveWallpaperShaders.ART_HEIGHT)
        }
    }

    @Test fun soundAndHapticsDefaultOn() {
        val defaults = AksaraAppearance()
        assertTrue(defaults.soundEffects)
        assertTrue(defaults.hapticFeedback)
    }

    @Test fun bothVisualEffectsDefaultOn() {
        val defaults = AksaraAppearance()
        assertTrue(defaults.liquidTouch)
        assertTrue(defaults.gravityChat)
    }
}
