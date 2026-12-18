package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.browser.AksaraBrowserActivity

@Composable internal fun LiteratureDirectory(onClose:()->Unit,onSelect:(String)->Unit){
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader("Literature",onBack=onClose)
            listOf("Puisi Gaya Bebas" to "library","Words of Wisdom" to "quote-library",
                "Beyond the Code" to "beyond-the-code","Project Gutenberg" to "gutenberg").forEach{(label,route)->
                AksaraButton(label,{onSelect(route)},Modifier.fillMaxWidth(),height=44.dp)
            }
        }
    }
}

private data class GutenbergBook(val id:Int,val title:String,val author:String){
    val source get()="https://www.gutenberg.org/ebooks/$id"
}

private val gutenbergFeatured=listOf(
    GutenbergBook(2680,"Meditations","Marcus Aurelius"),
    GutenbergBook(8438,"Nicomachean Ethics","Aristotle"),
    GutenbergBook(4363,"Beyond Good and Evil","Friedrich Nietzsche"),
    GutenbergBook(1998,"Thus Spake Zarathustra","Friedrich Nietzsche"),
    GutenbergBook(600,"Notes from the Underground","Fyodor Dostoevsky"),
    GutenbergBook(2017,"Dhammapada","Buddhist tradition"),
    GutenbergBook(575,"Essays","Francis Bacon")
)

private const val GUTENBERG_MAX_BYTES=16L*1024*1024
private fun gutenbergFolder(context:Context)=File(context.filesDir,"gutenberg")
private fun gutenbergFile(context:Context,id:Int)=File(gutenbergFolder(context),"$id.txt")

private fun openGutenberg(context:Context,url:String){
    context.startActivity(Intent(context,AksaraBrowserActivity::class.java).putExtra(AksaraBrowserActivity.EXTRA_URL,url))
}

private fun localGutenbergBooks(context:Context):List<GutenbergBook> =
    gutenbergFolder(context).listFiles().orEmpty().mapNotNull{file->
        val id=file.nameWithoutExtension.toIntOrNull()?.takeIf{it>0} ?: return@mapNotNull null
        if(!file.isFile||file.extension!="txt"||file.length() !in 1L..GUTENBERG_MAX_BYTES)return@mapNotNull null
        gutenbergFeatured.firstOrNull{it.id==id} ?: run {
            val metadata=runCatching{file.bufferedReader(Charsets.UTF_8).use{reader->
                val buf=CharArray(4096);val count=reader.read(buf);if(count>0)String(buf,0,count)else ""
            }}.getOrDefault("")
            GutenbergBook(id,metadata.lineSequence().firstOrNull{it.startsWith("Title: ")}?.removePrefix("Title: ")?.trim()?.take(180)?.takeIf{it.isNotBlank()}?:"Gutenberg #$id",
                metadata.lineSequence().firstOrNull{it.startsWith("Author: ")}?.removePrefix("Author: ")?.trim()?.take(120).orEmpty())
        }
    }.sortedBy{it.title}

private suspend fun downloadGutenberg(context:Context,id:Int)=withContext(Dispatchers.IO){
    require(id>0)
    val folder=gutenbergFolder(context)
    check(folder.isDirectory||folder.mkdirs()){"Storage unavailable"}
    val destination=gutenbergFile(context,id)
    if(destination.isFile&&destination.length() in 1L..GUTENBERG_MAX_BYTES)return@withContext
    val connection=URL("https://www.gutenberg.org/cache/epub/$id/pg$id.txt").openConnection() as HttpURLConnection
    val temporary=File.createTempFile("book-",".part",folder)
    try{
        connection.connectTimeout=15_000
        connection.readTimeout=20_000
        connection.instanceFollowRedirects=false
        connection.setRequestProperty("Accept","text/plain")
        check(connection.responseCode==HttpURLConnection.HTTP_OK){"Book unavailable"}
        check(connection.contentType.orEmpty().startsWith("text/plain",ignoreCase=true)){"Plain text unavailable"}
        connection.inputStream.use{input->temporary.outputStream().use{output->
            val buffer=ByteArray(8192)
            var total=0L
            while(true){
                ensureActive()
                val count=input.read(buffer)
                if(count<0)break
                total+=count
                check(total<=GUTENBERG_MAX_BYTES){"Book exceeds the local reader size limit"}
                output.write(buffer,0,count)
            }
            check(total>0){"Empty download"}
        }}
        ensureActive()
        check(temporary.renameTo(destination)){"Could not save book"}
    }finally{connection.disconnect();temporary.delete()}
}

private fun gutenbergPages(text:String):List<String>{
    val pages=mutableListOf<String>()
    var start=0
    while(start<text.length){
        var end=(start+4000).coerceAtMost(text.length)
        if(end<text.length){
            val space=text.lastIndexOf(' ',end)
            val newline=text.lastIndexOf('\n',end)
            val split=maxOf(space,newline)
            if(split>start+2000)end=split+1
            else if(Character.isHighSurrogate(text[end-1]))end--
        }
        pages.add(text.substring(start,end))
        start=end
    }
    return pages
}

