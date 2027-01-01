package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class OpenSourceJournalTest {
    @Test fun repositoryIdentityComesFromPinnedSourceUrl() {
        assertEquals("TeamNewPipe" to "NewPipe",
            journalRepository("https://github.com/TeamNewPipe/NewPipe/tree/da0f329abcd316aa57122bc96034376ab0a8926f"))
        assertNull(journalRepository("https://www.coingecko.com/"))
    }
    @Test fun refreshVerifiesLicenceAndUrlOnly() {
        val stream=OpenSourceApplications.first{it.name=="Stream"}
        assertTrue(journalVerified(stream,"https://github.com/TeamNewPipe/NewPipe","GPL-3.0"))
        assertTrue(journalVerified(stream,"https://github.com/TeamNewPipe/NewPipe/","GPL-3.0-or-later"))
        assertFalse(journalVerified(stream,"https://github.com/TeamNewPipe/Renamed","GPL-3.0"))
        assertFalse(journalVerified(stream,"https://github.com/TeamNewPipe/NewPipe","MIT"))
        assertFalse(journalVerified(stream,null,null))
        val browser=OpenSourceApplications.first{it.name=="Browser"}
        assertTrue(journalVerified(browser,"https://github.com/anthonycr/Lightning-Browser","MPL-2.0"))
    }
}
