package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ApprovalScopeTest {
    @Test fun theHeadingFollowsTheLanguageAndThePatternsStayExact() {
        assertEquals("Yang akan diingati:\nnpm test *\ngit *",approvalScope("Saved permission patterns:\nnpm test *\ngit *",false))
        assertEquals("Will be remembered:\nnpm test *",approvalScope("Saved permission patterns:\nnpm test *",true))
        assertEquals("Untuk kali ini sahaja",approvalScope("One-time permission only",false))
        assertEquals("Command",approvalScope("Command",false))
    }
}
