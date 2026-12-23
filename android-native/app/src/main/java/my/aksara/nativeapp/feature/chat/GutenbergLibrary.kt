package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import my.aksara.nativeapp.feature.library.*

/** Original artwork; Project Gutenberg's own mark is a trademark and is not used. */
private val literatureArtwork=mapOf("library" to my.aksara.nativeapp.R.drawable.dashboard_puisi,
    "quote-library" to my.aksara.nativeapp.R.drawable.dashboard_wisdom,"gutenberg" to my.aksara.nativeapp.R.drawable.dashboard_gutenberg)

@Composable internal fun LiteratureDirectory(onClose:()->Unit,onSelect:(String)->Unit){
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader("Literature",onBack=onClose)
            listOf("Puisi Gaya Bebas" to "library","Words of Wisdom" to "quote-library",
                "Project Gutenberg" to "gutenberg").forEach{(label,route)->
                AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=52.dp).aksaraBouncyClick{onSelect(route)},radius=18.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(literatureArtwork.getValue(route)),null,Modifier.size(32.dp))
                        AksaraText(label,Modifier.weight(1f),size=14f,line=19f,weight=600,color=AksaraUnifiedGlass.primary)
                    }
                }
            }
        }
    }
}

private data class GutenbergBook(val id:Int,val title:String,val author:String){
    val source get()="https://www.gutenberg.org/ebooks/$id"
}

private val gutenbergFeatured=listOf(
    GutenbergBook(1342,"Pride and Prejudice","Jane Austen"),
    GutenbergBook(84,"Frankenstein","Mary Shelley"),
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

/** The published cover once it has arrived; until then, or when there is none, the book's own generated binding. */
@Composable private fun GutenbergCover(book:GutenbergBook,width:Dp,modifier:Modifier=Modifier){
    val context=LocalContext.current.applicationContext
    val density=LocalDensity.current
    val pixels=with(density){width.roundToPx()}
    val image by produceState(GutenbergCovers.cached(book.id,pixels),book.id,pixels){
        if(value==null)value=GutenbergCovers.load(context,book.id,pixels,pixels*3/2)
    }
    val shape=RoundedCornerShape((width.value*.075f).coerceIn(8f,18f).dp)
    Box(modifier.width(width).aspectRatio(2f/3f).shadow(6.dp,shape,clip=false,ambientColor=Color.Black.copy(alpha=.5f),spotColor=Color.Black.copy(alpha=.5f)).clip(shape)){
        val bitmap=image
        if(bitmap==null)GeneratedBookCover(remember(book){generatedCover(book.id,book.title,book.author)},Modifier.fillMaxSize())
        else Image(remember(bitmap){bitmap.asImageBitmap()},contentDescription=book.title,modifier=Modifier.fillMaxSize().aksaraMotionEntrance(book.id),contentScale=ContentScale.Crop)
    }
}

/** One book: its cover, what can be done with it, and where the text comes from. */
@Composable private fun GutenbergBookDetail(book:GutenbergBook,downloaded:Boolean,downloading:Int?,notice:String?,
    onSource:()->Unit,onRead:()->Unit,onDownload:()->Unit){
    BoxWithConstraints(Modifier.fillMaxSize()){
        val wide=maxWidth>=560.dp||maxWidth>maxHeight
        val coverWidth=if(wide)minOf(maxWidth*.32f,maxHeight*.56f,260.dp) else minOf(maxWidth*.52f,maxHeight*.34f,240.dp)
        val details:@Composable ()->Unit={
            Column(Modifier.widthIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(10.dp),horizontalAlignment=if(wide)Alignment.Start else Alignment.CenterHorizontally){
                val align=if(wide)TextAlign.Start else TextAlign.Center
                AksaraText(book.title,Modifier.semantics{heading()},size=25f,line=31f,weight=650,textAlign=align)
                if(book.author.isNotBlank())AksaraText(book.author,size=15f,color=AksaraUnifiedGlass.secondary,textAlign=align)
                AksaraText("Project Gutenberg eBook #"+book.id,size=11f,color=AksaraUnifiedGlass.secondary,textAlign=align)
                Spacer(Modifier.height(4.dp))
                AksaraButton(if(downloaded)uiLabel("Read","Baca") else if(downloading==book.id)uiLabel("Downloading…","Memuat turun…") else uiLabel("Download","Muat turun"),
                    {if(downloaded)onRead() else onDownload()},Modifier.fillMaxWidth(),icon=if(downloaded)"book" else "download",enabled=downloaded||downloading==null,size=14f,height=50.dp)
                AksaraButton(uiLabel("Open source page","Buka halaman sumber"),onSource,Modifier.fillMaxWidth(),icon="external-link",size=14f,height=50.dp)
                notice?.let{AksaraText(it,size=12f,color=AksaraUnifiedGlass.secondary,textAlign=align)}
            }
        }
        if(wide)Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),horizontalArrangement=Arrangement.spacedBy(32.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically){
            GutenbergCover(book,coverWidth);details()
        }else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=24.dp,vertical=16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(22.dp)){
            GutenbergCover(book,coverWidth);details()
        }
    }
}