@Composable internal fun GutenbergLibrary(onClose:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var tab by remember{mutableStateOf("Discover")}
    var search by remember{mutableStateOf("")}
    var saved by remember{mutableStateOf<List<GutenbergBook>>(emptyList())}
    var downloading by remember{mutableStateOf<Int?>(null)}
    var notice by remember{mutableStateOf<String?>(null)}
    var selected by remember{mutableStateOf<GutenbergBook?>(null)}
    var page by remember{mutableIntStateOf(0)}
    val prefs=remember(context){context.getSharedPreferences("gutenberg_reader",Context.MODE_PRIVATE)}
    suspend fun refresh(){saved=withContext(Dispatchers.IO){localGutenbergBooks(context)}}
    LaunchedEffect(Unit){refresh()}
    fun read(book:GutenbergBook){page=prefs.getInt("page-"+book.id,0).coerceAtLeast(0);selected=book;notice=null}
    fun download(book:GutenbergBook){
        if(downloading!=null)return
        downloading=book.id;notice=null
        scope.launch{
            try{downloadGutenberg(context,book.id);refresh()}
            catch(e:CancellationException){throw e}
            catch(_:Exception){notice=backgroundUiLabel(context,"Download unavailable. Open the source to check other formats.","Muat turun tidak tersedia. Buka sumber untuk format lain.")}
            finally{downloading=null}
        }
    }
    val current=selected
    fun back(){if(selected!=null)selected=null else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=Dp.Unspecified){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(if(current==null)"Project Gutenberg" else current.title,onBack={back()},closeModal=current==null)
            if(current!=null){
                val pages by produceState<List<String>?>(null,current.id){
                    value=try{withContext(Dispatchers.IO){gutenbergPages(gutenbergFile(context,current.id).readText(Charsets.UTF_8))}}
                    catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
                }
                val content=pages
                when{
                    content==null->AksaraText(uiLabel("Loading…","Memuatkan…"))
                    content.isEmpty()->AksaraText(uiLabel("Book unavailable","Buku tidak tersedia"))
                    else->{
                        val index=page.coerceIn(0,content.lastIndex)
                        val scroll=rememberScrollState()
                        LaunchedEffect(current.id,index){scroll.scrollTo(0);prefs.edit().putInt("page-"+current.id,index).apply()}
                        Column(Modifier.fillMaxWidth().heightIn(max=390.dp).verticalScroll(scroll)){
                            AksaraText(content[index],Modifier.fillMaxWidth(),size=15f,line=23.85f)
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            AksaraButton(uiLabel("Previous","Sebelum"),{page=index-1},Modifier.weight(1f),enabled=index>0,height=40.dp)
                            AksaraButton("${index+1} / ${content.size}",{},Modifier.weight(1f),enabled=false,height=40.dp)
                            AksaraButton(uiLabel("Next","Seterusnya"),{page=index+1},Modifier.weight(1f),enabled=index<content.lastIndex,height=40.dp)
                        }
                    }
                }
            }else{
                AksaraGlobalSelector(listOf("Discover","Downloaded"),tab){tab=it;search="";notice=null}
                AksaraGlobalSearchField(search,{search=it},contentDescription="Search books or Gutenberg ID")
                val query=search.trim()
                val numeric=query.toIntOrNull()?.takeIf{it>0}
                val candidates=if(tab=="Downloaded")saved else (gutenbergFeatured+saved).distinctBy{it.id}.let{books->
                    if(numeric!=null&&books.none{it.id==numeric})books+GutenbergBook(numeric,"Gutenberg #$numeric","") else books
                }
                val visible=candidates.filter{query.isBlank()||it.title.contains(query,true)||it.author.contains(query,true)||it.id.toString()==query}
                if(tab=="Discover"){
                    AksaraButton(uiLabel("Search official catalog","Cari katalog rasmi"),{
                        val url=if(query.isBlank())"https://www.gutenberg.org/ebooks/" else "https://www.gutenberg.org/ebooks/search/?query="+Uri.encode(query)
                        openGutenberg(context,url)
                    },Modifier.fillMaxWidth(),height=40.dp)
                    AksaraText(uiLabel("Search featured books or enter a Gutenberg ID. Check local copyright before downloading.","Cari buku pilihan atau masukkan ID Gutenberg. Semak hak cipta tempatan sebelum memuat turun."),size=11f,color=AksaraUnifiedGlass.secondary)
                }
                notice?.let{AksaraText(it,size=12f,color=AksaraUnifiedGlass.secondary)}
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=300.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    items(visible,key={it.id}){book->
                        val downloaded=saved.any{it.id==book.id}
                        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,border=Color.Transparent){
                            Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                                AksaraText(book.title,size=14f,weight=550)
                                AksaraText(listOf(book.author,"#"+book.id).filter{it.isNotBlank()}.joinToString(" · "),size=11f,color=AksaraUnifiedGlass.secondary)
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    AksaraButton("Source",{openGutenberg(context,book.source)},Modifier.weight(1f),height=36.dp)
                                    AksaraButton(if(downloaded)"Read" else if(downloading==book.id)"Downloading…" else "Download",
                                        {if(downloaded)read(book)else download(book)},Modifier.weight(1f),enabled=downloaded||downloading==null,height=36.dp)
                                }
                            }
                        }
                    }
                    if(visible.isEmpty())item{AksaraText(if(tab=="Downloaded")uiLabel("No downloaded books","Tiada buku dimuat turun") else uiLabel("No featured matches. Search the official catalog.","Tiada padanan pilihan. Cari katalog rasmi."),size=12f,color=AksaraUnifiedGlass.secondary)}
                }
            }
        }
    }
}
