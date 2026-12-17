package my.aksara.nativeapp.core.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaraExperiencePolicyTest {
    @Test fun mascotVisibilityRestoresAllChoicesAndDefaultsVisible() {
        listOf(null,"","unknown","off").forEach {
            assertEquals(SaraMascotVisibility.VISIBLE,SaraMascotVisibility.restore(it))
        }
        SaraMascotVisibility.entries.forEach {
            assertEquals(it,SaraMascotVisibility.restore(it.persistedValue))
        }
        assertEquals(SaraMascotVisibility.VISIBLE,AksaraAppearance().saraMascotVisibility)
    }

    @Test fun unknownPreferenceRestoresAksara() {
        listOf(null, "", "unknown", "pink").forEach {
            assertEquals(AksaraExperience.AKSARA, AksaraExperience.restore(it))
        }
        AksaraExperience.entries.forEach {
            assertEquals(it, AksaraExperience.restore(it.persistedValue))
        }
    }

    @Test fun fixedPalettePreservesApprovedValues() {
        val dark=SaraExperiencePalette.forTheme("dark")
        val light=SaraExperiencePalette.forTheme("light")
        assertEquals(listOf(0xFFEFA8C8,0xFFDF8EB5,0xFF382630,0xFF644052,0xFF241A22),
            listOf(dark.primary,dark.accent,dark.surface,dark.bubble,dark.background))
        assertEquals(listOf(0xFFA84C78,0xFFC66D98,0xFFFFF0F6,0xFFF5D5E5,0xFFFFF8FB),
            listOf(light.primary,light.accent,light.surface,light.bubble,light.background))
        val wallpaper=SaraExperiencePalette.forTheme("default")
        assertTrue(wallpaper.optical ushr 24 in 1L..254L)
        assertEquals(dark.primary,wallpaper.primary)
    }

    @Test fun phasesCoverEveryLocalHour() {
        val expected=listOf("early_hours" to 5,"morning" to 7,"afternoon" to 3,"evening" to 4,"night" to 5)
            .flatMap { (id,count) -> List(count){id} }
        assertEquals(expected,(0..23).map{SaraDayPhase.atHour(it).id})
    }
}
