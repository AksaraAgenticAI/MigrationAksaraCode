package my.aksara.nativeapp.feature.library

import my.aksara.nativeapp.feature.writing.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.shape.CircleShape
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

/** [id] is the number of a poem of the collection, or the document of one that was written on this phone. */
private data class Poem(val id:String,val cover:Int,val title:String,val lines:List<String>,val own:Boolean=false) {
    val name get()=if(own)title else poemCoverTitle(title)
}
private data class Section(val title:String,val paragraphs:List<String>)

/** Puisi Gaya Bebas: a shelf of drawn covers, one page per poem, and a sheet of paper for the person's own. */
@Composable internal fun PoetryLibrary(onClose:()->Unit,initialPoemId:Int=-1) {
    val context=LocalContext.current.applicationContext
    var collection by remember{mutableStateOf<List<Poem>?>(null)}
    var query by rememberSaveable{mutableStateOf("")}
    var selected by rememberSaveable(initialPoemId){mutableStateOf(initialPoemId.takeIf{it>=0}?.toString())}
    val shelf=rememberSaveable(saver=LazyGridState.Saver){LazyGridState()}
    // The Typewriter with a shelf of its own: what is open there is not open here.
    val paper=viewModel<WritingViewModel>(key="poems")
    LifecycleEventEffect(Lifecycle.Event.ON_STOP){paper.flush()}
    LaunchedEffect(Unit){
        paper.refresh()
        collection=try{
            withContext(Dispatchers.IO){
                val raw=context.assets.open("karya-index.json").bufferedReader().use{it.readText()}
                val list=JSONArray(raw)
                (0 until list.length()).map{list.getJSONObject(it)}.filterNot {
                    it.optString("title").equals("ANTARA CAHAYA DAN GELAP",ignoreCase=true)
                }.map{p->
                    val lines=p.optJSONArray("lines")?:JSONArray()
                    Poem(p.optInt("id").toString(),p.optInt("id"),p.getString("title"),(0 until lines.length()).map{lines.optString(it)})
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    val untitled=uiLabel("Untitled","Tanpa tajuk")
    val covers=remember(paper.shelf){ownPoemCovers(paper.shelf?.documents.orEmpty().filter{it.poem}.sortedWith(compareBy({it.created},{it.id})).map{it.id})}
    fun WritingDocument.asPoem()=Poem(id,covers[id]?:ownPoemCovers(listOf(id)).getValue(id),displayTitle(untitled),WritingText.plain(sheets).trim().lines(),own=true)
    val own=remember(paper.shelf,untitled){paper.shelf?.documents.orEmpty().filter{it.poem&&it.written}.map{it.asPoem()}}
    val poems=collection?.let{own+it}
    val open=poems.orEmpty().indexOfFirst{it.id==selected}
    val draft=paper.document
    // Words from a request: the poem of that name, or else a search for them.
    val asked=my.aksara.nativeapp.feature.chat.ExploreLaunch.words[my.aksara.nativeapp.feature.dashboard.DashboardModules.LITERATURE_ROUTE]
    LaunchedEffect(asked,poems!=null){
        if(asked!=null&&poems!=null&&paper.document==null){
            val named=poems.singleOrNull{it.title.equals(asked,true)}?.id
            selected=named;query=if(named==null)asked.take(100) else ""
            my.aksara.nativeapp.feature.chat.ExploreLaunch.words.remove(my.aksara.nativeapp.feature.dashboard.DashboardModules.LITERATURE_ROUTE)
        }
    }
    var card by remember{mutableStateOf<Poem?>(null)}
    var renaming by rememberSaveable{mutableStateOf(false)}
    var deleting by rememberSaveable{mutableStateOf(false)}
    /** A sheet that stayed empty is not kept. */
    fun put(){draft?.let{if(it.written)paper.close() else paper.delete(it.id)}}
    fun back(){if(draft!=null)put() else if(open>=0)selected=null else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=Dp.Unspecified,border=Color.Transparent,expanded=true){
        BackHandler(enabled=(open>=0||draft!=null)&&my.aksara.nativeapp.core.design.LocalFluidPage.current?.live!=false){back()}
        if(draft!=null)TypewriterEditor(paper,draft,uiLabel("New Poem","Puisi Baharu"),onBack={back()},onRename={renaming=true},onExport=null){
            PoemDraftActions(draft.asPoem(),draft.written,onAdd={selected=draft.id;put()},onShare={paper.flush();card=draft.asPoem()})
        } else Column(Modifier.fillMaxSize()){
            val poem=poems?.getOrNull(open)
            EditorialHeader("Puisi Gaya Bebas",{back()},Modifier.padding(horizontal=8.dp),closeModal=poem==null){
                if(poem?.own==true){
                    EditorialAction("pencil",uiLabel("Edit this poem","Sunting puisi ini"),{paper.open(poem.id)},Modifier.testTag("poem-edit"))
                    EditorialAction("trash",uiLabel("Delete this poem","Padam puisi ini"),{deleting=true})
                }
            }
            if(poem!=null){
                PoemPage(poem,Modifier.weight(1f))
                PoemBar(poems.getOrNull(open-1),poems.getOrNull(open+1),onShare={card=poem}){selected=it.id}
            }
            else PoemShelf(poems,query,{query=it.take(100)},shelf,onWrite={paper.create(poem=true)}){selected=it.id}
        }
        card?.let{poem->PoemCardDialog(CardContent(poem.lines.joinToString("\n"),poem.name,art=CardArt.Poem(poem.cover))){card=null}}
    }
    if(renaming&&draft!=null)RenameDialog(draft.title,draft.displayTitle(untitled),{renaming=false}){paper.rename(draft.id,it);renaming=false}
    if(deleting)poems?.getOrNull(open)?.takeIf{it.own}?.let{poem->
        AksaraGlassAlertDialog({deleting=false},title={AksaraText(uiLabel("Delete this poem?","Padam puisi ini?"),size=17f,weight=600)},
            text={AksaraText("“"+poem.title+"” "+uiLabel("will be removed from this phone. This cannot be undone.","akan dipadam daripada telefon ini. Tindakan ini tidak boleh dibatalkan."),size=14f,line=21f)},
            confirmButton={AksaraButton(uiLabel("Delete","Padam"),{deleting=false;selected=null;paper.delete(poem.id)},Modifier.padding(start=8.dp),contentColor=AksaraSemanticColour.error)},
            dismissButton={AksaraButton(uiLabel("Cancel","Batal"),{deleting=false})})
    }
    WritingProblemDialog(paper)
}

private val WritingDocument.written get()=sheets.any{WritingText.clean(it).isNotBlank()}

@Composable private fun PoemDraftActions(poem:Poem,written:Boolean,onAdd:()->Unit,onShare:()->Unit) {
    Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=4.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            Row(Modifier.fillMaxWidth().padding(10.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                val design=remember(poem.id){poemCover(poem.cover)}
                Canvas(Modifier.size(40.dp,60.dp).clip(RoundedCornerShape(7.dp))){drawPoemSky(design,Offset(size.width*.5f,size.height*.45f),size.width*.3f)}
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    AksaraText(uiLabel("Its cover","Kulitnya"),size=13.5f,line=18f,weight=600,color=AksaraUnifiedGlass.primary)
                    AksaraText(uiLabel("Drawn for this poem. It stays the same.","Dilukis untuk puisi ini. Ia tidak berubah."),size=11.5f,line=16f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraButton(uiLabel("Add to Library","Tambah ke Pustaka"),onAdd,Modifier.weight(1f).testTag("poem-add"),height=48.dp,enabled=written)
            AksaraButton(uiLabel("Share","Kongsi"),onShare,Modifier.weight(1f).testTag("poem-card"),height=48.dp,enabled=written)
        }
        AksaraText(uiLabel("Only on this phone until you share it. Included in Backup with your drafts.","Hanya dalam telefon ini sehingga anda kongsi. Termasuk dalam Backup bersama draf anda."),
            Modifier.fillMaxWidth(),size=11f,line=15f,color=AksaraUnifiedGlass.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Always within reach, however long the poem is. */
@Composable private fun PoemBar(previous:Poem?,next:Poem?,onShare:()->Unit,onOpen:(Poem)->Unit) {
    AksaraGlassSurface(Modifier.padding(start=12.dp,end=12.dp,top=6.dp,bottom=12.dp).fillMaxWidth().height(56.dp).testTag("poem-bar"),radius=999.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Row(Modifier.fillMaxSize().padding(5.dp),verticalAlignment=Alignment.CenterVertically){
            PoemBarAction("arrow-left",uiLabel("Previous","Sebelum"),Modifier.weight(1f),previous!=null){previous?.let(onOpen)}
            PoemBarAction("share",uiLabel("Share","Kongsi"),Modifier.weight(1f).clip(CircleShape).background(AksaraUnifiedGlass.primary.copy(alpha=.14f)).testTag("poem-card"),true,onClick=onShare)
            PoemBarAction("forward",uiLabel("Next","Seterusnya"),Modifier.weight(1f),next!=null,last=true){next?.let(onOpen)}
        }
    }
}
@Composable private fun PoemBarAction(icon:String,label:String,modifier:Modifier,enabled:Boolean,last:Boolean=false,onClick:()->Unit) {
    val ink=AksaraUnifiedGlass.primary.copy(alpha=if(enabled)1f else .45f)
    Row(modifier.fillMaxHeight().aksaraBouncyClick(enabled=enabled,onClick=onClick).semantics(mergeDescendants=true){},Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally),Alignment.CenterVertically){
        if(!last)AksaraIcon(icon,Modifier.size(17.dp),ink)
        AksaraText(label,size=13.5f,line=18f,weight=600,color=ink,maxLines=1)
        if(last)AksaraIcon(icon,Modifier.size(17.dp),ink)
    }
}

@Composable private fun PoemShelf(poems:List<Poem>?,query:String,onQuery:(String)->Unit,state:LazyGridState,onWrite:()->Unit,onOpen:(Poem)->Unit) {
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
            if(wanted.isEmpty()&&poems!=null)item(key="write"){WritePoemTile(onWrite)}
            items(visible,key={it.id}){poem->
                Column(Modifier.fillMaxWidth().aksaraBouncyClick{onOpen(poem)},verticalArrangement=Arrangement.spacedBy(8.dp)){
                    PoemCover(poem.cover,poem.title,Modifier.fillMaxWidth().aspectRatio(2f/3f).clip(RoundedCornerShape(12.dp)),asWritten=poem.own)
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

@Composable private fun WritePoemTile(onWrite:()->Unit) {
    val label=uiLabel("Write Your Own Poem","Tulis Puisi Sendiri")
    Column(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onWrite).semantics(mergeDescendants=true){}.testTag("poem-write"),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraGlassSurface(Modifier.fillMaxWidth().aspectRatio(2f/3f),radius=12.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            AksaraIcon("pencil",Modifier.align(Alignment.Center).padding(bottom=36.dp).size(38.dp),AksaraUnifiedGlass.primary)
            AksaraText(label,Modifier.align(Alignment.BottomStart).padding(9.dp),size=12.5f,line=16f,weight=600,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif)
        }
        AksaraText(uiLabel("Keep it here or share it","Simpan di sini atau kongsi"),size=12f,line=17f,color=AksaraUnifiedGlass.secondary,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@Composable private fun PoemPage(poem:Poem,modifier:Modifier) {
    val design=remember(poem.id){poemCover(poem.cover)}
    BoxWithConstraints(modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter){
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