@Composable internal fun GutenbergLibrary(onClose:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var tab by rememberSaveable{mutableStateOf("Discover")}
    var search by rememberSaveable{mutableStateOf("")}
    var saved by remember{mutableStateOf<List<GutenbergBook>>(emptyList())}
    var loaded by remember{mutableStateOf(false)}
    var downloading by remember{mutableStateOf<Int?>(null)}
    var notice by remember{mutableStateOf<String?>(null)}
    // A book is restored by its public number after rotation or process death; its data is read again.
    var detailId by rememberSaveable{mutableIntStateOf(0)}
    var readingId by rememberSaveable{mutableIntStateOf(0)}
    val prefs=remember(context){context.getSharedPreferences("gutenberg_reader",Context.MODE_PRIVATE)}
    suspend fun refresh(){saved=withContext(Dispatchers.IO){localGutenbergBooks(context)};loaded=true}
    LaunchedEffect(Unit){refresh()}
    fun find(id:Int)=(gutenbergFeatured+saved).firstOrNull{it.id==id}?:GutenbergBook(id,"Gutenberg #$id","")
    fun read(book:GutenbergBook){readingId=book.id;notice=null}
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
    fun back(){if(readingId>0)readingId=0 else if(detailId>0){detailId=0;notice=null} else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=Dp.Unspecified,expanded=true){
        BackHandler(enabled=detailId>0){back()}
        val current=if(readingId>0)find(readingId) else null
        if(current!=null){
            val content by produceState<GutenbergText?>(null,current.id){
                value=try{withContext(Dispatchers.IO){
                    val text=gutenbergFile(context,current.id).readText(Charsets.UTF_8)
                    // Earlier versions remembered a page number; it still opens at the same place.
                    val page=prefs.getInt("page-"+current.id,0)
                    val legacy=if(page>0&&!prefs.contains("position-"+current.id))gutenbergPages(text).take(page).sumOf{it.length} else 0
                    GutenbergText(text,readingBlocks(text),legacy)
                }}catch(e:CancellationException){throw e}catch(_:Exception){GutenbergText("",emptyList(),0)}
            }
            val value=content
            if(value!=null&&value.blocks.isNotEmpty())GutenbergReader(current.id,current.title,current.author,value.text,value.blocks,prefs,value.legacyPosition){back()}
            else Column(Modifier.fillMaxSize()){
                BackHandler{back()}
                EditorialHeader(current.title,{back()},Modifier.padding(horizontal=8.dp))
                AksaraText(if(value==null)uiLabel("Loading…","Memuatkan…") else uiLabel("Book unavailable","Buku tidak tersedia"),Modifier.padding(20.dp),color=AksaraUnifiedGlass.secondary)
            }
        }else if(detailId>0){
            val book=find(detailId)
            Column(Modifier.fillMaxSize()){
                EditorialHeader(uiLabel("Library","Perpustakaan"),{back()},Modifier.padding(horizontal=8.dp))
                GutenbergBookDetail(book,saved.any{it.id==book.id},downloading,notice,onSource={openGutenberg(context,book.source)},onRead={read(book)},onDownload={download(book)})
            }
        }else GutenbergShelf(tab,{tab=it;search="";notice=null},search,{search=it},saved,loaded,downloading,notice,onOpen={detailId=it.id;notice=null},onBack={back()})
    }
}

