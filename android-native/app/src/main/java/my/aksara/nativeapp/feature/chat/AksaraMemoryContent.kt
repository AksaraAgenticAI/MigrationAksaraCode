package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraMemoryContent(state:ChatState,onMemory:(Boolean,String)->Unit){
    val sections=remember(state.memoryNotes){AksaraMemoryProfile.sections(state.memoryNotes)}
    var editing by remember{mutableStateOf(false)}
    var draft by remember(state.memoryNotes){mutableStateOf(state.memoryNotes)}
    val editable=state.loaded&&!state.busy&&state.memoryEnabled
    AksaraText("Ringkasan Memori",size=17f,weight=700,family=AksaraTypography.heading)
    AksaraText(if(!state.loaded)"Memuatkan memori" else if(state.memoryEnabled)"Memori aktif · "+sections.sumOf{it.entries.size}+" entri tersimpan" else "Memori tidak aktif",size=11f,color=AksaraColors.gold)
    AksaraText("Berdasarkan nota tersimpan dan kenyataan jelas daripada chat. Ringkasan dikemas kini apabila memori berubah; bukan profil rekaan atau keseluruhan arkib.",size=11f,line=16f,color=AksaraColors.muted)
    if(state.loaded&&sections.isEmpty())AksaraText("Belum ada maklumat tersimpan. Contoh: Nama aku ialah …, projek utama aku ialah …, aku lebih suka jawapan ringkas.",size=12f,line=18f)
    sections.forEach{section->
        Spacer(Modifier.height(8.dp))
        AksaraText(section.title,size=15f,weight=700,family=AksaraTypography.heading)
        section.entries.forEach{entry->AksaraText(entry,size=12f,line=18f)}
    }
    Spacer(Modifier.height(8.dp))
    if(editing){
        AksaraText("Edit nota sebenar. Buang baris yang tidak lagi tepat; format entri sedia ada boleh dikekalkan.",size=11f,line=16f,color=AksaraColors.muted)
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=130.dp,max=280.dp),radius=13.dp){
            BasicTextField(draft,{draft=it.take(8000)},Modifier.fillMaxWidth().padding(10.dp),textStyle=AksaraTypography.style(12f,17f),cursorBrush=SolidColor(AksaraColors.gold))
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton("Batal",{draft=state.memoryNotes;editing=false},Modifier.weight(1f),height=36.dp)
            AksaraButton("Simpan",{onMemory(state.memoryEnabled,draft);editing=false},Modifier.weight(1f),height=36.dp,enabled=editable)
        }
    }else AksaraButton("Edit memori",{draft=state.memoryNotes;editing=true},Modifier.fillMaxWidth(),height=36.dp,enabled=editable)
}
