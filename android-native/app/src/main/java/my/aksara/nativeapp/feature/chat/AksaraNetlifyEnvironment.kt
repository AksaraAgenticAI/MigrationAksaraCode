package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import java.text.DateFormat
import java.util.Date

/** Read-only catalogue, sourced from the deployed native gateway's health response. */
@Composable internal fun AksaraNetlifyEnvironment(state:ChatState,onRefresh:()->Unit){
    androidx.compose.runtime.LaunchedEffect(Unit){onRefresh()}
    val snapshot=state.providerHealth?.environment
    val rows=snapshot?.rows.orEmpty()
    val groups=rows.groupBy{it.group}
    val explicit=rows.count{it.source=="explicit"}
    val defaults=rows.count{it.source=="default"}
    val invalid=rows.count{it.source=="invalid"}
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,blur=4.dp,border=AksaraModalStyle.border){
        Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            AksaraText("NETLIFY · ENVIRONMENT",size=11f,weight=700,color=AksaraColors.foregroundInk)
            EnvironmentFact("Variable berdaftar",if(snapshot==null)"Belum dilaporkan" else rows.size.toString())
            EnvironmentFact("Kategori",groups.size.toString())
            EnvironmentFact("Explicit / Default / Invalid","$explicit / $defaults / $invalid")
            EnvironmentFact("Snapshot",snapshot?.checkedAt?.let{DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(it))}?:"Not checked yet")
        }
    }
    if(snapshot==null){
        AksaraText("No manifest received yet.",size=11f,line=16f,color=AksaraColors.muted)
    }
    groups.forEach{(group,entries)->
        AksaraText(group,size=12f,weight=650,color=AksaraColors.foregroundInk)
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,blur=4.dp,border=AksaraModalStyle.border){
            Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                entries.forEach{entry->
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                        AksaraText(entry.key,size=10.5f,line=14f,weight=650)
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            AksaraText(entry.description,Modifier.weight(1f),size=10f,line=14f,color=AksaraColors.muted)
                            AksaraText(entry.value,size=10.5f,weight=650,color=if(entry.source=="invalid")ProviderStatusPalette.color("misconfigured") else AksaraColors.foregroundInk)
                        }
                        AksaraText((when(entry.source){"explicit"->"Explicit";"default"->"Default";else->"Invalid"})+" · "+entry.scope,size=9f,line=12f,color=AksaraColors.muted)
                    }
                }
            }
        }
    }
}

@Composable private fun EnvironmentFact(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(label,Modifier.weight(1f),size=10f,line=14f,color=AksaraColors.muted)
        AksaraText(value,Modifier.weight(1f),size=10.5f,line=14f)
    }
}
