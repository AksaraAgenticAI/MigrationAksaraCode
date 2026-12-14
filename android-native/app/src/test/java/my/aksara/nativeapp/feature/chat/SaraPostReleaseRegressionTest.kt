package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraExperience
import org.junit.Assert.*
import org.junit.Test

class SaraPostReleaseRegressionTest {
    @Test fun shapeFollowsCurrentExperienceNotMessageOrProvider(){
        val original=RoundedCornerShape(22.dp)
        repeat(20){
            assertEquals(original,chatBubbleShape(AksaraExperience.AKSARA))
            assertNotEquals(original,chatBubbleShape(AksaraExperience.SARA))
            assertEquals(original,chatBubbleShape(AksaraExperience.AKSARA))
        }
    }
    @Test fun idleGateRejectsEveryInterruptAndRoamsBothDirections(){
        assertTrue(SaraPlayfulIdleCatalogue.eligible(true,true,true,true,false,false,true,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(false,true,true,true,false,false,true,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(true,false,true,true,false,false,true,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(true,true,false,true,false,false,true,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(true,true,true,false,false,false,true,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(true,true,true,true,true,false,true,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(true,true,true,true,false,true,true,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(true,true,true,true,false,false,false,true))
        assertFalse(SaraPlayfulIdleCatalogue.eligible(true,true,true,true,false,false,true,false))
        val random=kotlin.random.Random(42);var previous=0f
        repeat(100){val next=SaraPlayfulIdleCatalogue.nextRoam(previous,random);assertTrue(kotlin.math.abs(next) in .35f.. .90f);assertTrue(if(previous>=0f)next<0f else next>0f);previous=next}
    }
    @Test fun recalledDraftNeverReplacesDifferentTextWithoutConfirmation(){
        assertFalse(undoDraftNeedsConfirmation("",false,"hello"))
        assertFalse(undoDraftNeedsConfirmation("hello",false,"hello"))
        assertTrue(undoDraftNeedsConfirmation("other draft",false,"hello"))
        assertTrue(undoDraftNeedsConfirmation("hello",true,"hello"))
    }
    @Test fun localAdmissionIsIdenticalForBothPersonalities(){
        for(force in listOf(false,true))for(selected in listOf(false,true))for(question in listOf("hello","/local hello")){
            val expected=force||selected||LocalChatRoute.requested(question)
            for(sara in listOf(false,true)){
                val route=SaraPersonalAssistant.request(SaraPersonalAssistant.forInference(question,sara))
                assertEquals(expected,LocalChatRoute.requiresLocal(force,LocalChatRoute.requested(route),selected))
            }
        }
    }
}
