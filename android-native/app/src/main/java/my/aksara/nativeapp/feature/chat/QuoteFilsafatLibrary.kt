package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.library.*

/** Shelf order of the eight sourced categories, each with its own drawn motif and cloth. */
private val wisdomShelves=listOf(
    Triple("Stoicism",EditorialMotif.COLUMNS,0xFF39424C),
    Triple("Existentialism",EditorialMotif.HORIZON,0xFF5A2A2C),
    Triple("Absurdism",EditorialMotif.SPIRAL,0xFF4B3A2E),
    Triple("Islamic Philosophy",EditorialMotif.STAR,0xFF24484C),
    Triple("Eastern Philosophy",EditorialMotif.ENSO,0xFF2E4238),
    Triple("Classical Philosophy",EditorialMotif.MEANDER,0xFF6A4534),
    Triple("Modern Philosophy",EditorialMotif.PRISM,0xFF303030),
    Triple("Philosophy of Love",EditorialMotif.ORBITS,0xFF46344A)
)

/** One of the packaged quotes, changing with the calendar day; never generated text. */
internal fun quoteOfDay(count:Int,epochDay:Long):Int = if(count<=0)-1 else Math.floorMod(epochDay*131L+17L,count.toLong()).toInt()

@Composable private fun WisdomShelf(name:String,motif:EditorialMotif,cloth:Long,onClick:()->Unit){
    Box(Modifier.fillMaxWidth().height(132.dp).aksaraBouncyClick(onClick=onClick).clip(RoundedCornerShape(20.dp)).background(Color(cloth))){
        Canvas(Modifier.matchParentSize()){
            drawEditorialMotif(motif,Color(0xFFF1E9DC).copy(alpha=.42f),Offset(size.width*.8f,size.height*.42f),minOf(size.width*.3f,size.height*.44f))
            drawRect(Brush.verticalGradient(.35f to Color.Transparent,1f to Color.Black.copy(alpha=.34f)))
        }
        AksaraText(name,Modifier.align(Alignment.BottomStart).padding(14.dp),size=15f,line=19f,weight=650,color=Color(0xFFF7F0E6))
    }
}

@Composable private fun WisdomQuote(quote:PhilosophyQuote,enabled:Boolean,large:Boolean,onSelect:(String)->Unit){
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=enabled){onSelect(quote.question)},radius=22.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=if(large)24.dp else 18.dp),verticalArrangement=Arrangement.spacedBy(if(large)16.dp else 12.dp)){
            AksaraText(quote.translation,size=if(large)23f else 17f,line=if(large)32f else 25.5f,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif,readable=true)
            Column(verticalArrangement=Arrangement.spacedBy(1.dp)){
                AksaraText(quote.author,size=12f,line=17f,weight=600,color=AksaraUnifiedGlass.primary)
                AksaraText(quote.work,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
            }
        }
    }
}

@Composable internal fun QuoteFilsafatLibrary(onClose:()->Unit,enabled:Boolean,onSelect:(String)->Unit){
    val context=LocalContext.current.applicationContext
    var search by rememberSaveable{mutableStateOf("")}
    var category by rememberSaveable{mutableStateOf<String?>(null)}
    val quotes by produceState<List<PhilosophyQuote>?>(null,context){
        value=try{withContext(Dispatchers.IO){loadPhilosophyQuotes(context)}}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    val groups=remember(quotes){quotes.orEmpty().groupBy{it.category}}
    val visible=remember(quotes,search,category){quotes.orEmpty().filter{(category==null||it.category==category)&&(search.isBlank()||listOf(it.author,it.work,it.translation).any{v->v.contains(search,true)})}}
    val today=remember{java.time.LocalDate.now().toEpochDay()}
    fun back(){if(category!=null){category=null;search=""}else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent,expanded=true){
        BackHandler(enabled=category!=null){back()}
        Column(Modifier.fillMaxSize()){
            EditorialHeader(category?:"Words of Wisdom",{back()},Modifier.padding(horizontal=8.dp),closeModal=category==null)
            BoxWithConstraints(Modifier.fillMaxSize()){
                val shelves=category==null&&search.isBlank()
                val columns=if(shelves)(maxWidth.value/190f).toInt().coerceIn(1,4) else readingColumns(maxWidth.value)
                val list=rememberSaveable(category,saver=LazyGridState.Saver){LazyGridState()}
                LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),
                    horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    item(key="search",span={GridItemSpan(maxLineSpan)}){AksaraGlobalSearchField(search,{search=it},contentDescription="Search quotes")}
                    if(shelves){
                        quotes?.getOrNull(quoteOfDay(quotes.orEmpty().size,today))?.let{quote->
                            item(key="day",span={GridItemSpan(maxLineSpan)}){Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                                EditorialSection(uiLabel("Today's Reflection","Renungan Hari Ini"))
                                WisdomQuote(quote,enabled,large=true,onSelect=onSelect)
                            }}
                        }
                        item(key="shelves",span={GridItemSpan(maxLineSpan)}){EditorialSection(uiLabel("Schools of thought","Aliran pemikiran"),Modifier.padding(top=8.dp))}
                        items(wisdomShelves.filter{it.first in groups},key={it.first}){(name,motif,cloth)->WisdomShelf(name,motif,cloth){category=name}}
                    }else items(visible,key={it.question}){quote->WisdomQuote(quote,enabled,large=false,onSelect=onSelect)}
                    if(quotes==null)item(key="loading",span={GridItemSpan(maxLineSpan)}){AksaraText(uiLabel("Loading…","Memuatkan…"),size=13f,color=AksaraUnifiedGlass.secondary)}
                    else if(visible.isEmpty())item(key="empty",span={GridItemSpan(maxLineSpan)}){AksaraText(uiLabel("No quotes available","Tiada petikan tersedia"),size=13f,color=AksaraUnifiedGlass.secondary)}
                }
            }
        }
    }
}


