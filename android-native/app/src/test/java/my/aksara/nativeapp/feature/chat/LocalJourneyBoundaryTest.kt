package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test

class LocalJourneyBoundaryTest {
    @Test fun neverCrossesJourneyGroups() {
        val rows=listOf(LocalJourneyEntry("one","a","identity"),LocalJourneyEntry("two","b","identity"),
            LocalJourneyEntry("old","c","legacy"),LocalJourneyEntry("Words of Wisdom","q","philosophy"),
            LocalJourneyEntry("Puisi Gaya Bebas","p","poetry"))
        assertEquals("two",localJourneyNext(rows,0))
        for(i in 1..4) assertNull(localJourneyNext(rows,i))
        assertNull(localJourneyNext(rows,-1))
    }
}
