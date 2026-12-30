package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class IlmuSpeechSelectionTest {
    @Test fun ilmuIsActualDefaultButExplicitOfflineChoicesStayOffline() {
        assertEquals(SpeechEngine.ILMU,SpeechEngineSelection.fromStored(null))
        assertEquals(SpeechEngine.ILMU,SpeechEngineSelection.fromStored("ilmu"))
        assertEquals(SpeechEngine.ANDROID,SpeechEngineSelection.fromStored("android"))
        assertEquals(SpeechEngine.SHERPA,SpeechEngineSelection.fromStored("sherpa"))
    }
    @Test fun voicePermissionHonorsPriorExplicitAskAndRevocation() {
        assertTrue(SpeechEngineSelection.cloudAllowed(null,true))
        assertFalse(SpeechEngineSelection.cloudAllowed(null,false))
        assertFalse(SpeechEngineSelection.cloudAllowed(false,true))
        assertTrue(SpeechEngineSelection.cloudAllowed(true,false))
    }
}

class IlmuTranscriptOrderTest {
    @Test fun delayedFirstResultDoesNotReverseConversation() {
        val turns=IlmuTranscriptOrder()
        turns.register("first");turns.register("second","first")
        assertTrue(turns.complete("second","kedua"))
        assertEquals("",turns.contiguous())
        assertTrue(turns.hasPending)
        assertTrue(turns.complete("first","pertama"))
        assertEquals("pertama kedua",turns.contiguous())
        assertFalse(turns.complete("first","duplicate"))
        assertFalse(turns.hasPending)
    }
    @Test fun previousItemIdRepairsMissingStartEventAndBlankFinalUnblocks() {
        val turns=IlmuTranscriptOrder()
        turns.register("two","one")
        turns.complete("two","hello")
        assertEquals("",turns.contiguous())
        turns.complete("one","")
        assertEquals("hello",turns.contiguous())
    }
    @Test fun shortRealSpeechIsPaddedButSilenceAndNoPcmNeverCommit() {
        assertFalse(IlmuPcmCommit.mayCommit(0,true))
        assertFalse(IlmuPcmCommit.mayCommit(1280,false))
        assertTrue(IlmuPcmCommit.mayCommit(1280,true))
        assertEquals(1920,IlmuPcmCommit.silencePadding(1280,true))
        assertEquals(0,IlmuPcmCommit.silencePadding(3200,true))
        assertEquals(0,IlmuPcmCommit.silencePadding(1280,false))
    }
}
