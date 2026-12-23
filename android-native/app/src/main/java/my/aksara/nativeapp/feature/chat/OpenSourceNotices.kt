package my.aksara.nativeapp.feature.chat

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*

internal data class OpenSourceApplication(val name:String,val origin:String,val license:String,val source:String)

/** The applications inside Aksara and the exact source each was built from. */
internal val OpenSourceApplications=listOf(
    OpenSourceApplication("Mochy","Mochy Music contributors","GPL-3.0","https://github.com/realidkroo/mochy-music/tree/2f5b168ebb3bd595570271712cf32a6af675c806"),
    OpenSourceApplication("Stream","NewPipe contributors","GPL-3.0-or-later","https://github.com/TeamNewPipe/NewPipe/tree/da0f329abcd316aa57122bc96034376ab0a8926f"),
    OpenSourceApplication("Editor","Concat contributors","AGPL-3.0-or-later","https://github.com/jub0t/concat/tree/08b59d72020972f5a4b31b2aa9c2ca268c5fdb25"),
    OpenSourceApplication("OpenHikes","Copyright (c) 2026 Zsombor Rajki","MIT","https://github.com/zsomborrajki/openhikes/tree/84f9fcb401072cc568931c92c12e584423ea5f62"),
    OpenSourceApplication("Episteme Reader","Episteme contributors","AGPL-3.0-only","https://github.com/Aryan-Raj3112/episteme/tree/0e5537f2acfe8488b6413c2df6b86b5302876d18"),
    OpenSourceApplication("Warden","Warden contributors","GPL-3.0","https://github.com/sammyZi/warden/tree/cbdff3c7eb98589beb33b0b34bfa16508bc18ac4"),
)
private const val AKSARA_SOURCE="https://github.com/AksaraAgenticAI/MigrationAksaraCode"

/** Licence, warranty and source notices that the GPL and AGPL require an interactive application to show. */
@Composable internal fun OpenSourceNotices(){
    val context=LocalContext.current
    fun open(url:String)=runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,url.toUri()))}
    var reading by remember{mutableStateOf<String?>(null)}
    val text by produceState("",reading){
        value=reading?.let{file->withContext(Dispatchers.IO){context.assets.open("licenses/$file").bufferedReader().use{it.readText()}}}.orEmpty()
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        AksaraText(uiLabel("Aksara is free software under the GNU AGPL 3.0. You may use, study, change and share it under that licence. It comes with no warranty.",
            "Aksara ialah perisian bebas di bawah GNU AGPL 3.0. Anda boleh menggunakan, mengkaji, mengubah dan berkongsi mengikut lesen itu. Tiada jaminan diberikan."),size=12f,line=18f)
        AksaraButton(uiLabel("Aksara source code","Kod sumber Aksara"),{open(AKSARA_SOURCE)},Modifier.fillMaxWidth(),height=38.dp)
        for(app in OpenSourceApplications){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Column(Modifier.weight(1f)){
                    AksaraText(app.name,size=13f,line=18f,weight=600)
                    AksaraText(app.origin+" · "+app.license,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                }
                AksaraButton(uiLabel("Source","Sumber"),{open(app.source)},height=36.dp)
            }
        }
        AksaraText(uiLabel("Stream and Editor are modified versions of NewPipe and Concat. They are not made or endorsed by those projects.",
            "Stream dan Editor ialah versi NewPipe dan Concat yang diubah suai. Ia bukan buatan atau disahkan oleh projek tersebut."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
        AksaraText(uiLabel("Maps: © OpenStreetMap contributors, OpenFreeMap, © OpenMapTiles. Weather and elevation: Open-Meteo. IP locations: DB-IP.",
            "Peta: © penyumbang OpenStreetMap, OpenFreeMap, © OpenMapTiles. Cuaca dan ketinggian: Open-Meteo. Lokasi IP: DB-IP."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
        for((label,file) in listOf("GNU AGPL 3.0" to "AGPL-3.0.txt","GNU GPL 3.0" to "GPL-3.0.txt","OpenHikes · MIT" to "OpenHikes-MIT.txt",uiLabel("Other components","Komponen lain") to "THIRD-PARTY-LICENSES.txt")){
            AksaraButton(label,{reading=if(reading==file)null else file},Modifier.fillMaxWidth(),height=36.dp)
            // One text node per paragraph group keeps a long licence scrollable without a single huge layout.
            if(reading==file)text.chunked(4000).forEach{AksaraText(it,size=10f,line=14f,color=AksaraUnifiedGlass.secondary)}
        }
    }
}
