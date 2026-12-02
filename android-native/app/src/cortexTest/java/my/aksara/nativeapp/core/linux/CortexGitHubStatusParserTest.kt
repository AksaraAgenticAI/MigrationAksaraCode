package my.aksara.nativeapp.core.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CortexGitHubStatusParserTest {
    @Test
    fun parsesConnectedAccount() {
        val status = CortexGitHubStatusParser.parse("Logged in to github.com account AksaraAgenticAI (keyring)\nGit operations protocol: https", 0)
        assertEquals("Connected", status.state)
        assertEquals("AksaraAgenticAI", status.login)
        assertEquals("https", status.gitProtocol)
    }

    @Test
    fun parsesDisconnectedStatus() {
        val status = CortexGitHubStatusParser.parse("You are not logged into any GitHub hosts", 1)
        assertEquals("Disconnected", status.state)
        assertTrue(status.detail.isNotBlank())
    }
}
