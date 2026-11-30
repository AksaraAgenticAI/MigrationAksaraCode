package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.*

/** Catalog only: opening it does not activate anything. */
@Composable
internal fun OfficialPluginsDialog(onClose:()->Unit,onSelect:(OfficialSkill)->Unit,selected:Set<String>) {
    val context=LocalContext.current
    var org by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    val rows by produceState<List<OfficialSkill>>(emptyList(),context) {
        try {value=OfficialSkillLibrary.catalogue(context)}
        catch(e:CancellationException){throw e}
        catch(e:Exception){failure="Katalog skills belum tersedia dalam binaan ini."}
    }
    AksaraGlassModal(onClose=onClose,preferredHeight=520.dp) {
        Column(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(org!=null) AksaraButton("Back",{org=null;query=""},Modifier.width(62.dp),size=11f,height=36.dp)
                AksaraText(org?:"Plugins",Modifier.weight(1f),size=16f,weight=600,family=FluidityTypography.heading)
                AksaraButton("×",onClose,Modifier.width(36.dp),size=20f,height=36.dp)
            }
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=17.dp,role=LiquidGlassRole.Row) {
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraIcon("search",Modifier.size(18.dp),AksaraUnifiedGlass.secondary)
                    BasicTextField(query,{query=it.take(100)},Modifier.weight(1f),singleLine=true,
                        textStyle=AksaraTypography.style(13f,18f,color=AksaraUnifiedGlass.primary),cursorBrush=SolidColor(AksaraUnifiedGlass.accent),
                        decorationBox={inner->Box{if(query.isEmpty())AksaraText("Search skills",size=13f,color=AksaraUnifiedGlass.muted);inner()}})
                }
            }
            if(failure!=null) AksaraText(failure.orEmpty(),size=12f,color=AksaraUnifiedGlass.secondary)
            else if(org==null&&query.isBlank()){
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    items(OfficialSkillLibrary.organizations){ name ->
                        Row(Modifier.fillMaxWidth().height(40.dp).aksaraBouncyClick{org=name;query=""}.padding(horizontal=6.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            OfficialOrganizationMark(name,Modifier.size(23.dp))
                            AksaraText(name,size=13f,weight=500,color=AksaraUnifiedGlass.primary)
                        }
                    }
                }
            }else{
                val matches=remember(rows,org,query){rows.filter{(org==null||it.organization==org)&&(query.isBlank()||it.name.contains(query,true)||it.organization.contains(query,true))}.sortedBy{it.name.lowercase()}}
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    items(matches,key={it.id}){skill->
                        Row(Modifier.fillMaxWidth().heightIn(min=40.dp).aksaraBouncyClick{onSelect(skill)}.padding(horizontal=6.dp,vertical=7.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            OfficialOrganizationMark(skill.organization,Modifier.size(21.dp))
                            AksaraText(skill.name,size=13f,weight=500,color=if(skill.id in selected)AksaraUnifiedGlass.accent else AksaraUnifiedGlass.primary)
                        }
                    }
                }
            }
        }
    }
}
