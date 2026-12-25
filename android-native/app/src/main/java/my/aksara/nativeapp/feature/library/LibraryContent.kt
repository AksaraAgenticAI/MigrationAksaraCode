package my.aksara.nativeapp.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.card.CardArt
import my.aksara.nativeapp.feature.card.CardContent
import my.aksara.nativeapp.feature.card.PoemCardDialog
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import org.json.JSONArray
import org.json.JSONObject

/** Avoid indexing an empty novel after a failed asset load or while loading. */
internal fun novelIndexOrNull(requested:Int,sectionCount:Int):Int? =
    if(sectionCount<=0) null else requested.coerceIn(0,sectionCount-1)

private data class Poem(val id:Int,val title:String,val lines:List<String>)
private data class Section(val title:String,val paragraphs:List<String>)

/** Puisi Gaya Bebas: a shelf of drawn covers, and one page per poem. */
@Composable internal fun PoetryLibrary(onClose:()->Unit,initialPoemId:Int=-1) {
    val context=LocalContext.current.applicationContext
    var poems by remember{mutableStateOf<List<Poem>?>(null)}
    var query by rememberSaveable{mutableStateOf("")}
    var selected by rememberSaveable(initialPoemId){mutableIntStateOf(initialPoemId)}
    val shelf=rememberSaveable(saver=LazyGridState.Saver){LazyGridState()}
    LaunchedEffect(Unit){
        poems=try{
            withContext(Dispatchers.IO){
                val raw=context.assets.open("karya-index.json").bufferedReader().use{it.readText()}
                val list=JSONArray(raw)
                (0 until list.length()).map{list.getJSONObject(it)}.filterNot {
                    it.optString("title").equals("ANTARA CAHAYA DAN GELAP",ignoreCase=true)
                }.map{p->
                    val lines=p.optJSONArray("lines")?:JSONArray()
                    Poem(p.optInt("id"),p.getString("title"),(0 until lines.length()).map{lines.optString(it)})
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    val all=poems.orEmpty()
    val open=all.indexOfFirst{it.id==selected}
    var card by remember{mutableStateOf(false)}
    fun back(){if(open>=0)selected=-1 else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=Dp.Unspecified,border=Color.Transparent,expanded=true){
        BackHandler(enabled=open>=0){back()}
        Column(Modifier.fillMaxSize()){
            EditorialHeader("Puisi Gaya Bebas",{back()},Modifier.padding(horizontal=8.dp),closeModal=open<0){
                if(open>=0)EditorialAction("image",uiLabel("Make a picture card","Buat kad gambar"),{card=true},Modifier.testTag("poem-card"))
            }
            if(open>=0)PoemPage(all[open],all.getOrNull(open-1),all.getOrNull(open+1)){selected=it.id}
            else PoemShelf(poems,query,{query=it.take(100)},shelf){selected=it.id}
        }
        if(card&&open>=0)PoemCardDialog(CardContent(all[open].lines.joinToString("\n"),poemCoverTitle(all[open].title),art=CardArt.Poem(all[open].id))){card=false}
    }
}

@Composable private fun PoemShelf(poems:List<Poem>?,query:String,onQuery:(String)->Unit,state:LazyGridState,onOpen:(Poem)->Unit) {
    val wanted=query.trim()
    val visible=remember(poems,wanted){
        poems.orEmpty().filter{wanted.isEmpty()||it.title.contains(wanted,true)||it.lines.any{line->line.contains(wanted,true)}}
    }
    BoxWithConstraints(Modifier.fillMaxSize()){
        val columns=bookshelfColumns(maxWidth.value-32f)
        val hero=editorialHeroHeight(maxWidth.value-32f,maxHeight.value).dp
        val full:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
        LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize(),state=state,contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),
            horizontalArrangement=Arrangement.spacedBy(14.dp),verticalArrangement=Arrangement.spacedBy(18.dp)){
            if(wanted.isEmpty())item(key="hero",span=full){
                Box(Modifier.fillMaxWidth().height(hero).clip(RoundedCornerShape(24.dp))){
                    MoonlitSeaArtwork(Modifier.fillMaxSize())
                    AksaraText("Shaiful Ridhwan",Modifier.align(Alignment.BottomStart).padding(18.dp),size=16f,line=22f,weight=600,color=Color(0xFFF7F0E6))
                }
            }
            item(key="search",span=full){AksaraGlobalSearchField(query,onQuery,contentDescription=uiLabel("Search works","Cari karya"))}
            if(wanted.isEmpty()&&visible.isNotEmpty())item(key="section",span=full){EditorialSection(uiLabel("Explore Poems","Terokai Puisi"))}
            items(visible,key={it.id}){poem->
                Column(Modifier.fillMaxWidth().aksaraBouncyClick{onOpen(poem)},verticalArrangement=Arrangement.spacedBy(8.dp)){
                    PoemCover(poem.id,poem.title,Modifier.fillMaxWidth().aspectRatio(2f/3f).clip(RoundedCornerShape(12.dp)))
                    // The poem's own opening line, cut by the shelf and never paraphrased.
                    poem.lines.firstOrNull{it.isNotBlank()}?.let{AksaraText(it,size=12f,line=17f,color=AksaraUnifiedGlass.secondary,family=FontFamily.Serif,maxLines=2,overflow=TextOverflow.Ellipsis)}
                }
            }
            if(poems==null)item(key="loading",span=full){AksaraText(uiLabel("Loading…","Memuatkan…"),size=13f,color=AksaraUnifiedGlass.secondary)}
            else if(poems.isEmpty())item(key="error",span=full){AksaraText(uiLabel("Unable to load the original work.","Naskhah asal tidak dapat dimuatkan."),size=13f,color=AksaraSemanticColour.error)}
            else if(visible.isEmpty())item(key="empty",span=full){AksaraText(uiLabel("No matching works.","Tiada karya sepadan."),size=13f,color=AksaraUnifiedGlass.secondary)}
        }
    }
}

@Composable private fun PoemPage(poem:Poem,previous:Poem?,next:Poem?,onOpen:(Poem)->Unit) {
    val design=remember(poem.id){poemCover(poem.id)}
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter){
        val banner=(editorialHeroHeight(maxWidth.value-32f,maxHeight.value)*.86f).dp
        Column(Modifier.widthIn(max=720.dp).fillMaxSize().verticalScroll(key(poem.id){rememberScrollState()}).padding(start=16.dp,end=16.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Box(Modifier.fillMaxWidth().heightIn(min=banner).clip(RoundedCornerShape(24.dp))){
                Canvas(Modifier.matchParentSize()){
                    drawPoemSky(design,Offset(size.width*.74f,size.height*.42f),minOf(size.width*.2f,size.height*.3f),.6f)
                    drawRect(Brush.verticalGradient(.3f to Color.Transparent,1f to Color.Black.copy(alpha=.5f)))
                }
                AksaraText(poem.title,Modifier.align(Alignment.BottomStart).padding(start=18.dp,end=18.dp,top=84.dp,bottom=18.dp).semantics{heading()},
                    size=20f,line=28f,weight=600,color=Color(0xFFF7F0E6),family=FontFamily.Serif)
            }
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=22.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                SelectionContainer{AksaraText(poem.lines.joinToString("\n"),Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=22.dp),size=16f,line=29f,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif,readable=true)}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                AksaraButton(uiLabel("Previous","Sebelum"),{previous?.let(onOpen)},Modifier.weight(1f),height=44.dp,enabled=previous!=null)
                AksaraButton(uiLabel("Next","Seterusnya"),{next?.let(onOpen)},Modifier.weight(1f),height=44.dp,enabled=next!=null)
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
