package my.aksara.nativeapp.feature.voice

import my.aksara.engine.voice.VoiceContextTurn
import my.aksara.nativeapp.core.network.NativeRequestPolicy
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class VoiceChatTurnAdapterTest {
    @Test fun voiceLanguageDefaultsAndPersistsThreeOfficialChoices(){
        assertEquals(listOf("ms-MY","en","zh"),VoiceSpokenLanguages)
        for(saved in listOf(null,"","auto","id","yue","unknown"))assertEquals("ms-MY",restoreVoiceSpokenLanguage(saved))
        for((setting,hint) in listOf("ms-MY" to "ms","en" to "en","zh" to "zh")){
            assertEquals(setting,restoreVoiceSpokenLanguage(setting))
            assertEquals(hint,ilmuVoiceLanguage(setting))
            val payload=VoiceChatTurnAdapter.payload("mixed-language input",emptyList(),emptyList(),"gelap",hint,true,true,"",emptyList())
            assertEquals(hint,payload.getString("voiceLanguage"))
            assertTrue(payload.getBoolean("nativeLifecycleEvents"))
            assertEquals("high",NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan").getString("effort"))
        }
    }
    @Test fun anActionResultContinuesWhatWasAlreadySpoken(){
        assertEquals("It is raining.",VoiceChatTurnAdapter.afterSpoken("","It is raining."))
        val kept=VoiceChatTurnAdapter.afterSpoken("Let me check. ","It is raining.")
        assertTrue(kept.startsWith("Let me check."));assertTrue(kept.endsWith("It is raining."))
        assertTrue(VoiceChatTurnAdapter.payload("weather?",emptyList(),emptyList(),"cahaya","ms",true,false,"",emptyList()).getBoolean("voicePrefaceKept"))
    }
    @Test fun spokenInputUsesSameNativeModeAndExplicitConsent(){
        val history=listOf(Message("1","user","My cat is Nomi"),Message("2","assistant","Noted"))
        val recent=listOf(VoiceContextTurn("user","My cat is Nomi"),VoiceContextTurn("assistant","Noted"))
        val payload=VoiceChatTurnAdapter.payload("What is my cat's name?",history,recent,"gelap","ms",true,true,"",emptyList())
        assertEquals("What is my cat's name?",payload.getString("question"))
        assertTrue(payload.getBoolean("voiceTurn"))
        assertEquals("ms",payload.getString("voiceLanguage"))
        assertEquals(2,payload.getJSONArray("history").length())
        val plan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
        assertEquals("high",plan.getString("effort"))
        assertTrue(plan.getBoolean("equalProviderPool"))
        assertTrue(plan.getBoolean("contextFallback"))
    }
    @Test fun anAnswerSpokenOverEndsWhereItWasHeard(){
        val whole="Ada tiga cara. Pertama, tidur awal. Kedua, minum air."
        val history=listOf(Message("1","user","macam mana nak segar"),Message("2","assistant",whole))
        val recent=listOf(VoiceContextTurn("user","macam mana nak segar"),VoiceContextTurn("assistant",whole,heard="Ada tiga cara. Pertama…"))
        for(saved in listOf(history,emptyList())){
            val sent=VoiceChatTurnAdapter.payload("sambung tadi",saved,recent,"cahaya","ms",true,false,"",emptyList()).getJSONArray("history").toString()
            // JSON writes the sign of a cut as an escape.
            assertTrue(sent,sent.contains("Ada tiga cara. Pertama"));assertFalse(sent,sent.contains("minum air"))
        }
    }
    @Test fun unsavedLocalToolReceiptAndItsQuestionCannotLeakThroughRecentVoiceContext(){
        val recent=listOf(VoiceContextTurn("user","check local device status"),
            VoiceContextTurn("assistant","private local receipt","aksara_local","native-action-v1"))
        val payload=VoiceChatTurnAdapter.payload("what else?",emptyList(),recent,"cahaya","ms",true,false,"",emptyList())
        assertEquals(0,payload.getJSONArray("history").length())
        assertFalse(payload.toString().contains("private local receipt"))
    }
    @Test fun contextOptOutOmitsSavedAndRecentVoiceHistoryAndMemory(){
        val payload=VoiceChatTurnAdapter.payload("hello",listOf(Message("1","user","do not share")),
            listOf(VoiceContextTurn("user","private"),VoiceContextTurn("assistant","private reply")),
            "cahaya","yue",false,true,"private notes",emptyList())
        assertEquals("yue",payload.getString("voiceLanguage"))
        assertEquals(0,payload.getJSONArray("history").length())
        assertEquals("",payload.getString("memoryNotes"))
        assertFalse(payload.getBoolean("contextFallback"))
        assertEquals("hello",payload.getString("question"))
    }
    @Test fun personaFollowsVoiceContextConsentWithoutChangingQuestion(){
        val profile="# Personality\nSpeak like a relaxed friend."
        fun request(sharing:Boolean,persona:String)=VoiceChatTurnAdapter.payload("hello",emptyList(),emptyList(),
            "cahaya","ms",sharing,false,"",emptyList(),persona)
        val admitted=request(true,profile)
        assertEquals(profile,admitted.getString("personaMarkdown"))
        assertEquals(profile,NativeRequestPolicy.prepare(admitted).getString("personaMarkdown"))
        assertEquals("hello",admitted.getString("question"))
        assertFalse(request(false,profile).has("personaMarkdown"))
        assertFalse(request(true,"password: fixture-private-123").has("personaMarkdown"))
        assertFalse(request(true,"x".repeat(6001)).has("personaMarkdown"))
    }
}
