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
    @Test fun localAdmissionIsIdenticalForBothPersonalities(){
        for(force in listOf(false,true))for(selected in listOf(false,true))for(question in listOf("hello","/local hello")){
            val expected=force||selected||LocalChatRoute.requested(question)
            for(sara in listOf(false,true)){
                val route=SaraPersonalAssistant.request(SaraPersonalAssistant.forInference(question,sara))
                assertEquals(expected,LocalChatRoute.requiresLocal(force,route,selected))
            }
        }
    }
}
