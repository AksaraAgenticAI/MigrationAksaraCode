package my.aksara.nativeapp.core.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class RetiredCompanionCleanupTest {
    @Test fun onlyRetiredCompanionKeysAreRemovedFromSharedAmbientPreferences() {
        val keys=listOf("recent","island-prayers","island-rain-at","sara-day-enabled-WATER","sara-day-delivered-WATER",
            "sara-notify-WATER","sara-calendar-enabled","sara-calendar-delivered")
        assertEquals(keys.drop(3),RetiredCompanionCleanup.retiredAmbientKeys(keys))
        assertEquals(setOf("sara_mascot_visibility","experience_mode"),RetiredCompanionCleanup.appearanceKeys)
    }
}
