package my.aksara.nativeapp

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.embedding.E5SmallAssetInstaller
import my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory
import my.aksara.nativeapp.core.network.PersonalProviderCatalog
import my.aksara.nativeapp.core.network.PersonalProviderVault
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.chat.AdaptiveContextSharing
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Synthetic state written by build N and read back by build N+1. Run by ci/validate_upgrade.py, which installs
 * the second build in between; never on an installation that holds real data. */
class UpgradeContinuityTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private val phase=InstrumentationRegistry.getArguments().getString("upgradePhase")
    private val workspace=File(context.filesDir,"linux/workspace/upgrade-marker.txt")
    private val model="synthetic-embedding-v1"
    private val vector=FloatArray(384){if(it%2==0)1f else .5f}
    private fun appearance()=context.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE)

    @Test fun seed()=runBlocking{
        assumeTrue(phase=="seed")
        SessionStore(context).save(listOf(Message("up-1","user","Synthetic question"),Message("up-2","assistant","Synthetic answer")),listOf("up-1"))
        SessionContextStore(context).save(SavedConversationContext(sessionFirstId="up-1",summary="Synthetic summary",memoryNotes="Synthetic note",
            personalGoals=listOf(PersonalGoal("00000000-0000-4000-8000-000000000001","Synthetic goal",100,"User confirmed","",1234L,1234L))))
        assertTrue(AdaptiveContextSharing.set(context,false))
        assertTrue(appearance().edit().putString("wallpaper","upgrade_probe").putString("language","ms").commit())
        PersonalProviderVault(context).save("groq",PersonalProviderCatalog.Model("synthetic-model",8192,1024,setOf("chat")),"gsk_synthetic_not_a_real_key_0000000000")
        VectorIndexStore(context).upsert("upgrade-source",model,vector)
        workspace.apply{parentFile!!.mkdirs();writeText("workspace survives")}
        E5SmallAssetInstaller(context).installIfNeeded()
        Unit
    }
    @Test fun verify()=runBlocking{
        assumeTrue(phase=="verify")
        // Before anything else opens a store: the model must already be there, not copied or downloaded again.
        assertTrue(E5SmallEmbeddingRuntimeFactory.installed(context))
        assertEquals(listOf("Synthetic question","Synthetic answer"),SessionStore(context).load().map{it.text})
        SessionContextStore(context).load().let{
            assertEquals("Synthetic summary",it.summary);assertEquals("Synthetic note",it.memoryNotes)
            assertEquals(listOf("Synthetic goal"),it.personalGoals.map{goal->goal.title})
        }
        assertFalse("A recorded privacy choice is never reset",AdaptiveContextSharing.allowed(context))
        assertEquals("upgrade_probe",appearance().getString("wallpaper",null));assertEquals("ms",appearance().getString("language",null))
        PersonalProviderVault(context).credential("groq")!!.let{saved->
            assertEquals("synthetic-model",saved.profile.model);saved.useKey{assertEquals("gsk_synthetic_not_a_real_key_0000000000",it)}
        }
        assertEquals(VectorMath.sourceHash("upgrade-source"),VectorIndexStore(context).search(vector,model,1).single().sourceIdHash)
        assertEquals("workspace survives",workspace.readText())
    }
}
