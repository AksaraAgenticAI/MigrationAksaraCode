package my.aksara.nativeapp

import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.core.design.AksaraAppearance
import my.aksara.nativeapp.core.design.HumanisticArtwork
import my.aksara.nativeapp.core.design.AksaraVectorIcons
import my.aksara.nativeapp.core.design.restoreAppearanceInk
import org.junit.Assert.*
import org.junit.Test

/** Regression for missing Chat & Lampiran artwork and duplicate category symbols. */
class SettingsIconContractTest {
    @Test fun everyOrdinaryAssetAndAliasHasNonEmptyVectorGeometry() {
        val ordinary=HumanisticArtwork.assets.keys.filterNot { HumanisticArtwork.usesAuthoredColor(it,true) }
        assertTrue(ordinary.isNotEmpty())
        ordinary.forEach { id ->
            assertTrue("Missing vector: "+id,AksaraVectorIcons.hasGlyph(id))
        }
        HumanisticArtwork.iconAssets.keys.forEach { id ->
            assertTrue("Unknown alias: "+id,isKnownAksaraIcon(id))
        }
        assertFalse(isKnownAksaraIcon("unregistered-icon"))
        assertTrue(AksaraVectorIcons.pathData("unregistered-icon").isNotEmpty())
        assertEquals(AksaraVectorIcons.paths.getValue("help"),AksaraVectorIcons.pathData("unregistered-icon"))
        for(id in listOf("chatgpt","github","ubuntu","opencode","btc","eth","sol","connector-notion","connector-sentry","nararouter")){
            assertTrue("Navigation vector missing: "+id,AksaraVectorIcons.hasGlyph(AksaraVectorIcons.assetId(id)))
            assertFalse(AksaraVectorIcons.preserveIdentity(id,navigationInk=true))
            assertTrue(AksaraVectorIcons.preserveIdentity(id))
        }
        for(id in listOf("history","volume","audio-play","audio-pause","audio-confirm","stop"))assertTrue("Missing audio icon: "+id,isKnownAksaraIcon(id))
        assertNotEquals(AksaraVectorIcons.pathData("history"),AksaraVectorIcons.pathData("help"))
        assertNotEquals(AksaraVectorIcons.pathData("edit"),AksaraVectorIcons.pathData("pencil"))
        assertNotEquals(AksaraVectorIcons.pathData("repo-branch"),AksaraVectorIcons.pathData("git-branch"))
    }
    @Test fun everyOfferedAdaptiveAndByokProviderHasTintableNavigationArtwork(){
        val ids=my.aksara.nativeapp.feature.chat.ProviderConnectionStatus.expected+
            my.aksara.nativeapp.core.network.PersonalProviderCatalog.providers.map{it.id}
        ids.forEach{id->
            val asset=checkNotNull(my.aksara.nativeapp.feature.chat.humanisticProviderArtwork[id])
            assertTrue("Missing navigation glyph: "+id,AksaraVectorIcons.hasGlyph(asset))
            assertFalse("Provider bypasses global icon ink: "+id,AksaraVectorIcons.preserveIdentity(asset,directAsset=true,navigationInk=true))
        }
    }
    /** Owner decision 2026-12-22: the thirteen Adaptive providers show their official geometry, in the shared ink. */
    @Test fun adaptiveProvidersUseTheirOwnMarkInTheSharedInk(){
        for(id in my.aksara.nativeapp.feature.chat.ProviderConnectionStatus.expected){
            val asset=my.aksara.nativeapp.feature.chat.humanisticProviderArtwork.getValue(id)
            assertTrue(id,AksaraVectorIcons.drawables.containsKey(asset));assertFalse("A drawn stand-in would win: "+id,AksaraVectorIcons.paths.containsKey(asset))
            assertTrue(id,AksaraVectorIcons.uniqueGlyph(asset))
            assertFalse(id,AksaraVectorIcons.preserveIdentity(asset,directAsset=true,navigationInk=true))
        }
    }
    /** SVG allows "a5 5 0 110 10"; Android reads 110 as one number and silently draws a different shape. */
    @Test fun everyArcFlagIsSeparateSoAndroidDrawsTheOriginalShape(){
        val number=Regex("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?")
        fun check(name:String,path:String)=Regex("[aA]([^a-zA-Z]*)").findAll(path).forEach{arc->
            val n=number.findAll(arc.groupValues[1]).map{it.value}.toList()
            assertEquals("$name: ${arc.value}",0,n.size%7)
            n.chunked(7).forEach{assertTrue("$name: ${arc.value}",it[3] in setOf("0","1")&&it[4] in setOf("0","1"))}
        }
        val files=java.io.File("src/main/res").walk().filter{it.extension=="xml"&&it.parentFile.name.startsWith("drawable")}.toList()
        assertTrue(files.any{it.name=="ic_provider_openrouter.xml"})
        files.forEach{file->Regex("android:pathData=\"([^\"]+)\"").findAll(file.readText()).forEach{check(file.name,it.groupValues[1])}}
        AksaraVectorIcons.paths.forEach{(name,paths)->paths.forEach{check(name,it)}}
    }