/** Display-only grouping of the existing authored chapters; never send a chat turn. */
internal val beyondTheCodeGroups = linkedMapOf(
    "What is Aksara?" to listOf(0,3,23,25,26),
    "The Developer" to listOf(1),
    "The Coder Poet" to listOf(28),
    "The Philosophy" to listOf(2,27),
    "The Architecture" to (4..22).toList(),
    "The Journey" to listOf(24),
    "The Vision" to listOf(29)
)

internal val beyondTheCodeChapterTitles = listOf(
    "Who Am I?",
    "The Developer Behind Aksara",
    "Why One Application?",
    "What Can I Do?",
    "Why Multiple AI Models?",
    "BYOK & Hybrid AI",
    "ChatGPT Integration",
    "Free Fallback",
    "Offline Intelligence",
    "Thinking Modes",
    "Chat Context",
    "What Memory Stores",
    "Dreaming Memory",
    "Knowledge Graph & Embeddings",
    "Memory Control",
    "What Is Cortex?",
    "Chat vs. Code",
    "OpenCode & Hermes Agent",
    "Ubuntu on Android",
    "Coding Workflow",
    "Native System Bridge",
    "Skills, MCP & Connectors",
    "Web & Document Intelligence",
    "Creative & Media Capabilities",
    "How Work Is Verified",
    "Microphone vs. Voice Chat",
    "How Voice Works",
    "The Design Philosophy",
    "Poetry & Philosophy",
    "The Future of Aksara"
)

@Composable internal fun BeyondTheCodeLibrary(onClose:()->Unit){
    val context=LocalContext.current.applicationContext
    var category by remember{mutableStateOf<String?>(null)}
    var chapter by remember{mutableStateOf<LocalJourneyEntry?>(null)}
    var chapterTitle by remember{mutableStateOf<String?>(null)}
    val entries by produceState<List<LocalJourneyEntry>?>(null,context){
        value=try{withContext(Dispatchers.IO){
            loadIdentityJourneys(context).filter{it.group=="identity"}
        }}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    fun back(){when{chapter!=null->{chapter=null;chapterTitle=null};category!=null->category=null;else->onClose()}}
    AksaraGlassModal(onClose={back()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(chapterTitle?:category?:"Beyond the Code",onBack={back()})
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                val selected=chapter
                when {
                    selected!=null->item{FluidityMarkdown(selected.answer,Modifier.fillMaxWidth(),size=15f,line=23.85f,color=AksaraUnifiedGlass.primary)}
                    category==null->items(beyondTheCodeGroups.keys.toList(),key={it}){name->
                        AksaraButton(name,{category=name},Modifier.fillMaxWidth(),height=40.dp)
                    }
                    entries==null->item{AksaraText(uiLabel("Loading…","Memuatkan…"))}
                    else->{
                        val chapters=beyondTheCodeGroups[category].orEmpty().mapNotNull{index->entries?.getOrNull(index)?.let{index to it}}
                        items(chapters,key={it.first}){(index,row)->
                            val title=beyondTheCodeChapterTitles[index]
                            AksaraButton(title,{chapter=row;chapterTitle=title},Modifier.fillMaxWidth(),height=48.dp)
                        }
                        if(chapters.isEmpty())item{AksaraText(uiLabel("Content unavailable","Kandungan tidak tersedia"))}
                    }
                }
            }
        }
    }
}
