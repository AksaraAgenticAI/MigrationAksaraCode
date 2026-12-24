package my.aksara.nativeapp.feature.library

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

/** Scrolls by itself: the caller gives it a bounded height. */
@Composable fun LibraryContent(onNavigate:(String)->Unit,initialPoemId:Int=-1,modifier:Modifier=Modifier) {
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
        }catch(e:Exception){error=e.message?:"The poem archive could not be read."}
    }
    LaunchedEffect(poems,initialPoemId){ if(initialPoemId>=0 && query.isBlank()) poems.firstOrNull{it.id==initialPoemId}?.let{query=it.title} }
    val filtered=remember(poems,query){
        val q=query.trim().lowercase()
        if(q.isBlank())poems else poems.filter{it.title.lowercase().contains(q)||it.lines.any{line->line.lowercase().contains(q)}}
    }
    BoxWithConstraints(modifier.fillMaxWidth()){
        val columns=readingColumns(maxWidth.value)
        LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize(),contentPadding=PaddingValues(top=8.dp,bottom=18.dp),
            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            item(key="search",span={GridItemSpan(maxLineSpan)}){
                AksaraGlobalSearchField(
                    value=query,
                    onValueChange={query=it.take(100)},
                    modifier=Modifier.fillMaxWidth(),
                    contentDescription=uiLabel("Search works","Cari karya")
                )
            }
            item(key="collection",span={GridItemSpan(maxLineSpan)}){Column(Modifier.fillMaxWidth().padding(top=10.dp,bottom=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                AksaraText("Puisi Gaya Bebas",size=24f,line=31f,weight=600,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif)
                AksaraText("Shaiful Ridhwan",size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
            }}
            if(error!=null)item(key="error",span={GridItemSpan(maxLineSpan)}){AksaraText(uiLabel("Unable to load the original work.","Naskhah asal tidak dapat dimuatkan."),size=12f,color=AksaraSemanticColour.error)}
            // An open poem takes the full width; closing it returns the reader to the same place in the index.
            items(filtered,key={it.id},span={poem->GridItemSpan(if(selected==poem.id)maxLineSpan else 1)}){poem->
                PoemCard(poem,selected==poem.id){selected=if(selected==poem.id)-1 else poem.id}
            }
            if(filtered.isEmpty()&&error==null&&poems.isNotEmpty())item(key="empty",span={GridItemSpan(maxLineSpan)}){AksaraText(uiLabel("No matching works.","Tiada karya sepadan."),size=13f,color=AksaraColors.muted)}
        }
    }
}

@Composable private fun PoemCard(poem:Poem,open:Boolean,onToggle:()->Unit){
    val state=if(open)uiLabel("Open","Dibuka") else uiLabel("Closed","Ditutup")
    AksaraGlassSurface(Modifier.fillMaxWidth().clickable(onClick=onToggle).semantics{stateDescription=state},radius=20.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(horizontal=if(open)22.dp else 18.dp,vertical=if(open)24.dp else 16.dp),horizontalAlignment=if(open)Alignment.CenterHorizontally else Alignment.Start){
            AksaraText(poem.title,size=if(open)19f else 14.5f,line=if(open)27f else 20f,weight=600,color=AksaraUnifiedGlass.primary,
                family=if(open)FontFamily.Serif else FluidityTypography.body,textAlign=if(open)TextAlign.Center else TextAlign.Start)
            if(open){
                Spacer(Modifier.height(20.dp))
                SelectionContainer{AksaraText(poem.lines.joinToString("\n"),Modifier.widthIn(max=560.dp),size=17f,line=29f,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif,readable=true)}
            }else{
                Spacer(Modifier.height(6.dp))
                // The poem's own opening lines, cut by the card and never paraphrased.
                AksaraText(poem.lines.filter{it.isNotBlank()}.take(2).joinToString("\n"),size=15f,line=22f,color=AksaraUnifiedGlass.secondary,family=FontFamily.Serif,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
    }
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
        }catch(e:Exception){error=e.message?:"The novel could not be loaded."}
    }
    Spacer(Modifier.height(14.dp))
    AksaraText("ANTARA CAHAYA DAN GELAP",size=23f,line=31f,weight=600,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif)
    Spacer(Modifier.height(12.dp))
    if(error!=null)AksaraText(uiLabel("Unable to load the original work.","Naskhah asal tidak dapat dimuatkan."),size=12f,color=AksaraSemanticColour.error)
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
            AksaraText(paragraph,Modifier.widthIn(max=620.dp),size=17f,line=28f,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif,readable=true)
            Spacer(Modifier.height(13.dp))
        }
    }
}