    @Test fun ivoryDefaultMigratesLegacyDefaultAndPreservesExplicitSwatches() {
        assertEquals("000000",AksaraAppearance().iconHex)
        assertEquals("000000",AksaraAppearance().accentHex)
        assertFalse(AksaraAppearance().customIconInk)
        assertFalse(AksaraAppearance().customFontInk)
        assertEquals("000000" to false,restoreAppearanceInk("F4F7FB",false,false))
        assertEquals("EA8895" to true,restoreAppearanceInk("EA8895",true,false))
        assertEquals("F4F7FB" to true,restoreAppearanceInk("F4F7FB",true,true))
        assertEquals("79B9EF" to true,restoreAppearanceInk("79B9EF",true,true))
    }

    @Test fun ordinaryIllustrationsFollowSwatchesButIdentityMarksDoNot() {
        for(id in listOf("customize","chat-module","privacy","adaptive_ai","dashboard","menu","search","grid","settings","attachment-plus","mic","person-outline","aksara-book-mark","novel","on-device-llm","thinking-mode")) {
            assertTrue("Missing icon $id",isKnownAksaraIcon(id))
            assertFalse("Ordinary icon exempted: $id",HumanisticArtwork.usesAuthoredColor(id))
        }
        for(id in listOf("camera","photos","documents","skills","tutorial-chat","tutorial-privacy")) {
            assertNotNull(HumanisticArtwork.asset(id))
            assertFalse(HumanisticArtwork.usesAuthoredColor(id,true))
        }
        for(id in listOf("chatgpt","gemini","github","connector-notion","btc","eth","sol")) assertTrue(HumanisticArtwork.usesAuthoredColor(id))
    }
    @Test fun everyDashboardModuleHasAKnownIcon(){
        val modules=my.aksara.nativeapp.feature.dashboard.DashboardModules.all
        assertTrue(modules.all{isKnownAksaraIcon(it.icon)})
    }
    @Test fun settingsNavigationIconsAreKnown() {
        assertTrue(isKnownAksaraIcon("settings"))
        assertTrue(isKnownAksaraIcon("home"))
        assertTrue(isKnownAksaraIcon("track-lock"))
        assertTrue(isKnownAksaraIcon("voice-notes-signature"))
        listOf("image","camera","video","file-text","audio","document-intelligence","benchmark-neural").forEach { icon ->
            assertTrue("Missing attachment icon $icon",isKnownAksaraIcon(icon))
        }
    }
    @Test fun cameraAndSkillPluginsFollowLockedAttachmentOrder() {
        val items = my.aksara.nativeapp.feature.chat.attachmentMenuItems
        assertEquals(
            listOf("Camera","Photos","Documents","Connector","Web Search","Smart Clipboard"),
            items.map { it.label }
        )
        assertEquals("camera", items[0].icon)
        assertEquals("search-module",items[4].icon)
        assertEquals(items.size,items.map{it.icon}.toSet().size)
        assertEquals("attachment-connector",items[3].icon)
        assertTrue(my.aksara.nativeapp.core.design.hasUniqueAksaraIconArtwork(items[3].icon))
        assertEquals("cortex-paste",items.last().icon)
        assertEquals("Camera",items[0].category)
        assertFalse(items.any{it.category=="RecordVideo"})
        assertEquals("WebSearch",items[4].category)
        assertEquals("Connectors",items[3].category)
        assertEquals("SmartClipboard",items.last().category)
    }
}
