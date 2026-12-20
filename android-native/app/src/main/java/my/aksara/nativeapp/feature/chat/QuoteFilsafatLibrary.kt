package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.*

@Composable internal fun QuoteFilsafatLibrary(onClose:()->Unit,enabled:Boolean,onSelect:(String)->Unit){
    val context=LocalContext.current.applicationContext
    var search by remember{mutableStateOf("")}
    var category by remember{mutableStateOf<String?>(null)}
    val quotes by produceState<List<PhilosophyQuote>?>(null,context){
        value=try{withContext(Dispatchers.IO){loadPhilosophyQuotes(context)}}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    val groups=remember(quotes){quotes.orEmpty().groupBy{it.category}}
    val visible=remember(quotes,search,category){quotes.orEmpty().filter{(category==null||it.category==category)&&(search.isBlank()||listOf(it.author,it.work,it.translation).any{v->v.contains(search,true)})}}
    fun back(){if(category!=null){category=null;search=""}else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(category?:"Words of Wisdom",onBack={back()})
            AksaraGlobalSearchField(search,{search=it},contentDescription="Search quotes")
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(category==null&&search.isBlank()){
                    items(listOf("Stoicism","Existentialism","Absurdism","Eastern Philosophy","Classical Philosophy","Modern Philosophy","Philosophy of Love").filter{it in groups},key={it}){name->AksaraButton(name,{category=name},Modifier.fillMaxWidth(),height=40.dp)}
                }else{
                    items(visible,key={it.question}){quote->
                        AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=enabled){onSelect(quote.question)},radius=16.dp,border=Color.Transparent){
                            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                AksaraText(quote.translation,size=13f,line=19f)
                                AksaraText(quote.author+" · "+quote.work,size=10f,color=AksaraUnifiedGlass.secondary)
                            }
                        }
                    }
                }
                if(quotes!=null&&visible.isEmpty())item{AksaraText("No quotes available",size=12f,color=AksaraUnifiedGlass.secondary)}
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
            loadIdentityJourneys(context,my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW).filter{it.group=="identity"}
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
