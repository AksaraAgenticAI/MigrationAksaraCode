package my.aksara.nativeapp.core.linux

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraSettingsCluster
import my.aksara.nativeapp.feature.chat.AksaraSettingsLine
import org.json.JSONObject

/** One "Always Allow" that OpenCode keeps for a project, in the engine's own store. */
internal data class CortexSavedApproval(val id:String,val action:String,val pattern:String,val folder:String) {
    companion object {
        /** Null when the list did not arrive to its end, so a part is never shown as the whole. */
        fun parse(lines:List<String>):List<CortexSavedApproval>? {
            val rows=lines.mapNotNull{runCatching{JSONObject(it)}.getOrNull()}
            if(rows.lastOrNull()?.optString("type")!="saved_end")return null
            return rows.dropLast(1).filter{it.optString("type")=="saved"}.map{
                CortexSavedApproval(it.getString("id"),it.getString("action"),it.getString("resource"),it.optString("folder"))
            }
        }
        /** Reads the list from the engine; with [forget], after that answer was taken back. */
        suspend fun read(context:Context,forget:String?=null):List<CortexSavedApproval>?=withContext(Dispatchers.IO){
            val out=File.createTempFile("cortex-saved-",".txt",context.cacheDir)
            var process:Process?=null
            try{
                process=CortexAgentRuntime.builder(context,CortexAgentRuntime.home(context),
                    listOf("bash","/usr/local/bin/aksara-agents","saved-approvals")+listOfNotNull(forget))
                    .redirectOutput(out).redirectError(File("/dev/null")).start()
                process.outputStream.close()
                if(runInterruptible{process.waitFor(100,TimeUnit.SECONDS)}&&process.exitValue()==0)parse(out.readLines()) else null
            }finally{process?.destroy();out.delete()}
        }
    }
}

/** What "Always Allow" remembered, and the only place in the app that takes it back. */
@Composable internal fun CortexSavedApprovals() {
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var rows by remember{mutableStateOf<List<CortexSavedApproval>?>(null)}
    var busy by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    fun load(forget:String?=null){
        if(busy)return
        busy=true;failed=false
        scope.launch{
            try{rows=CortexSavedApproval.read(context,forget)?:rows.also{failed=true}}
            catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
            finally{busy=false}
        }
    }
    AksaraButton(if(busy)uiLabel("Checking…","Menyemak…") else uiLabel("Always Allow List","Senarai Sentiasa Benarkan"),{load()},Modifier.fillMaxWidth(),enabled=!busy)
    rows?.let{saved->AksaraSettingsCluster{
        if(saved.isEmpty())AksaraSettingsLine(uiLabel("Nothing is always allowed","Tiada yang sentiasa dibenarkan"),"check",null)
        saved.forEach{row->
            AksaraSettingsLine(row.pattern,"trash",listOf(row.action,row.folder.substringAfterLast('/')).filter{it.isNotBlank()}.joinToString(" · "),
                Modifier.aksaraBouncyClick(enabled=!busy){load(row.id)},!busy)
        }
    }}
    if(failed)AksaraText(uiLabel("The list could not be read. Try again.","Senarai tidak dapat dibaca. Cuba lagi."),size=13f,color=AksaraSemanticColour.error)
}
