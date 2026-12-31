package my.aksara.nativeapp.core.design

import my.aksara.nativeapp.feature.chat.LiveWallpaperShaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SensoryExperienceTest {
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

    @Test fun systemWallpapersHaveStaticArtAndNoInAppLiveRoute() {
        assertEquals(setOf("the_stillness_of_ivory","when_the_rain_remembers", "a_parliament_of_kittens", "rose_in_the_mist"), builtInWallpaperIds)
        assertEquals(listOf("live:a_parliament_of_kittens","live:rose_in_the_mist"), liveWallpaperIds)
        for (id in liveWallpaperIds) assertTrue(id, LiveWallpaperShaders.source(id).isNotEmpty() && liveWallpaperBase(id) in builtInWallpaperIds)
        val missing = File("/nonexistent/aksara")
        assertTrue(wallpaperSupported("rose_in_the_mist", missing))
        assertFalse("an imported video that no longer exists is never selected", wallpaperSupported("video", missing))
        assertFalse(wallpaperSupported("custom", missing))
        for(id in liveWallpaperIds) assertFalse(wallpaperSupported(id,missing))
        assertEquals("Ivory is the static default on every API", "the_stillness_of_ivory", AksaraAppearance().wallpaper)
    }

    @Test fun aLegacyLiveWallpaperBecomesStaticArtwork() {
        for (gone in listOf("ocean", "the_art_of_returning", "the_quiet_between_tides", "veil_of_clouds", "behind_the_rose_wall", "moonlight_farewell",
            "nostalgic_horizon", "the_apothecarys_rose", "the_creation_of_cat")) assertEquals(gone, "the_stillness_of_ivory", migratedWallpaperId(gone))
        for (gone in listOf("live:the_art_of_returning", "live:midnight_rain", "live:deep_into_space", "live:the_last_train_home"))
            assertEquals(gone, "the_stillness_of_ivory", migratedWallpaperId(gone))
        // Present selections and imports are untouched; a missing preference stays missing.
        for (id in liveWallpaperIds + listOf("live:when_the_rain_remembers")) assertEquals(liveWallpaperBase(id),migratedWallpaperId(id))
        for (kept in builtInWallpaperIds + listOf("custom")) assertEquals(kept, migratedWallpaperId(kept))
        assertEquals("the_stillness_of_ivory",migratedWallpaperId("video"))
        assertNull(migratedWallpaperId(null))
    }

    @Test fun lightIsInitialAndResetThemeWithoutOverridingStoredChoice() {
        assertEquals("light", AksaraAppearance().theme)
        assertEquals("light", resolvedAppearanceTheme(null))
        assertEquals("light", resolvedAppearanceTheme("invalid"))
        for(theme in listOf("default","light","dark")) assertEquals(theme,resolvedAppearanceTheme(theme))
        assertEquals(androidx.compose.ui.graphics.Color.White, automaticAppearanceForeground("dark",.76f))
        assertEquals(androidx.compose.ui.graphics.Color.Black, automaticAppearanceForeground("default",.76f))
    }

    @Test fun soundAndHapticsDefaultOn() {
        val defaults = AksaraAppearance()
        assertTrue(defaults.soundEffects)
        assertTrue(defaults.hapticFeedback)
    }


}
