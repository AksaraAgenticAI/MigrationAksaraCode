package my.aksara.nativeapp

import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.feature.chat.SettingsCategoryIcons
import org.junit.Assert.*
import org.junit.Test

/** Regression for missing Chat & Lampiran artwork and duplicate category symbols. */
class SettingsIconContractTest {
    @Test fun advancedCatalogueIconsAreDistinctAndKnown(){
        val registry=my.aksara.nativeapp.feature.chat.AksaraTechRegistry
        val icons=registry.moduleIcons
        assertEquals(registry.modules.map{it.id}.toSet(),icons.keys)
        assertEquals(icons.size,icons.values.toSet().size)
        assertTrue(icons.values.all{isKnownAksaraIcon(it)})
        val root=registry.groups.map{it.second}+"research"
        assertEquals(root.size,root.toSet().size)
        assertTrue(root.all{isKnownAksaraIcon(it)})
    }
    @Test fun consolidatedRoutesPreserveTechnicalReferences(){
        val registry=my.aksara.nativeapp.feature.chat.AksaraTechRegistry
        val pages=registry.groups.flatMap{registry.presentationModules(it.first)}
        val ids=pages.map{it.id}
        assertEquals(ids.size,ids.toSet().size)
        assertFalse(ids.contains("chat"))
        assertFalse(ids.contains("network"))
        assertTrue(ids.containsAll(listOf("context","router","metrics","research","explorer","media")))
        assertEquals(registry.modules.flatMap{it.sources}.toSet(),pages.flatMap{it.sources}.toSet())
    }
    @Test fun hubOnlyContainsUserFacingApplications(){
        val routes=my.aksara.nativeapp.feature.chat.AksaraHubDestinations.map{it.route}
        assertEquals(listOf("external-home","browser","literary-notice","studio","game-hub"),routes)
    }
    @Test fun everySettingsCategoryHasADistinctDrawableIcon() {
        assertEquals(4, SettingsCategoryIcons.size)
        assertEquals(4, SettingsCategoryIcons.values.toSet().size)
        assertFalse(SettingsCategoryIcons.containsKey("Kecerdasan & Model"))
        SettingsCategoryIcons.forEach { (category, icon) ->
            assertTrue("Unknown icon for $category: $icon", isKnownAksaraIcon(icon))
        }
        assertEquals("chat", SettingsCategoryIcons["Chat & Lampiran"])
        assertFalse("Diagnostics is owned by Advanced Settings", SettingsCategoryIcons.containsKey("Sistem & Diagnostik"))
        assertTrue(isKnownAksaraIcon("settings"))
        assertTrue(isKnownAksaraIcon("home"))
        listOf("image","video","file-text","audio").forEach { icon ->
            assertTrue("Missing attachment icon $icon",isKnownAksaraIcon(icon))
        }
    }
}
