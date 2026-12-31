package my.aksara.nativeapp.feature.explore

import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.platform.DocxTextExtractor
import my.aksara.nativeapp.core.platform.DocxWriter
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.dashboard.dashboardModule
import my.aksara.nativeapp.feature.studio.StudioEditor
import my.aksara.nativeapp.feature.writing.*
import java.io.File

@Composable private fun Action(en:String,ms:String,enabled:Boolean=true,run:()->Unit){
    AksaraButton(uiLabel(en,ms),run,Modifier.fillMaxWidth(),enabled=enabled)
}

@Composable private fun Field(value:String,label:String,lines:Int=1,change:(String)->Unit){
    AksaraText(label,weight=600)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp){
        BasicTextField(value,change,Modifier.fillMaxWidth().padding(12.dp).semantics{contentDescription=label},
            minLines=lines,maxLines=if(lines==1)1 else 14,singleLine=lines==1,
            textStyle=AksaraTypography.style(15f,22f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),
            cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
    }
}

private class Work(private val scope:CoroutineScope,private val failed:String,private val done:String){
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    private var job:Job?=null
    fun cancel(){job?.cancel()}
    fun run(block:suspend ()->Unit){
        if(busy)return
        busy=true
        message=""
        job=scope.launch {
            try{block();if(message.isEmpty())message=done}
            catch(e:CancellationException){throw e}
            catch(_:Exception){message=failed}
            finally{busy=false}
        }
    }
}

@Composable internal fun ExploreApp(initial:String,onClose:()->Unit){
    val scope=rememberCoroutineScope()
    val failure=uiLabel("Could not complete this action. Check the source and try again.","Tindakan gagal. Semak sumber dan cuba lagi.")
    val done=uiLabel("Done","Selesai")
    val work=remember(scope){Work(scope,failure,done)}
    var page by remember(initial){mutableStateOf(initial)}
    var office by remember{mutableStateOf("")}
    var study by remember{mutableStateOf("")}
    fun send(to:String,text:String){
        if(to=="office")office=text else study=text
        work.message=""
        page=to
    }
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,expanded=true){
        Column(Modifier.fillMaxSize().imePadding().padding(16.dp)){
            AksaraDialogHeader(requireNotNull(dashboardModule(page)).primary,onClose)
            if(work.busy)Action("Cancel","Batal"){work.cancel()}
            if(work.message.isNotBlank())AksaraText(work.message)
            key(page){
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp)){
                    when(page){
                        "office"->Office(work,office,{office=it}){send("learning",it)}
                        "learning"->Learning(work,study,{study=it}){send("office",it)}
                        "world"->World(work){send("office",it)}
                        "video"->Video(work){send("office",it)}
                    }
                }
            }
        }
    }
}

@Composable private fun Sources(work:Work,accept:(String)->Unit){
    val context=LocalContext.current
    var drafts by remember{mutableStateOf<List<WritingDocument>>(emptyList())}
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null)work.run{
            accept(withContext(Dispatchers.IO){
                val bytes=ExploreStore.bytes(requireNotNull(context.contentResolver.openInputStream(uri)),3_600_000)
                if(bytes.size>=2&&bytes[0]==80.toByte()&&bytes[1]==75.toByte())DocxTextExtractor.extract(bytes,1_000_000)
                else bytes.decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF")
            })
        }
    }
    Action("Open DOCX or text","Buka DOCX atau teks",!work.busy){picker.launch(arrayOf(DocxWriter.MIME,"text/*"))}
    Action("Typewriter drafts","Draf Typewriter",!work.busy){
        work.run{drafts=WritingDrafts.read(context).documents.filterNot{it.poem}}
    }
    drafts.forEach{draft->
        val title=draft.displayTitle(uiLabel("Untitled","Tanpa tajuk"))
        AksaraButton(title,{accept(WritingText.plain(draft.sheets));drafts=emptyList()},Modifier.fillMaxWidth())
    }
}

@Composable private fun Save(work:Work,id:String,text:String,accept:(String)->Unit){
    val context=LocalContext.current
    Action("Save or replace local copy","Simpan atau ganti salinan setempat",!work.busy&&text.isNotBlank()){
        work.run{withContext(Dispatchers.IO){ExploreStore.save(context,id,text)}}
    }
    Action("Open saved copy","Buka salinan tersimpan",!work.busy){
        work.run{accept(withContext(Dispatchers.IO){ExploreStore.read(context,id)}.also{require(it.isNotBlank())})}
    }
}

