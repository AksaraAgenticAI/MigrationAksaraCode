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

    @Test fun tiltTakesOverWhereTheSceneIsWithoutAJump() {
        val filter = TiltFilter()
        filter.reset(.5f, -.4f)
        filter.update(0.4f, -0.2f)
        assertTrue(filter.x in .4f..<.5f && filter.y > -.4f && filter.y < -.3f)
        repeat(200) { filter.update(0.4f, -0.2f) }
        assertTrue(kotlin.math.abs(filter.x) < .06f)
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

    @Test fun interactionSoundNeverReplaysAStaleTap() {
        assertTrue(AksaraSoundPolicy.timely(1000,1000))
        assertTrue(AksaraSoundPolicy.timely(1000,1000+AksaraSoundPolicy.MAX_LATENCY_MS))
        assertFalse(AksaraSoundPolicy.timely(1000,1001+AksaraSoundPolicy.MAX_LATENCY_MS))
        assertFalse(AksaraSoundPolicy.timely(1000,999))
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

    @Test fun everyWallpaperHasAStillAndALiveVersion() {
        assertEquals(setOf("the_letter_beneath_the_water", "where_fireflies_gather", "a_parliament_of_kittens", "rose_in_the_mist"), builtInWallpaperIds)
        assertEquals(builtInWallpaperIds.map { "live:$it" }, liveWallpaperIds)
        for (id in liveWallpaperIds) assertTrue(id, LiveWallpaperShaders.source(id).isNotEmpty() && liveWallpaperBase(id) in builtInWallpaperIds)
        val missing = File("/nonexistent/aksara")
        assertTrue(wallpaperSupported("rose_in_the_mist", missing, missing))
        assertFalse("an imported video that no longer exists is never selected", wallpaperSupported("video", missing, missing))
        assertFalse(wallpaperSupported("custom", missing, missing))
        assertEquals("the betta is the default on the JVM without shaders", "the_letter_beneath_the_water", AksaraAppearance().wallpaper)
    }

    @Test fun aRemovedWallpaperBecomesTheKittensStillOrLiveAsItWas() {
        for (gone in listOf("ocean", "the_art_of_returning", "the_quiet_between_tides", "veil_of_clouds", "behind_the_rose_wall", "moonlight_farewell",
            "nostalgic_horizon", "the_apothecarys_rose", "the_creation_of_cat")) assertEquals(gone, "a_parliament_of_kittens", migratedWallpaperId(gone))
        for (gone in listOf("live:the_art_of_returning", "live:midnight_rain", "live:deep_into_space", "live:the_last_train_home"))
            assertEquals(gone, "live:a_parliament_of_kittens", migratedWallpaperId(gone))
        // Present selections and imports are untouched; a missing preference stays missing.
        for (kept in liveWallpaperIds + builtInWallpaperIds + listOf("custom", "video")) assertEquals(kept, migratedWallpaperId(kept))
        assertNull(migratedWallpaperId(null))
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
