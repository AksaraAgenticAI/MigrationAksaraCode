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
    fun rejectsFalsePositiveAndDoesNotEchoCredentialOutput() {
        assertEquals("Disconnected",CortexGitHubStatusParser.parse("not Logged in to github.com account fake",0).state)
        val failure=CortexGitHubStatusParser.parse("token SECRET",1)
        assertTrue(!failure.detail.contains("SECRET"))
        assertEquals("Disconnected",CortexGitHubStatusParser.parse("Logged in to github.com",0).state)
        assertTrue(!CortexGitHubStatusParser.validPart("--help"))
        assertTrue(!CortexGitHubStatusParser.validPart(".."))
    }
    @Test
    fun repositoryRequiresMatchingEvidence() {
        val result="""{"nameWithOwner":"owner/repo","visibility":"PUBLIC","viewerPermission":"READ"}"""
        assertEquals("Connected",CortexGitHubStatusParser.repository(result,0,"owner/repo").state)
        assertEquals("Unverified",CortexGitHubStatusParser.repository(result,0,"owner/other").state)
        assertEquals("Unverified",CortexGitHubStatusParser.repository("not json",0,"owner/repo").state)
    }
    @Test
    fun parserUsesOnlyActiveAccountAndItsProtocol() {
        val output="""github.com
  ✓ Logged in to github.com account first (keyring)
  - Active account: false
  - Git operations protocol: ssh
  ✓ Logged in to github.com account second (keyring)
  - Active account: true
  - Git operations protocol: https
  - Token: secret"""
        val result=CortexGitHubStatusParser.parse(output,0)
        assertEquals("Connected",result.state)
        assertEquals("second",result.login)
        assertEquals("https",result.gitProtocol)
        assertTrue(!result.toString().contains("secret"))
        assertEquals("Unverified",CortexGitHubStatusParser.parse(output.replace("Active account: true","Active account: false"),0).state)
        assertEquals("Unverified",CortexGitHubStatusParser.parse(output.replace("Active account: false","Active account: true"),0).state)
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
