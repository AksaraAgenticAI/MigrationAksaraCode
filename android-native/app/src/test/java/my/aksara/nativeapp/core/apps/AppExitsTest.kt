package my.aksara.nativeapp.core.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppExitsTest {
    @Test fun reasonsOfAndroidAreSaidInWordsAPersonKnows() {
        assertEquals(AppExits.Why.MEMORY, AppExits.why(3)); assertEquals(AppExits.Why.CRASH, AppExits.why(4))
        assertEquals(AppExits.Why.CRASH, AppExits.why(5)); assertEquals(AppExits.Why.STUCK, AppExits.why(6))
        assertEquals(AppExits.Why.PERSON, AppExits.why(10)); assertNull(AppExits.why(1)); assertNull(AppExits.why(0))
    }
    @Test fun anAppThatWasOnlyWarmedUpIsNotNews() {
        assertEquals("Aksara", AppExits.shown("", AppExits.Why.MEMORY))
        assertNull(AppExits.shown(":music", AppExits.Why.MEMORY))
        assertEquals("music", AppExits.shown(":music", AppExits.Why.CRASH))
        assertNull(AppExits.shown(":music_sandbox", AppExits.Why.CRASH))
    }
    @Test fun aCrashKeepsItsPlaceButNeverItsWords() {
        val said = AppExits.describe(IllegalStateException("my secret note", NullPointerException("password")))
        assertTrue(said, "java.lang.IllegalStateException" in said && "java.lang.NullPointerException" in said && "AppExitsTest" in said)
        assertFalse(said, "secret" in said || "password" in said)
    }
    @Test fun anOpeningCountsFromTheTapToTheFirstPicture() {
        val ms = 1_000_000L
        assertEquals(AppExits.Opening(9_000, 850), AppExits.opening(1_000 * ms, 1_850 * ms, 10_000, 2_000 * ms))
        assertNull(AppExits.opening(1_000 * ms, null, 10_000, 2_000 * ms))
        assertNull(AppExits.opening(9_000 * ms, 9_900 * ms, 10_000, 2_000 * ms))
    }
}
