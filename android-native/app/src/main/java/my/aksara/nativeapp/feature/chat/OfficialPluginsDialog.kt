package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
        catch(e:Exception){failure="Skills catalog unavailable in this build."}
    }
    fun back(){if(org!=null){org=null;query=""}else onClose()}
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack={back()})
    val directory=org==null&&query.isBlank()
    val contentFit=directory||failure!=null
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    AksaraGlassModal(onClose={back()},preferredHeight=if(contentFit) androidx.compose.ui.unit.Dp.Unspecified else 520.dp) {
        Column(Modifier.fillMaxWidth().then(if(contentFit) Modifier else Modifier.fillMaxHeight()).padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.modalContentGap)) {
            AksaraDialogHeader(org?:uiLabel("Skills","Kemahiran"),onBack={back()})
            AksaraGlobalSearchField(query,{query=it},contentDescription=uiLabel("Search skills","Cari kemahiran"),maxLength=100)
            if(failure!=null) AksaraText(uiLabel(failure.orEmpty(),"Katalog kemahiran belum tersedia dalam binaan ini."),size=12f,color=AksaraUnifiedGlass.secondary)
            else if(directory){
                BoxWithConstraints(Modifier.fillMaxWidth()){
                    val organizations=OfficialSkillLibrary.organizations
                    val rowHeight=((maxHeight-2.dp*(organizations.size-1).coerceAtLeast(0))/organizations.size.coerceAtLeast(1)).coerceIn(32.dp,40.dp)
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                        OfficialSkillLibrary.organizations.forEach{ name ->
                            Row(Modifier.fillMaxWidth().height(rowHeight).aksaraBouncyClick{org=name;query=""}.padding(horizontal=6.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                OfficialOrganizationMark(name,Modifier.size(ProviderListIconSize))
                                AksaraText(name,size=13f,weight=500,color=AksaraUnifiedGlass.primary)
                            }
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
                            AksaraText(skill.name,size=13f,weight=500,color=if(skill.id in selected)AksaraUnifiedGlass.highlightInk else AksaraUnifiedGlass.primary)
                        }
                    }
                }
            }
        }
    }
}
}
