package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.NativeMemoryDefaults

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraMemoryContent(state:ChatState,onMemory:(Boolean,String)->Unit){
    val sections=remember(state.loaded,state.memoryEnabled,state.memoryNotes){if(state.loaded&&state.memoryEnabled)AksaraMemoryProfile.sections(state.memoryNotes) else emptyList()}
    var editing by remember(state.loaded,state.memoryEnabled){mutableStateOf(false)}
    var draft by remember(state.memoryEnabled,state.memoryNotes){mutableStateOf(if(state.memoryEnabled)state.memoryNotes else "")}
    val editable=state.loaded&&!state.busy&&state.memoryEnabled
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
        AksaraText(if(!state.loaded)uiLabel("Loading memory","Memuatkan memori") else if(state.memoryEnabled)uiLabel("Active · ","Aktif · ")+sections.sumOf{it.entries.size}+uiLabel(" memory entries"," entri memori") else uiLabel("Inactive","Tidak aktif"),size=11f,color=AksaraUnifiedGlass.primary)
    }
    sections.forEach{section->
        Spacer(Modifier.height(8.dp))
        AksaraText(section.title,size=15f,weight=700,family=AksaraTypography.heading)
        section.entries.forEach{entry->AksaraText(entry,size=12f,line=18f)}
    }
    if(state.loaded&&state.memoryEnabled&&state.personalGoals.isNotEmpty()){
        Spacer(Modifier.height(8.dp))
        AksaraText(uiLabel("Goals","Matlamat"),size=15f,weight=700,family=AksaraTypography.heading)
        state.personalGoals.forEach{goal->AksaraText(goal.title+" · "+goal.progress+"%",size=12f,line=18f)}
        AksaraText(uiLabel("Manage goals in Sara · Your Day.","Urus matlamat di Sara · Hari Awak."),size=11f,color=AksaraUnifiedGlass.secondary)
    }
    Spacer(Modifier.height(8.dp))
    if(editing){
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=130.dp,max=280.dp),radius=13.dp,border=androidx.compose.ui.graphics.Color.Transparent){
            BasicTextField(draft,{draft=it.take(NativeMemoryDefaults.MAX_NOTE_CHARS)},Modifier.fillMaxWidth().padding(10.dp),textStyle=AksaraTypography.style(12f,17f),cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Cancel","Batal"),{draft=state.memoryNotes;editing=false},Modifier.weight(1f),height=36.dp)
            AksaraButton(uiLabel("Save","Simpan"),{onMemory(state.memoryEnabled,draft);editing=false},Modifier.weight(1f),height=36.dp,enabled=editable)
        }
    }else AksaraButton(uiLabel("Manage Memory","Urus Memori"),{draft=state.memoryNotes;editing=true},Modifier.fillMaxWidth(),height=36.dp,enabled=editable)
}
