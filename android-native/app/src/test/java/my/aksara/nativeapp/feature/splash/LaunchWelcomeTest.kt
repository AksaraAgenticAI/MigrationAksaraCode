package my.aksara.nativeapp.feature.splash

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchWelcomeTest {
    @Test fun theGreetingFollowsTheHourAndUsesOnlyANameThatWasGiven() {
        assertEquals("Selamat pagi, Rid",launchGreeting(5,"Rid",false))
        assertEquals("Selamat tengah hari",launchGreeting(13,"",false))
        assertEquals("Selamat petang",launchGreeting(18,"Developer",false))
        assertEquals("Selamat malam, Rid",launchGreeting(23," Rid ",false))
        assertEquals("Masih berjaga, Rid?",launchGreeting(2,"Rid",false))
        assertEquals("Good afternoon, Rid",launchGreeting(12,"Rid",true))
        assertEquals("Good evening",launchGreeting(19,"Developer",true))
        assertEquals("Still up?",launchGreeting(0,"",true))
    }
    @Test fun theLogoIsInkOnABrightPictureAndParchmentOnADarkOne() {
        assertEquals(listOf(true,true,false,false),listOf(launchInk(true,false,0f),launchInk(false,true,.36f),launchInk(false,true,.15f),launchInk(false,false,.9f)))
    }
}
