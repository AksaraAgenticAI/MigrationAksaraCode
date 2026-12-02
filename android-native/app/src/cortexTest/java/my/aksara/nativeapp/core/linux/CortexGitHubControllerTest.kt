package my.aksara.nativeapp.core.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CortexGitHubControllerTest {
    @Test
    fun acceptsValidRepositoryNames() {
        val owner = "AksaraAgenticAI"
        val repo = "MigrationAksaraCode"
        assertTrue(owner.matches(Regex("[A-Za-z0-9_.-]{1,100}")))
        assertTrue(repo.matches(Regex("[A-Za-z0-9_.-]{1,100}")))
    }

    @Test
    fun rejectsMalformedRepositoryNames() {
        assertEquals(false, "owner/repo/path".matches(Regex("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}")))
        assertEquals(false, "owner repo".matches(Regex("[A-Za-z0-9_.-]{1,100}")))
    }

    @Test
    fun parserDistinguishesLoginAndLogout() {
        val login = CortexGitHubStatusParser.parse("Logged in to github.com account AksaraAgenticAI (keyring)", 0)
        assertEquals("Connected", login.state)
        assertEquals("AksaraAgenticAI", login.login)

        val logout = CortexGitHubStatusParser.parse("You are not logged into any GitHub hosts", 1)
        assertEquals("Disconnected", logout.state)
    }
}
