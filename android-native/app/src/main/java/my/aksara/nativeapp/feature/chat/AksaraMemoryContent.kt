package my.aksara.nativeapp.feature.chat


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
    val english=uiLabel("en","ms")=="en"
    val sections=remember(state.loaded,state.memoryEnabled,state.memoryNotes,english){if(state.loaded&&state.memoryEnabled)memoryPresentationSections(state.memoryNotes,english) else emptyList()}
    var editing by remember(state.loaded,state.memoryEnabled){mutableStateOf(false)}
    var draft by remember(state.memoryEnabled,state.memoryNotes){mutableStateOf(if(state.memoryEnabled)state.memoryNotes else "")}
    val editable=state.loaded&&!state.busy&&state.memoryEnabled
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
        AksaraText(if(!state.loaded)uiLabel("Loading memory","Memuatkan memori") else if(state.memoryEnabled)
            uiLabel("Active · ","Aktif · ")+sections.sumOf{it.entries.size}+uiLabel(" memory entries"," entri memori")+
                state.learning.pendingSources.takeIf{it>0}?.let{" · $it "+uiLabel("pending sources","sumber menunggu")}.orEmpty()
            else uiLabel("Inactive","Tidak aktif"),size=11f,color=AksaraUnifiedGlass.primary)
    }
    if(!editing) sections.forEach{section->
        Spacer(Modifier.height(8.dp))
        AksaraText(section.title,size=15f,weight=700,family=AksaraTypography.heading)
        section.entries.forEach{entry->AksaraText(entry,size=12f,line=18f)}
    }
    if(!editing&&state.loaded&&state.memoryEnabled&&state.personalGoals.isNotEmpty()){
        Spacer(Modifier.height(8.dp))
        AksaraText(uiLabel("Goals","Matlamat"),size=15f,weight=700,family=AksaraTypography.heading)
        state.personalGoals.forEach{goal->AksaraText(goal.title+" · "+goal.progress+"%",size=12f,line=18f)}
        AksaraText(uiLabel("Manage goals in Sara · Your Day.","Urus matlamat di Sara · Hari Awak."),size=11f,color=AksaraUnifiedGlass.secondary)
    }
    Spacer(Modifier.height(8.dp))
    if(editing){
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=130.dp,max=280.dp),radius=13.dp,border=androidx.compose.ui.graphics.Color.Transparent){
            BasicTextField(draft,{draft=it},Modifier.fillMaxWidth().heightIn(min=110.dp,max=260.dp).padding(10.dp),textStyle=AksaraTypography.style(12f,17f),cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Cancel","Batal"),{draft=state.memoryNotes;editing=false},Modifier.weight(1f),height=36.dp)
            AksaraButton(uiLabel("Save","Simpan"),{onMemory(state.memoryEnabled,draft);editing=false},Modifier.weight(1f),height=36.dp,enabled=editable)
        }
    }else AksaraButton(uiLabel("Manage Memory","Urus Memori"),{draft=state.memoryNotes;editing=true},Modifier.fillMaxWidth(),height=36.dp,enabled=editable)
}

/** Read-only projection. Keep conflicts visible; canonical memory reconciliation is separate. */
internal fun memoryPresentationSections(notes:String,english:Boolean):List<AksaraMemoryProfile.Section>{
    val titles=mapOf("Gambaran Keseluruhan" to "Overview","Bahasa dan Gaya" to "Language & Style","Puisi dan Penulisan" to "Poetry & Writing","Projek dan Teknologi" to "Projects & Technology","Minat dan Pilihan" to "Interests & Preferences","Pengetahuan Pengguna" to "User Knowledge","Pengetahuan Provider" to "Provider Knowledge","Keputusan dan Cadangan" to "Decisions & Proposals","Dapatan Penyelidikan" to "Research Findings","Konteks Perbualan" to "Conversation Context","Nota Pemilik" to "Owner Notes","Kemahiran Aksara" to "Aksara Skills")
    val labels=mapOf("identiti" to "Identity","nama" to "Name","peranan" to "Role","pekerjaan" to "Occupation","umur" to "Age","lokasi" to "Residence","tempat kerja" to "Workplace","tempat asal" to "Place of origin","bahasa" to "Language","gaya jawapan" to "Response style","penulisan" to "Writing","projek utama" to "Main project","projek peribadi" to "Personal project","age" to "Age","location" to "Location","residence" to "Residence","occupation" to "Occupation","personal_project" to "Personal project","personal_project_name" to "Personal project","response_preference" to "Response preference","interests" to "Interests")
    val extracted=setOf("Pengetahuan Provider","Keputusan dan Cadangan","Dapatan Penyelidikan","Konteks Perbualan")
    return AksaraMemoryProfile.sections(notes,english).map{section->
        val entries=section.entries.map{entry->
            if(!entry.contains(": ")||section.title=="Nota Pemilik"||section.title in extracted)entry else {
                val field=entry.substringBefore(": ")
                val value=entry.substringAfter(": ")
                val label=if(english)labels[field.lowercase(java.util.Locale.ROOT)]?:field.replace('_',' ').replaceFirstChar{it.uppercase()} else field.replace('_',' ')
                label+": "+value
            }
        }.distinct()
        AksaraMemoryProfile.Section(if(english)titles[section.title]?:section.title else section.title,entries)
    }
}
