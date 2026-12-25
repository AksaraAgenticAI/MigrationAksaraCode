package my.aksara.nativeapp

import my.aksara.nativeapp.core.apps.AppPresence
import my.aksara.nativeapp.core.apps.AppPresence.Record
import my.aksara.nativeapp.core.apps.AppWarmUp
import org.junit.Assert.*
import org.junit.Test

class AppPresenceTest {
    private val minute=AppPresence.LOCK_AFTER_MS
    @Test fun listeningInAnAppDoesNotLockTheVault() {
        // Aksara stopped at 1_000 when Mochy opened, and Mochy was in front for ten minutes.
        var record=AppPresence.paused(AppPresence.resumed(null,0),900)
        record=AppPresence.resumed(record,1_100)
        record=AppPresence.paused(record,1_100+10*minute)
        assertFalse(AppPresence.away(record,1_000,1_200+10*minute))
    }
    @Test fun leavingThePhoneLocksItAlsoWhenAnotherAppWasTheFirstToComeBack() {
        val left=AppPresence.paused(AppPresence.resumed(null,0),1_000)
        assertTrue(AppPresence.away(left,1_000,1_000+minute))
        val back=AppPresence.paused(AppPresence.resumed(left,1_000+5*minute),1_100+5*minute)
        assertTrue(AppPresence.away(back,1_000,1_200+5*minute))
    }
    @Test fun aShortAbsenceDoesNotLockAndAMissingRecordDoes() {
        assertFalse(AppPresence.away(null,1_000,1_000+minute-1))
        assertTrue(AppPresence.away(null,1_000,1_000+minute))
        // Written before the phone was restarted.
        assertTrue(AppPresence.away(Record(9*minute,0),1_000,1_000+2*minute))
        assertEquals(500,AppPresence.resumed(Record(9*minute,0),500).left)
    }
    @Test fun onlyTheLastThreeAppsAreWarmed() {
        val recent=listOf("music","browser","music","editor","firewall").fold(null as String?){list,id->AppWarmUp.next(list,id)}
        assertEquals("firewall,editor,music",recent)
    }
}
