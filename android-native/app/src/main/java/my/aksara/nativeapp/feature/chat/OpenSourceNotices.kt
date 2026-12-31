package my.aksara.nativeapp.feature.chat

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.today.TodayShariahReference

internal data class OpenSourceApplication(val name:String,val origin:String,val license:String,val source:String)

/** The applications inside Aksara and the exact source each was built from. */
internal val OpenSourceApplications=listOf(
    OpenSourceApplication("Mochy","Mochy Music contributors","GPL-3.0","https://github.com/realidkroo/mochy-music/tree/2f5b168ebb3bd595570271712cf32a6af675c806"),
    OpenSourceApplication("Stream","NewPipe contributors","GPL-3.0-or-later","https://github.com/TeamNewPipe/NewPipe/tree/da0f329abcd316aa57122bc96034376ab0a8926f"),
    OpenSourceApplication("Editor","Concat contributors","AGPL-3.0-or-later","https://github.com/jub0t/concat/tree/08b59d72020972f5a4b31b2aa9c2ca268c5fdb25"),
    OpenSourceApplication("Warden","Warden contributors","GPL-3.0","https://github.com/sammyZi/warden/tree/cbdff3c7eb98589beb33b0b34bfa16508bc18ac4"),
    OpenSourceApplication("Browser","Lightning Browser contributors","MPL-2.0","https://github.com/anthonycr/Lightning-Browser/tree/48b027b6c16a5faff5890925b3dbb7b270b45eb4"),
    OpenSourceApplication("Video","OpenReel Video contributors","MIT","https://github.com/Augani/openreel-video/tree/ed150e8900a6b75713d4fd57418ea132e1a0a888"),
    OpenSourceApplication("Office","GenOffice contributors","Apache-2.0","https://github.com/genspark-ai/genoffice/tree/3f26e99824ef9054ede620b407bff3f946551d61"),
    OpenSourceApplication("Learning","OpenMAIC contributors","MIT","https://github.com/THU-MAIC/OpenMAIC/tree/88d1dd039e64e31dc0c211a7acf291a6c055eb1c"),
    OpenSourceApplication("World","God’s Eye View contributors","MIT","https://github.com/bilawalsidhu/gods-eye-view/tree/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73"),
)
private fun checked(locale:Locale)=TodayShariahReference.checkedOn.format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale))

/** Whose data the Crypto page shows. Prices and status are information, never advice. */
private val DataSources=listOf(
    Triple("Natural Earth","World offline land outlines (public domain)." to "Garis daratan luar talian World (domain awam).","https://www.naturalearthdata.com/about/terms-of-use/"),
    Triple("CoinGecko","Crypto prices: Powered by CoinGecko API. Not investment advice." to "Harga kripto: Powered by CoinGecko API. Bukan nasihat pelaburan.","https://www.coingecko.com/"),
    Triple("Securities Commission Malaysia","Shariah status, checked ${checked(Locale.ENGLISH)}. It covers trading through registered exchanges." to
        "Status Syariah, disemak ${checked(Locale.forLanguageTag("ms-MY"))}. Ia meliputi dagangan melalui bursa berdaftar.",TodayShariahReference.sourceUrl),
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
        AksaraText(uiLabel("Stream, Editor and Browser are modified versions of NewPipe, Concat and Lightning Browser. They are not made or endorsed by those projects.",
            "Stream, Editor dan Browser ialah versi NewPipe, Concat dan Lightning Browser yang diubah suai. Ia bukan buatan atau disahkan oleh projek tersebut."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
        for((name,credit,link) in DataSources)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Column(Modifier.weight(1f)){
                AksaraText(name,size=13f,line=18f,weight=600)
                AksaraText(uiLabel(credit.first,credit.second),size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
            }
            AksaraButton(uiLabel("Source","Sumber"),{open(link)},height=36.dp)
        }
        AksaraText(uiLabel("Weather: Open-Meteo. IP locations: DB-IP.",
            "Cuaca: Open-Meteo. Lokasi IP: DB-IP."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
        for((label,file) in listOf("GNU AGPL 3.0" to "AGPL-3.0.txt","GNU GPL 3.0" to "GPL-3.0.txt","Mozilla Public License 2.0" to "MPL-2.0.txt",uiLabel("Explore ports","Port Explore") to "EXPLORE-PORTS.txt",uiLabel("Other components","Komponen lain") to "THIRD-PARTY-LICENSES.txt")){
            AksaraButton(label,{reading=if(reading==file)null else file},Modifier.fillMaxWidth(),height=36.dp)
            // One text node per paragraph group keeps a long licence scrollable without a single huge layout.
            if(reading==file)text.chunked(4000).forEach{AksaraText(it,size=10f,line=14f,color=AksaraUnifiedGlass.secondary)}
        }
    }
}