private class GutenbergText(val text:String,val blocks:List<ReadingBlock>,val legacyPosition:Int)

@Composable private fun GutenbergShelf(tab:String,onTab:(String)->Unit,search:String,onSearch:(String)->Unit,saved:List<GutenbergBook>,loaded:Boolean,
    downloading:Int?,notice:String?,onOpen:(GutenbergBook)->Unit,onBack:()->Unit){
    Column(Modifier.fillMaxSize()){
        EditorialHeader("Project Gutenberg",onBack,Modifier.padding(horizontal=8.dp),closeModal=true)
        BoxWithConstraints(Modifier.fillMaxSize()){
            val columns=bookshelfColumns(maxWidth.value-32f)
            val gap=14.dp
            val coverWidth=(maxWidth-32.dp-gap*(columns-1))/columns
            val heroHeight=editorialHeroHeight(maxWidth.value-32f,maxHeight.value).dp
            val full:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
            val query=search.trim()
            val numeric=query.toIntOrNull()?.takeIf{it>0}
            val candidates=if(tab=="Downloaded")saved else (gutenbergFeatured+saved).distinctBy{it.id}.let{books->
                if(numeric!=null&&books.none{it.id==numeric})books+GutenbergBook(numeric,"Gutenberg #$numeric","") else books
            }
            val visible=candidates.filter{query.isBlank()||it.title.contains(query,true)||it.author.contains(query,true)||it.id.toString()==query}
            LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize(),contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),
                horizontalArrangement=Arrangement.spacedBy(gap),verticalArrangement=Arrangement.spacedBy(18.dp)){
                if(tab=="Discover"&&query.isBlank())item(key="hero",span=full){
                    Box(Modifier.fillMaxWidth().height(heroHeight).clip(RoundedCornerShape(24.dp))){
                        LibraryHallArtwork(Modifier.fillMaxSize())
                        AksaraText(uiLabel("Free classics, kept on your phone","Karya klasik percuma, disimpan dalam telefon anda"),Modifier.align(Alignment.BottomStart).padding(18.dp),size=16f,line=22f,weight=600,color=Color(0xFFF7F0E6))
                    }
                }
                item(key="controls",span=full){Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                    AksaraGlobalSelector(listOf("Discover","Downloaded"),tab,onSelect=onTab)
                    if(tab=="Discover") AksaraGlobalSearchField(search,onSearch,contentDescription="Search books or Gutenberg ID")
                    notice?.let{AksaraText(it,size=12f,color=AksaraUnifiedGlass.secondary)}
                }}
                if(tab=="Discover"&&visible.isNotEmpty())item(key="section",span=full){EditorialSection(uiLabel("Explore Classics","Terokai Karya Klasik"))}
                items(visible,key={it.id}){book->
                    Column(Modifier.fillMaxWidth().aksaraBouncyClick{onOpen(book)},verticalArrangement=Arrangement.spacedBy(3.dp)){
                        GutenbergCover(book,coverWidth)
                        AksaraText(book.title,Modifier.padding(top=5.dp),size=14f,line=18.5f,weight=600,maxLines=2,overflow=TextOverflow.Ellipsis)
                        if(book.author.isNotBlank()) AksaraText(book.author,size=12f,line=16f,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
                        val state=if(downloading==book.id)uiLabel("Downloading…","Memuat turun…") else if(tab=="Discover"&&saved.any{it.id==book.id})uiLabel("On this phone","Dalam telefon ini") else null
                        state?.let{AksaraText(it,size=11f,line=15f,color=AksaraUnifiedGlass.secondary)}
                    }
                }
                if(visible.isEmpty()&&(tab=="Discover"||loaded))item(key="empty",span=full){AksaraText(if(tab=="Downloaded")uiLabel("No downloaded books","Tiada buku dimuat turun") else uiLabel("No matching books","Tiada buku sepadan"),Modifier.padding(vertical=20.dp),size=13f,color=AksaraUnifiedGlass.secondary)}
            }
        }
    }
}
