package my.aksara.nativeapp

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.nativeapp.core.network.PersonalProviderCatalog
import my.aksara.nativeapp.core.network.PersonalProviderVault
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

/** Isolated files; uses the actual vault encryption and never deletes the shared keystore alias. */
class AdaptiveCredentialVaultTest {
    @Test fun replacementRemovalAndRestartPreserveByokConsentAndEncryptedStorage()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val directory=File(app.cacheDir,"adaptive-vault-test-"+UUID.randomUUID()).apply{mkdirs()}
        val context=object:ContextWrapper(app){
            override fun getApplicationContext():Context=this
            override fun getNoBackupFilesDir():File=directory
        }
        try{
            val vault=PersonalProviderVault(context)
            val model=PersonalProviderCatalog.Model("fixture-model",null,null,emptySet())
            vault.save("groq",model,"synthetic-byok-key")
            val access=PersonalProviderVault.Access("Hybrid","groq",billingFallback=true,transientFallback=true)
            vault.activate(access)
            vault.saveAdaptive("groq","synthetic-first-key")
            val first=vault.adaptiveRevisions().getValue("groq")
            assertEquals(access,vault.access())
            vault.saveAdaptive("groq","synthetic-replacement-key")
            assertNotEquals(first,vault.adaptiveRevisions().getValue("groq"))
            val reopened=PersonalProviderVault(context)
            assertEquals("synthetic-replacement-key",reopened.adaptiveCredentials().single().useKey{it})
            assertEquals("synthetic-byok-key",reopened.credential("groq")!!.useKey{it})
            assertFalse(File(directory,"personal-providers-v1.enc").readBytes().toString(Charsets.ISO_8859_1).contains("synthetic-"))
            reopened.removeAdaptive("groq")
            assertTrue(PersonalProviderVault(context).adaptiveCredentials().isEmpty())
            assertEquals(access,reopened.access());assertEquals("fixture-model",reopened.profiles().single().model)
            reopened.saveAdaptive("gemini","synthetic-adaptive-key")
            reopened.save("groq",model,"synthetic-updated-byok-key")
            assertEquals(setOf("gemini"),reopened.adaptiveRevisions().keys)
            reopened.remove("groq")
            assertEquals(setOf("gemini"),reopened.adaptiveRevisions().keys)
        }finally{directory.deleteRecursively()}
    }
}
