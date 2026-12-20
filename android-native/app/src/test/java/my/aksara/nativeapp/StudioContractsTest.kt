package my.aksara.nativeapp

import my.aksara.nativeapp.feature.studio.StudioRules
import org.junit.Assert.*
import org.junit.Test

class StudioContractsTest {
    @Test fun cloudDoesNotSendUnsupportedSettings() {
        StudioRules.cloud("klein","9:16","detail",42L)
        StudioRules.cloud("schnell","1:1","fast",null)
        StudioRules.cloud("ovh","1:1","balanced",null)
        assertThrows(IllegalArgumentException::class.java) { StudioRules.cloud("schnell","9:16","balanced",null) }
        assertThrows(IllegalArgumentException::class.java) { StudioRules.cloud("ovh","1:1","balanced",10L) }
        assertThrows(IllegalArgumentException::class.java) { StudioRules.cloud("other","1:1","balanced",null) }
    }
    @Test fun chatUsesTheOwnersStudioEngineAndAlwaysSendsAValidSynchronousRequest() {
        // Default matches Studio's own default rather than a hard-coded engine.
        assertEquals(StudioRules.ChatSettings("klein","1:1","balanced"),StudioRules.chatSettings(null,null,null))
        assertEquals(StudioRules.ChatSettings("klein","16:9","detail"),StudioRules.chatSettings("klein","16:9","detail"))
        // Fixed-size engines never receive another ratio; the queue engine is not used for a chat turn.
        assertEquals(StudioRules.ChatSettings("schnell","1:1","fast"),StudioRules.chatSettings("schnell","16:9","fast"))
        assertEquals("klein",StudioRules.chatSettings("horde","1:1","balanced").model)
        assertEquals(StudioRules.ChatSettings("klein","1:1","balanced"),StudioRules.chatSettings("unknown","21:9","ultra"))
        for(model in listOf(null,"klein","schnell","ovh","horde","x"))for(ratio in listOf(null,"1:1","9:16"))
            StudioRules.chatSettings(model,ratio,"balanced").let{StudioRules.cloud(it.model,it.ratio,it.quality,null)}
    }
    @Test fun validatedSeedAndPromptRemainBounded() {
        assertNull(StudioRules.seed(""))
        assertEquals(2147483647L,StudioRules.seed("2147483647"))
        assertThrows(IllegalArgumentException::class.java) { StudioRules.seed("-1") }
        assertThrows(IllegalArgumentException::class.java) { StudioRules.seed("2147483648") }
        assertThrows(IllegalArgumentException::class.java) { StudioRules.prompt("abc") }
        assertThrows(IllegalArgumentException::class.java) { StudioRules.prompt("a".repeat(1201)) }
        assertEquals("abcd",StudioRules.prompt(" abcd "))
    }
    @Test fun offlineEnhancementNeverRequiresRemoteAccess() {
        val original="A portrait in natural light"
        val improved=StudioRules.lightEnhance(original)
        assertTrue(improved.startsWith(original))
        assertTrue(improved.contains("consistent lighting"))
        assertFalse(StudioRules.presets.any { it.first=="antara" })
    }
    @Test fun creativeCatalogueUsesSupportedCloudSettings(){
        val templates=my.aksara.nativeapp.feature.studio.StudioTemplates.all
        assertEquals(16,templates.size)
        assertEquals(16,templates.map{it.id}.distinct().size)
        assertEquals(16,templates.map{it.artwork}.distinct().size)
        assertTrue(templates.all{my.aksara.nativeapp.core.design.HumanisticArtwork.asset(it.artwork)!=null})
        templates.forEach{StudioRules.cloud("klein",it.ratio,"balanced",null);StudioRules.prompt(it.prompt)}
        assertEquals(15,my.aksara.nativeapp.feature.studio.StudioPromptIdeas.all.size)
        my.aksara.nativeapp.feature.studio.StudioPromptIdeas.all.forEach{StudioRules.prompt(it.prompt)}
    }
}