@Composable private fun Office(work:Work,text:String,change:(String)->Unit,study:(String)->Unit){
    val context=LocalContext.current
    fun export(uri:Uri?,doc:Boolean){
        if(uri==null)return
        work.run{withContext(Dispatchers.IO){
            requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use{out->
                if(doc)DocxWriter.writeText(out,text){ensureActive()}
                else out.write(ExploreEngines.table(text.lines().map{it.split('\t')}).toByteArray())
            }
        }}
    }
    val doc=rememberLauncherForActivityResult(CreateDocument(DocxWriter.MIME)){export(it,true)}
    val table=rememberLauncherForActivityResult(CreateDocument("text/tab-separated-values")){export(it,false)}
    Sources(work,change)
    Field(text,uiLabel("Document","Dokumen"),8,change)
    Save(work,"office",text,change)
    Action("Export DOCX","Eksport DOCX",!work.busy&&text.isNotBlank()){doc.launch("Aksara.docx")}
    Action("Export tab-separated table","Eksport jadual tab",!work.busy&&text.isNotBlank()){table.launch("Aksara.tsv")}
    Action("Study in Learning","Belajar dalam Learning",!work.busy&&text.isNotBlank()){study(text)}
}

@Composable private fun Learning(work:Work,text:String,change:(String)->Unit,report:(String)->Unit){
    var quiz by remember(text){mutableStateOf<List<ExploreEngines.Question>>(emptyList())}
    var answers by remember(text){mutableStateOf<List<String>>(emptyList())}
    val context=LocalContext.current
    if(quiz.isEmpty()){
        Sources(work,change)
        Action("Open saved Office document","Buka dokumen Office tersimpan",!work.busy){
            work.run{change(withContext(Dispatchers.IO){ExploreStore.read(context,"office")}.also{require(it.isNotBlank())})}
        }
        Field(text,uiLabel("Two or more lines, or question and answer pairs separated by tabs","Dua baris atau lebih, atau soalan dan jawapan dipisahkan tab"),6,change)
        Save(work,"learning",text,change)
        Action("Start quiz","Mula kuiz",!work.busy&&text.isNotBlank()){
            work.run{quiz=withContext(Dispatchers.Default){ExploreEngines.quiz(text)};work.message=""}
        }
    }else{
        val score=answers.indices.count{quiz[it].correct(listOf(answers[it]))}
        AksaraText(uiLabel("Score","Skor")+"  $score / ${quiz.size}")
        val q=quiz.getOrNull(answers.size)
        if(q!=null){
            AksaraText(q.prompt,size=18f,weight=600)
            q.options.forEach{(key,value)->
                AksaraText("$key   $value",Modifier.fillMaxWidth().aksaraBouncyClick{answers=answers+key}.padding(12.dp))
            }
        }else{
            val results=quiz.mapIndexed{i,item->listOf(item.prompt,item.options.getValue(answers[i]),item.options.getValue(item.key.single()))}
            Action("Send results to Office","Hantar keputusan ke Office"){
                report(ExploreEngines.table(listOf(listOf("Question","Answer","Key"))+results))
            }
            results.filter{it[1]!=it[2]}.forEach{AksaraText(it.first()+"\n"+it.last())}
        }
        Action("Return to notes","Kembali ke nota"){answers=emptyList();quiz=emptyList()}
    }
}

@Composable private fun World(work:Work,report:(String)->Unit){
    val context=LocalContext.current
    var events by remember{mutableStateOf<List<ExploreEngines.Event>>(emptyList())}
    var filter by remember{mutableStateOf("")}
    var visible by remember(filter,events){mutableIntStateOf(12)}
    var loaded by remember{mutableStateOf("")}
    val rows=remember(events,filter){events.filter{it.place.contains(filter.trim(),true)}}
    val header=listOf("UTC","Place","Magnitude","Latitude","Longitude")
    AksaraText(uiLabel("USGS earthquakes · past 24 hours · M2.5+","Gempa USGS · 24 jam lalu · M2.5+"),weight=600)
    Action("Refresh from USGS","Muat semula daripada USGS",!work.busy){
        work.run{
            val next=withContext(Dispatchers.IO){ExploreStore.snapshot()}
            val at=java.time.Instant.now().toString()
            withContext(Dispatchers.IO){
                ExploreStore.save(context,"world","USGS · "+at+"\n"+ExploreEngines.table(listOf(header)+next.map{it.row()}))
            }
            events=next
            loaded=at
        }
    }
    if(loaded.isNotEmpty()){
        AksaraText("$loaded · ${rows.size}")
        Field(filter,uiLabel("Filter by place","Tapis lokasi")){filter=it}
        val ink=AksaraUnifiedGlass.primary
        Canvas(Modifier.fillMaxWidth().aspectRatio(2f)){
            for(i in 0..12)drawLine(ink.copy(alpha=.2f),Offset(size.width*i/12,0f),Offset(size.width*i/12,size.height))
            for(i in 0..6)drawLine(ink.copy(alpha=.2f),Offset(0f,size.height*i/6),Offset(size.width,size.height*i/6))
            rows.forEach{e->drawCircle(ink,e.mag.toFloat().dp.toPx(),Offset(((e.lon+180)*size.width/360).toFloat(),((90-e.lat)*size.height/180).toFloat()))}
        }
        Action("Send table to Office","Hantar jadual ke Office",!work.busy&&rows.isNotEmpty()){
            report(ExploreEngines.table(listOf(header)+rows.map{it.row()}))
        }
        rows.take(visible).forEach{e->
            AksaraText("M${e.mag}  ·  ${e.place}",weight=600)
            AksaraText("${e.row().first()}  ·  ${e.lat}, ${e.lon}",size=12f)
        }
        if(visible<rows.size)Action("More","Lagi"){visible+=12}
    }
}

