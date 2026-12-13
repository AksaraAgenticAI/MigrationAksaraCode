package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import org.json.JSONObject

@Composable internal fun SaraTaskSection(catalogue:JSONObject?,english:Boolean){
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var snapshot by remember{mutableStateOf<SaraTaskProjection.Snapshot?>(null)}
    var loading by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    var confirmed by remember{mutableStateOf(false)}
    LaunchedEffect(snapshot){
        val value=snapshot?:return@LaunchedEffect
        while(true){
            if(!kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){SaraTaskProjection.valid(context,value)}){
                snapshot=null;break
            }
            delay(5_000L)
        }
    }
    AksaraText(uiLabel("Google Tasks","Google Tasks"),size=14f,weight=600)
    AksaraText(uiLabel("Check due dates using your reviewed read-only connector. No task text is sent to AI or saved here.","Semak tarikh akhir melalui Connector baca sahaja yang diluluskan. Tiada teks tugasan dihantar kepada AI atau disimpan di sini."),size=11f,line=16f)
    AksaraButton(if(loading)uiLabel("Checking…","Menyemak…")else uiLabel("Check my tasks","Semak tugasan saya"),{
        confirmed=true
    },Modifier.fillMaxWidth(),height=38.dp,enabled=!loading)
    if(confirmed){
        AksaraText(uiLabel("Allow this read of up to 300 open tasks from Google Tasks?","Benarkan bacaan sehingga 300 tugasan belum selesai daripada Google Tasks?"),size=12f)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Cancel","Batal"),{confirmed=false},Modifier.weight(1f),height=36.dp)
            AksaraButton(uiLabel("Allow read","Benarkan baca"),{
                confirmed=false;loading=true;failed=false;snapshot=null
                scope.launch{
                    try{snapshot=SaraTaskProjection.read(context)}
                    catch(_:TimeoutCancellationException){failed=true}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){failed=true}
                    finally{loading=false}
                }
            },Modifier.weight(1f),height=36.dp)
        }
    }
    snapshot?.let{value->
        value.summary.ids().forEach{id->
            val copy=SaraContentCatalog.rows(catalogue,"entries").firstOrNull{it.optString("id")==id}
                ?.optJSONObject("surfaces")?.optJSONObject("your_day")
            val label=SaraContentCatalog.localized(copy,english)
            if(label.isNotBlank())AksaraText(label,size=13f,line=20f)
        }
        if(!value.summary.complete)AksaraText(uiLabel("Partial task list; more results may exist.","Senarai tugasan separa; mungkin ada hasil lain."),size=11f)
        else if(value.summary.ids().isEmpty())AksaraText(uiLabel("No open tasks with deadlines due by today were returned.","Tiada tugasan terbuka bertarikh akhir sehingga hari ini dipulangkan."),size=11f)
    }
    if(failed)AksaraText(uiLabel("Task check unavailable. Review the Google Tasks read-only connection.","Semakan tugasan tidak tersedia. Semak sambungan Google Tasks baca sahaja."),size=11f,color=AksaraSemanticColour.error)
}
