package my.aksara.nativeapp.feature.library

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import org.json.JSONArray
import org.json.JSONObject

/** Avoid indexing an empty novel after a failed asset load or while loading. */
internal fun novelIndexOrNull(requested:Int,sectionCount:Int):Int? =
    if(sectionCount<=0) null else requested.coerceIn(0,sectionCount-1)

private data class Poem(val id:Int,val title:String,val lines:List<String>)
private data class Section(val title:String,val paragraphs:List<String>)

@Composable fun LibraryContent(onNavigate:(String)->Unit,initialPoemId:Int=-1) {
    val context=LocalContext.current
    var poems by remember{mutableStateOf<List<Poem>>(emptyList())}
    var error by remember{mutableStateOf<String?>(null)}
    var query by rememberSaveable{mutableStateOf("")}
    var selected by rememberSaveable(initialPoemId){mutableIntStateOf(initialPoemId)}
    LaunchedEffect(Unit){
        try{
            poems=withContext(Dispatchers.IO){
                val raw=context.assets.open("karya-index.json").bufferedReader().use{it.readText()}
                val list=JSONArray(raw)
                (0 until list.length()).map{list.getJSONObject(it)}.filterNot {
                    it.optString("title").equals("ANTARA CAHAYA DAN GELAP",ignoreCase=true)
                }.map{p->
                    val lines=p.optJSONArray("lines")?:JSONArray()
                    Poem(p.optInt("id"),p.getString("title"),(0 until lines.length()).map{lines.optString(it)})
                }
            }
        }catch(e:Exception){error=e.message?:"Arkib puisi gagal dibaca."}
    }
    Spacer(Modifier.height(14.dp))
    Spacer(Modifier.height(8.dp))
    AksaraGlobalSearchField(
        value=query,
        onValueChange={query=it.take(100)},
        modifier=Modifier.fillMaxWidth(),
        contentDescription=uiLabel("Search works","Cari karya")
    )
    if(error!=null)AksaraText(uiLabel("Unable to load the original work.","Naskhah asal tidak dapat dimuatkan."),size=11f,color=Color(0xffffaa9d))
    LaunchedEffect(poems,initialPoemId){ if(initialPoemId>=0 && query.isBlank()) poems.firstOrNull{it.id==initialPoemId}?.let{query=it.title} }
    val filtered=remember(poems,query){
        val q=query.trim().lowercase()
        if(q.isBlank())poems else poems.filter{it.title.lowercase().contains(q)||it.lines.any{line->line.lowercase().contains(q)}}
    }
    Spacer(Modifier.height(9.dp))
    filtered.forEach{poem->
        AksaraGlassSurface(Modifier.fillMaxWidth().clickable{selected=if(selected==poem.id)-1 else poem.id},radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(13.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    AksaraText(poem.title,Modifier.weight(1f),size=11.5f,weight=600)
                }
                if(selected==poem.id){
                    Spacer(Modifier.height(12.dp))
                    AksaraText(poem.lines.joinToString("\n"),size=13f,line=21f,color=AksaraUnifiedGlass.primary)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
    }
    if(filtered.isEmpty()&&error==null&&poems.isNotEmpty())AksaraText(uiLabel("No matching works.","Tiada karya sepadan."),size=12f,color=AksaraColors.muted)
}

@Composable fun NovelContent() {
    val context=LocalContext.current
    val prefs=remember{context.getSharedPreferences("aksara.reader",0)}
    var sections by remember{mutableStateOf<List<Section>>(emptyList())}
    var error by remember{mutableStateOf<String?>(null)}
    var index by rememberSaveable{mutableIntStateOf(prefs.getInt("section",0))}
    LaunchedEffect(Unit){
        try{
            sections=withContext(Dispatchers.IO){
                val raw=context.assets.open("novel-kb.json").bufferedReader().use{it.readText()}
                val rows=JSONObject(raw).getJSONArray("sections")
                (0 until rows.length()).map{rows.getJSONObject(it)}.map{section->
                    val paragraphs=section.getJSONArray("paragraphs")
                    Section(section.getString("title"),(0 until paragraphs.length()).map{paragraphs.getString(it)})
                }
            }
        }catch(e:Exception){error=e.message?:"Novel gagal dimuatkan."}
    }
    Spacer(Modifier.height(14.dp))
    AksaraText("ANTARA CAHAYA DAN GELAP",size=15f,weight=700,family=AksaraTypography.heading)
    Spacer(Modifier.height(12.dp))
    if(error!=null)AksaraText(uiLabel("Unable to load the original work.","Naskhah asal tidak dapat dimuatkan."),size=12f,color=Color(0xffffaa9d))
    if(sections.isEmpty()){
        if(error==null)AksaraText(uiLabel("Loading original manuscript…","Memuatkan naskhah asal…"),size=12f)
        // An unreadable or missing novel asset is an error, not a valid empty chapter.
        return
    }
    val safe=novelIndexOrNull(index,sections.size)?:return
    val chapter=sections[safe]
    AksaraText(uiLabel("Section ","Bahagian ")+(safe+1)+"/"+sections.size+" · "+chapter.title,size=13f,weight=600)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
        AksaraButton(uiLabel("Previous","Sebelum"),{
            index=(safe-1).coerceAtLeast(0);prefs.edit().putInt("section",index).apply()
        },Modifier.weight(1f),height=38.dp,enabled=safe>0)
        AksaraButton(uiLabel("Next","Seterusnya"),{
            index=(safe+1).coerceAtMost(sections.lastIndex);prefs.edit().putInt("section",index).apply()
        },Modifier.weight(1f),height=38.dp,enabled=safe<sections.lastIndex)
    }
    Spacer(Modifier.height(15.dp))
    chapter.paragraphs.forEach{paragraph->
        if(paragraph.isNotBlank()){
            AksaraText(paragraph,size=13.5f,line=23f,color=AksaraUnifiedGlass.primary)
            Spacer(Modifier.height(13.dp))
        }
    }
}
