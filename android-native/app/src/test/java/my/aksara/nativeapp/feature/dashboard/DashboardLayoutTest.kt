package my.aksara.nativeapp.feature.dashboard

import org.junit.Assert.*
import org.junit.Test

class DashboardLayoutTest {
    @Test fun panelTakesSixtyFivePercentUntilItsMaximum() {
        for(window in listOf(320f,393f,600f,900f,1100f))assertEquals(window*.65f,DashboardLayout.panelWidth(window),.01f)
        assertEquals(DashboardLayout.PANEL_MAX,DashboardLayout.panelWidth(1600f),0f)
        assertEquals(0f,DashboardLayout.panelWidth(0f),0f)
    }
    @Test fun chatDashboardTakesEightyPercentWhileCortexKeepsExistingRatio() {
        for(window in listOf(320f,393f,600f,900f))assertEquals(window*.80f,DashboardLayout.chatPanelWidth(window),.01f)
        assertEquals(DashboardLayout.PANEL_MAX,DashboardLayout.chatPanelWidth(1600f),0f)
        assertEquals(0f,DashboardLayout.chatPanelWidth(0f),0f)
    }
    @Test fun portraitPhonesHaveTwoColumnsAndWideWindowsHaveMore() {
        for(phone in listOf(320f,360f,393f,430f))assertEquals(2,DashboardLayout.columns(DashboardLayout.panelWidth(phone)))
        assertEquals(3,DashboardLayout.columns(DashboardLayout.panelWidth(850f)))
        assertEquals(4,DashboardLayout.columns(DashboardLayout.panelWidth(1280f)))
        assertEquals(4,DashboardLayout.columns(DashboardLayout.PANEL_MAX*3))
    }
    @Test fun largeTextNeverAddsColumnsAndNeverLeavesFewerThanTwo() {
        for(window in 280..1600 step 40) {
            val panel=DashboardLayout.panelWidth(window.toFloat())
            assertTrue(DashboardLayout.columns(panel,2f)<=DashboardLayout.columns(panel,1f))
            assertTrue(DashboardLayout.columns(panel,2f)>=2)
        }
    }
    @Test fun aRowIsAsTallAsItsTallestCardAndNoTaller() {
        assertEquals(listOf(80f,80f,120f,120f,90f),DashboardLayout.rowHeights(listOf(80f,70f,120f,75f,90f),2))
        assertEquals(listOf(120f,120f,120f,90f,90f),DashboardLayout.rowHeights(listOf(80f,70f,120f,75f,90f),3))
        assertEquals(emptyList<Float>(),DashboardLayout.rowHeights(emptyList(),2))
    }
    @Test fun labelsKeepAReadableWidthOnASmallPhone() {
        for(window in listOf(320f,360f,412f)) {
            val panel=DashboardLayout.panelWidth(window)
            assertTrue("$window",DashboardLayout.labelWidth(panel,DashboardLayout.columns(panel))>=60f)
        }
    }
    @Test fun swipeClosesByDistanceOrFlickAndAnOppositeFlickKeepsItOpen() {
        assertFalse(DashboardLayout.closes(-20f,260f,0f))
        assertTrue(DashboardLayout.closes(-100f,260f,0f))
        assertTrue(DashboardLayout.closes(-5f,260f,-900f))
        assertFalse(DashboardLayout.closes(-100f,260f,900f))
    }
}