@Composable private fun Video(work:Work,report:(String)->Unit){
    val context=LocalContext.current
    var source by remember{mutableStateOf<Uri?>(null)}
    var player by remember{mutableStateOf<VideoView?>(null)}
    var duration by remember{mutableLongStateOf(0L)}
    var start by remember{mutableLongStateOf(0L)}
    var end by remember{mutableLongStateOf(0L)}
    var fps by remember{mutableDoubleStateOf(30.0)}
    var receipt by remember{mutableStateOf("")}
    val bad=uiLabel("Cannot preview this video.","Video ini tidak dapat dipratonton.")
    val pick=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null){
            player?.stopPlayback()
            start=0;duration=0;end=0;receipt="";work.message=""
            source=uri
            player?.setVideoURI(uri)
        }
    }
    fun render(destination:Uri?){
        val uri=source?:return
        val from=start
        val until=end
        player?.pause()
        work.run{
            val folder=File(context.cacheDir,"studio-editor")
            val temp=withContext(Dispatchers.IO){folder.mkdirs();File.createTempFile("clip-",".mp4",folder)}
            try{
                val result=withContext(Dispatchers.IO){
                    val output=ClipExport.write(context,uri,from,until,temp)
                    if(destination!=null){
                        requireNotNull(context.contentResolver.openOutputStream(destination,"wt")).use{out->
                            temp.inputStream().use{input->input.copyTo(out)}
                        }
                    }
                    output
                }
                if(destination==null)StudioEditor.open(context,temp,"video/mp4")
                receipt=result.report()
                withContext(Dispatchers.IO){ExploreStore.save(context,"video",result.report())}
            }finally{if(destination!=null||receipt.isEmpty())temp.delete()}
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument("video/mp4")){if(it!=null)render(it)}
    LifecycleEventEffect(Lifecycle.Event.ON_STOP){player?.pause()}
    DisposableEffect(Unit){onDispose{player?.stopPlayback()}}
    Action("Open video","Buka video",!work.busy){pick.launch(arrayOf("video/*"))}
    if(source!=null){
        AndroidView(factory={ctx->VideoView(ctx).also{view->
            player=view
            view.setOnErrorListener{_,_,_->work.message=bad;true}
            view.setOnPreparedListener{media->
                duration=media.duration.toLong().coerceAtLeast(0)
                end=duration
                fps=runCatching{media.trackInfo.first{it.trackType==android.media.MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO}.format!!.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toDouble()}.getOrDefault(30.0)
                view.seekTo(0)
            }
            view.setMediaController(android.widget.MediaController(ctx))
            view.setVideoURI(requireNotNull(source))
        }},modifier=Modifier.fillMaxWidth().height(220.dp))
        AksaraText("$start – $end ms  /  $duration ms",weight=600)
        Action("Mark start here","Tanda mula di sini",!work.busy&&duration>0){
            start=(player?.currentPosition?.toLong()?:0L).coerceIn(0L,end-1)
        }
        Action("Mark end here","Tanda akhir di sini",!work.busy&&duration>0){
            end=(player?.currentPosition?.toLong()?:duration).coerceIn(start+1,duration)
            player?.pause()
            player?.seekTo(ExploreEngines.edgeMs(end,true,fps).toInt())
        }
        Action("Preview cut","Pratonton potongan",!work.busy&&duration>0){
            work.run{
                val video=requireNotNull(player)
                try{
                    video.seekTo(start.toInt())
                    video.start()
                    delay(100)
                    while(video.isPlaying&&video.currentPosition<end)delay(33)
                }finally{video.pause()}
            }
        }
        Action("Reset range","Tetapkan semula julat",!work.busy){start=0;end=duration}
        AksaraText(uiLabel("MP4 starts at the previous keyframe. Keep the original file.","MP4 bermula pada bingkai utama sebelumnya. Kekalkan fail asal."),size=12f)
        Action("Export MP4","Eksport MP4",!work.busy&&duration>0){save.launch("Aksara-clip.mp4")}
        if(StudioEditor.available(context))Action("Open cut in Editor","Buka klip dalam Editor",!work.busy&&duration>0){render(null)}
        if(receipt.isNotEmpty()){
            AksaraText(receipt)
            Action("Send clip details to Office","Hantar butiran klip ke Office",!work.busy){report(receipt)}
        }
    }
}
