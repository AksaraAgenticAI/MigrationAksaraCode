package my.aksara.nativeapp.feature.studio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import java.security.SecureRandom
import java.util.Locale

private data class StudioPreview(
    val bitmap: Bitmap,
    val engine: StudioEngine,
    val model: String,
    val prompt: String,
    val elapsed: Long,
    val ratio: String,
    val quality: String,
    val seed: Long?,
    val style: String
)

private fun newStudioSeed(): Long = SecureRandom().nextInt(Int.MAX_VALUE).toLong()

@Composable
private fun StudioSectionHeader(title: String, note: String) {
    AksaraText(title, size=14f, weight=650, family=AksaraTypography.heading)
    AksaraText(note, size=11f, color=AksaraColors.muted)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun StudioInput(value: String, onValueChange: (String) -> Unit, hint: String, height: androidx.compose.ui.unit.Dp) {
    AksaraGlassSurface(Modifier.fillMaxWidth().height(height), radius=17.dp, blur=7.dp,
        border=Color(177,190,213,67)) {
        BasicTextField(value, onValueChange,
            modifier=Modifier.fillMaxSize().padding(12.dp).semantics { contentDescription=hint },
            textStyle=AksaraTypography.style(13f, 19f),
            cursorBrush=SolidColor(AksaraColors.gold),
            decorationBox={ inner ->
                Box {
                    if(value.isEmpty()) AksaraText(hint, size=12f, color=AksaraColors.muted)
                    inner()
                }
            })
    }
}

@Composable
private fun StudioViewer(bitmap: Bitmap, onClose: () -> Unit) {
    Dialog(onDismissRequest=onClose, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        var zoom by remember { mutableFloatStateOf(1f) }
        var shift by remember { mutableStateOf(Offset.Zero) }
        Column(Modifier.fillMaxSize().background(Color(0xF60B101C)).padding(15.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.End) {
                AksaraButton("Tutup", onClose, Modifier.width(90.dp), icon="close", height=38.dp)
            }
            Box(Modifier.fillMaxWidth().weight(1f).pointerInput(Unit) {
                detectTransformGestures { _, pan, factor, _ ->
                    zoom=(zoom * factor).coerceIn(1f, 5f)
                    shift=if(zoom>1f)shift+pan else Offset.Zero
                }
            }, contentAlignment=Alignment.Center) {
                Image(bitmap.asImageBitmap(), "Paparan imej penuh", Modifier.fillMaxSize()
                    .graphicsLayer(scaleX=zoom,scaleY=zoom,translationX=shift.x,translationY=shift.y),
                    contentScale=ContentScale.Fit)
            }
            AksaraText("Cubit untuk zum · seret untuk bergerak", Modifier.fillMaxWidth(),
                size=11f,color=AksaraColors.muted)
        }
    }
}

@Composable
private fun StudioConfirm(title: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest=onCancel) {
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=24.dp,blur=14.dp,
            border=Color(218,192,149,95),brush=DialogGradient) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
                AksaraText(title,size=14f,weight=600)
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    AksaraButton("Batal",onCancel,Modifier.weight(1f))
                    AksaraButton("Sahkan",onConfirm,Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun StudioChatImage(id:String) {
    val context=LocalContext.current
    val store=remember(context){StudioHistoryStore(context)}
    val event by my.aksara.nativeapp.feature.chat.NativeRuntimeBus.state.collectAsState()
    val stamp=event.latest["studio.history"]?.at
    val thumb by produceState<Bitmap?>(null,id,stamp){
        value=null
        value=try{store.list().firstOrNull{it.id==id}?.let{store.thumbnail(it,640)}}catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    var full by remember(id){mutableStateOf<Bitmap?>(null)}
    val scope=rememberCoroutineScope()
    if(thumb!=null){
        Image(thumb!!.asImageBitmap(),"Imej Studio dalam chat",Modifier.fillMaxWidth().heightIn(max=320.dp).padding(10.dp).clip(RoundedCornerShape(12.dp)).clickable{
            scope.launch{full=store.list().firstOrNull{it.id==id}?.let{store.bitmap(it)}}
        },contentScale=ContentScale.Fit)
        AksaraText("Sentuh untuk lihat penuh",Modifier.padding(horizontal=12.dp,vertical=5.dp),size=10f,color=AksaraColors.muted)
    }else AksaraText("Pratonton belum tersedia atau imej telah dipadam.",Modifier.padding(12.dp),size=10f,color=AksaraColors.muted)
    full?.let{StudioViewer(it){full=null}}
}

@Composable
private fun StudioIdeas(onPick:(String)->Unit,onClose:()->Unit) {
    var category by remember{mutableStateOf("Semua")}
    var round by remember{mutableIntStateOf(0)}
    val filtered=StudioPromptIdeas.all.filter{category=="Semua"||it.category==category}
    val start=if(filtered.isEmpty())0 else round*4%filtered.size
    val visible=(filtered.drop(start)+filtered.take(start)).take(4)
    Dialog(onDismissRequest=onClose) {
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=22.dp,blur=15.dp,brush=DialogGradient,border=Color(218,192,149,95)){
            Column(Modifier.fillMaxWidth().heightIn(max=580.dp).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText("Idea Prompt",size=17f,weight=700,family=AksaraTypography.heading)
                AksaraText("Koleksi arahan kreatif · boleh disunting",size=10.5f,color=AksaraColors.muted)
                StudioPromptIdeas.categories.chunked(3).forEach{group->
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){group.forEach{c->AksaraButton(c,{category=c;round=0},Modifier.weight(1f),height=32.dp,size=9f,contentColor=if(category==c)AksaraColors.gold else AksaraColors.text)}}
                }
                visible.forEach{idea->
                    AksaraGlassSurface(Modifier.fillMaxWidth().clickable{onPick(idea.prompt)},radius=12.dp,blur=4.dp){
                        Column(Modifier.padding(10.dp)){AksaraText(idea.title,size=12f,weight=650,color=AksaraColors.gold);AksaraText(idea.prompt,size=10.5f,line=15f,color=AksaraColors.muted)}
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton("Idea lain",{round++},Modifier.weight(1f),height=36.dp)
                    AksaraButton("Tutup",onClose,Modifier.weight(1f),height=36.dp)
                }
            }
        }
    }
}

private fun cloudModelId(label:String):String?=when{
    label.endsWith(" · img2img")||label.endsWith(" · inpainting")->null
    label=="klein"||label.contains("Klein",true)->"klein"
    label=="schnell"||label.contains("Schnell",true)->"schnell"
    label=="ovh"||label.contains("OVH",true)->"ovh"
    label=="horde"||label.contains("AI Horde",true)->"horde"
    else->null
}

@Composable
fun StudioContent() {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val prefs=remember(context){context.getSharedPreferences("aksara-studio-v2",Context.MODE_PRIVATE)}
    val store=remember(context){StudioHistoryStore(context)}
    var page by rememberSaveable{mutableStateOf(StudioPage.GENERATE.name)}
    var prompt by rememberSaveable{mutableStateOf("")}
    var model by rememberSaveable{mutableStateOf(prefs.getString("model","klein").takeIf{it in StudioRules.cloudModels}?:"klein")}
    var ratio by rememberSaveable{mutableStateOf(prefs.getString("ratio","1:1").takeIf{it in StudioRules.cloudRatios}?:"1:1")}
    var quality by rememberSaveable{mutableStateOf(prefs.getString("quality","balanced").takeIf{it in StudioRules.cloudQualities}?:"balanced")}
    var style by rememberSaveable{mutableStateOf("none")}
    var seedDraft by rememberSaveable{mutableStateOf("")}
    var preview by remember{mutableStateOf<StudioPreview?>(null)}
    var records by remember{mutableStateOf<List<StudioRecord>>(emptyList())}
    var message by remember{mutableStateOf("Kanvas menunggu imaginasi kau.")}
    var job by remember{mutableStateOf<Job?>(null)}
    var busy by remember{mutableStateOf(false)}
    var enhanced by remember{mutableStateOf<String?>(null)}
    var enhanceJob by remember{mutableStateOf<Job?>(null)}
    var enhancing by remember{mutableStateOf(false)}
    var showIdeas by remember{mutableStateOf(false)}
    var showTemplates by remember{mutableStateOf(false)}
    var showViewer by remember{mutableStateOf(false)}
    var showSpeech by remember{mutableStateOf(false)}
    var hordeMode by remember{mutableStateOf("txt2img")}
    var hordeSource by remember{mutableStateOf<String?>(null)}
    var hordeMask by remember{mutableStateOf<String?>(null)}
    var picking by remember{mutableIntStateOf(0)}
    fun loadHorde(uri:Uri,mask:Boolean){scope.launch{
        picking++
        try{
            val encoded=withContext(Dispatchers.IO){
                val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)){decoder,_,_->decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE;decoder.setTargetSize(512,512)}
                try{
                    val output=java.io.ByteArrayOutputStream()
                    check(bitmap.compress(if(mask)Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY,if(mask)100 else 85,output)){"Gagal membaca imej."}
                    Base64.encodeToString(output.toByteArray(),Base64.NO_WRAP).also{require(it.length<=600000){"Imej terlalu besar."}}
                }finally{bitmap.recycle()}
            }
            if(mask)hordeMask=encoded else hordeSource=encoded
            message=if(mask)"Mask tersedia." else "Imej sumber tersedia."
        }catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:"Imej tidak dapat dibaca."}
        finally{picking--}
    }}
    val sourcePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)loadHorde(uri,false)}
    val maskPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)loadHorde(uri,true)}
    var confirmDelete by remember{mutableStateOf<String?>(null)}
    var confirmClear by remember{mutableStateOf(false)}
    var galleryPage by remember{mutableIntStateOf(0)}
    var search by rememberSaveable{mutableStateOf("")}
    val bus by my.aksara.nativeapp.feature.chat.NativeRuntimeBus.state.collectAsState()
    LaunchedEffect(bus.latest["studio.history"]?.at){
        try{records=store.list()}catch(e:CancellationException){throw e}catch(_:Exception){message="Sejarah tidak dapat dibaca."}
    }
    DisposableEffect(Unit){onDispose{job?.cancel();enhanceJob?.cancel()}}
    fun selectModel(id:String){model=id;if(id!="klein"){ratio="1:1";seedDraft=""};prefs.edit().putString("model",model).putString("ratio",ratio).apply()}
    fun generate(replay:StudioPreview?=null,variation:Boolean=false){
        if(busy||picking>0)return
        val selected=if(replay!=null)cloudModelId(replay.model)?:run{message="Rekod lama boleh dilihat, tetapi tidak boleh dijana semula dengan enjin asal. Guna prompt sebagai draf Cloud.";return}else model
        val clean=try{StudioRules.prompt(replay?.prompt?:prompt)}catch(e:Exception){message=e.message.orEmpty();return}
        val r=if(selected=="klein")replay?.ratio?:ratio else "1:1"
        val q=if(selected=="horde")"balanced" else replay?.quality?:quality
        val st=replay?.style?:style
        val seed=try{if(selected!="klein")null else if(variation)newStudioSeed()else if(replay!=null)replay.seed else StudioRules.seed(seedDraft)}catch(e:Exception){message=e.message.orEmpty();return}
        try{StudioRules.cloud(selected,r,q,seed)}catch(e:Exception){message=e.message.orEmpty();return}
        val edit=if(selected=="horde"&&replay==null&&hordeMode!="txt2img"){
            val source=hordeSource?:run{message="Pilih imej sumber dahulu.";return}
            val mask=if(hordeMode=="inpainting")hordeMask?:run{message="Pilih mask hitam putih dahulu.";return}else null
            StudioGateway.HordeEdit(hordeMode,source,mask)
        }else null
        busy=true;message="Studio Cloud sedang menghasilkan imej…"
        job=scope.launch{
            val began=SystemClock.elapsedRealtime()
            try{
                val result=StudioGateway.generate(clean,selected,st,q,r,seed,edit)
                val elapsed=SystemClock.elapsedRealtime()-began
                val resultLabel=result.model+(edit?.let{" · "+it.mode}?:"")
                preview=StudioPreview(result.bitmap,StudioEngine.CLOUD,resultLabel,clean,elapsed,r,q,seed,st)
                page=StudioPage.GENERATE.name
                try{store.save(result.bitmap,"CLOUD",resultLabel,clean,elapsed,seed,r,q,st);records=store.list();message="Imej siap · disimpan dalam Studio."}
                catch(e:CancellationException){throw e}catch(_:Exception){message="Imej siap; simpanan sejarah gagal."}
            }catch(e:CancellationException){message="Permintaan dihentikan. Draf dikekalkan.";throw e}
            catch(e:Exception){message=e.message?:"Penjanaan gagal."}
            finally{busy=false}
        }
    }
    fun open(record:StudioRecord){scope.launch{try{
        val bitmap=store.bitmap(record)?:run{message="Imej tidak dapat dibaca.";return@launch}
        preview=StudioPreview(bitmap,if(record.engine=="LOCAL")StudioEngine.LOCAL else StudioEngine.CLOUD,record.model,record.prompt,record.durationMs,record.ratio,record.quality,record.seed,record.style)
        showViewer=true
    }catch(e:CancellationException){throw e}catch(_:Exception){message="Imej tidak dapat dibaca."}}}
    fun usePrompt(record:StudioRecord){prompt=record.prompt;selectModel(cloudModelId(record.model)?:"klein");ratio=if(model=="klein"&&record.ratio in StudioRules.cloudRatios)record.ratio else "1:1";quality=record.quality.takeIf{it in StudioRules.cloudQualities}?:"balanced";style=record.style;seedDraft=if(model=="klein")record.seed?.toString().orEmpty() else "";page=StudioPage.GENERATE.name}
    fun copy(value:String){(context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Studio prompt",value));message="Prompt disalin."}
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            AksaraText("STUDIO ANTARA  V3",size=16f,weight=700,tracking=.8f,family=AksaraTypography.heading)
            AksaraText("Creative workspace · Cloud inference",size=10f,color=AksaraColors.muted)
        }
        AksaraText("✦ FLUX",size=11f,weight=650,color=AksaraColors.gold)
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
        listOf(StudioPage.GENERATE to "Kanvas",StudioPage.GALLERY to "Galeri",StudioPage.HISTORY to "Sejarah",StudioPage.SETTINGS to "Kawalan").forEach{(p,label)->
            AksaraButton(label,{page=p.name},Modifier.weight(1f),size=10f,height=36.dp,radius=12.dp,contentColor=if(page==p.name)AksaraColors.gold else AksaraColors.muted)
        }
    }
    Spacer(Modifier.height(12.dp))
    when(page){
        StudioPage.GENERATE.name->{
            AksaraGlassSurface(Modifier.fillMaxWidth().height(230.dp),radius=22.dp,blur=5.dp,border=Color(218,192,149,95),brush=Brush.linearGradient(listOf(Color(0xff111e30),Color(0xff090d17),Color(0xff332719)))){
                val item=preview
                if(item!=null)Image(item.bitmap.asImageBitmap(),"Kanvas Studio",Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(18.dp)).clickable{showViewer=true},contentScale=ContentScale.Fit)
                else Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally){
                    AksaraText("✧",size=48f,color=AksaraColors.gold)
                    AksaraText(if(busy)"Sedang menjana…" else "Kanvas kosong",size=16f,weight=650)
                    AksaraText("Tempat imaginasi menjadi visual",size=10f,color=AksaraColors.muted)
                }
                Box(Modifier.align(Alignment.TopStart).padding(9.dp).background(Color(0xC9111824),RoundedCornerShape(8.dp)).padding(7.dp)){
                    AksaraText((item?.model?:when(model){"klein"->"FLUX.2 Klein";"schnell"->"FLUX.1 Schnell";"horde"->"AI Horde Queue";else->"OVH Beta"})+" · "+(item?.ratio?:ratio),size=9f,color=AksaraColors.gold)
                }
            }
            if(preview!=null){
                val item=preview!!
                Spacer(Modifier.height(6.dp))
                AksaraText(item.bitmap.width.toString()+"×"+item.bitmap.height+" · "+String.format(Locale.US,"%.1f",item.elapsed/1000.0)+"s",size=10f,color=AksaraColors.muted)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    AksaraButton("Eksport",{scope.launch{try{message="Dieksport: "+StudioGateway.save(context,item.bitmap)}catch(e:Exception){message=e.message.orEmpty()}}},Modifier.weight(1f),height=34.dp,size=10f)
                    AksaraButton("Salin",{copy(item.prompt)},Modifier.weight(1f),height=34.dp,size=10f)
                    AksaraButton("Variasi",{generate(item,true)},Modifier.weight(1f),height=34.dp,size=10f,enabled=!busy&&cloudModelId(item.model)=="klein")
                    AksaraButton("Ulang",{generate(item)},Modifier.weight(1f),height=34.dp,size=10f,enabled=!busy&&cloudModelId(item.model)!=null)
                }
            }
            Spacer(Modifier.height(11.dp))
            Row(verticalAlignment=Alignment.CenterVertically){AksaraText("Arahan kreatif",Modifier.weight(1f),size=13f,weight=650);AksaraText(prompt.length.toString()+"/1200",size=10f,color=AksaraColors.muted)}
            Spacer(Modifier.height(4.dp))
            StudioInput(prompt,{if(it.length<=1200)prompt=it},"Apa yang kau nak lihat?",94.dp)
            Spacer(Modifier.height(7.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                AksaraButton("Template Imej",{showTemplates=true},Modifier.weight(1f),size=10f,height=34.dp)
                AksaraButton("Idea Prompt",{showIdeas=true},Modifier.weight(1f),size=10f,height=34.dp)
                AksaraButton(if(enhancing)"Memproses" else "Perkemas",{if(!enhancing){enhancing=true;enhanceJob=scope.launch{try{enhanced=StudioGateway.enhance(prompt)}catch(e:CancellationException){throw e}catch(e:Exception){message=e.message.orEmpty()}finally{enhancing=false}}}},Modifier.weight(1f),size=10f,height=34.dp,enabled=prompt.trim().length in 4..850&&!enhancing)
            }
            if(enhanced!=null){
                StudioSectionHeader("Draf diperkemas","Semak sebelum menggantikan arahan.")
                StudioInput(enhanced.orEmpty(),{if(it.length<=1200)enhanced=it},"Draf perkemas",100.dp)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){AksaraButton("Batal",{enhanced=null},Modifier.weight(1f));AksaraButton("Guna draf",{prompt=enhanced.orEmpty();enhanced=null},Modifier.weight(1f))}
            }
            if(model=="horde"){
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    listOf("txt2img" to "Teks", "img2img" to "Imej", "inpainting" to "Mask").forEach{(id,label)->
                        AksaraButton(label,{hordeMode=id},Modifier.weight(1f),size=10f,height=32.dp,enabled=!busy&&picking==0,contentColor=if(hordeMode==id)AksaraColors.gold else AksaraColors.muted)
                    }
                }
                if(hordeMode!="txt2img"){
                    AksaraText("Imej dihantar kepada sukarelawan AI Horde. Jangan guna imej sensitif. Saiz 512×512.",size=10f,color=AksaraColors.muted)
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        AksaraButton(if(hordeSource==null)"Pilih imej" else "Tukar imej",{sourcePicker.launch("image/*")},Modifier.weight(1f),size=10f,height=34.dp,enabled=!busy&&picking==0)
                        if(hordeMode=="inpainting")AksaraButton(if(hordeMask==null)"Pilih mask" else "Tukar mask",{maskPicker.launch("image/*")},Modifier.weight(1f),size=10f,height=34.dp,enabled=!busy&&picking==0)
                    }
                    if(hordeMode=="inpainting")AksaraText("Mask putih: kawasan diubah. Hitam: kawasan dikekalkan.",size=10f,color=AksaraColors.muted)
                    AksaraButton("Kosongkan imej",{hordeSource=null;hordeMask=null},Modifier.fillMaxWidth(),size=10f,height=30.dp,enabled=!busy&&picking==0)
                }
            }
            Spacer(Modifier.height(8.dp))
            AksaraButton(if(busy)"Hentikan penjanaan" else "✦  Jana Imej",{if(busy)job?.cancel()else generate()},Modifier.fillMaxWidth(),height=47.dp,size=14f,enabled=busy||prompt.trim().length>=4&&picking==0,contentColor=AksaraColors.gold)
            Spacer(Modifier.height(5.dp));AksaraButton("Studio Audio · TTS",{showSpeech=true},Modifier.fillMaxWidth(),height=34.dp,size=11f,enabled=!busy)
            Spacer(Modifier.height(5.dp));AksaraText(message,size=10.5f,line=15f,color=AksaraColors.muted)
        }
        StudioPage.GALLERY.name,StudioPage.HISTORY.name->{
            val gallery=page==StudioPage.GALLERY.name
            StudioSectionHeader(if(gallery)"Galeri Studio" else "Sejarah penjanaan",records.size.toString()+" karya · storan setempat")
            StudioInput(search,{search=it.take(100);galleryPage=0},"Cari karya atau model",39.dp)
            Spacer(Modifier.height(8.dp))
            val found=records.filter{search.isBlank()||it.prompt.contains(search,true)||it.model.contains(search,true)}
            val total=maxOf(1,(found.size+5)/6)
            val current=galleryPage.coerceIn(0,total-1)
            val visible=found.drop(current*6).take(6)
            if(visible.isEmpty())AksaraText("Tiada karya sepadan.",size=12f,color=AksaraColors.muted)
            if(gallery)visible.chunked(2).forEach{group->
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){group.forEach{record->
                    AksaraGlassSurface(Modifier.weight(1f),radius=15.dp,blur=5.dp){
                        Column(Modifier.padding(7.dp)){
                            val thumb by produceState<Bitmap?>(null,record.id){value=store.thumbnail(record)}
                            if(thumb!=null)Image(thumb!!.asImageBitmap(),"Karya "+record.model,Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable{open(record)},contentScale=ContentScale.Crop)else Spacer(Modifier.fillMaxWidth().aspectRatio(1f))
                            AksaraText(record.model,size=10f,weight=650,color=AksaraColors.gold)
                            AksaraText(record.width.toString()+"×"+record.height,size=9f,color=AksaraColors.muted)
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){AksaraButton("Buka",{open(record)},Modifier.weight(1f),height=29.dp,size=9f);AksaraButton("Padam",{confirmDelete=record.id},Modifier.weight(1f),height=29.dp,size=9f)}
                        }
                    }
                };if(group.size==1)Spacer(Modifier.weight(1f))}
                Spacer(Modifier.height(8.dp))
            }else visible.forEach{record->
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp){Column(Modifier.padding(10.dp)){
                    AksaraText(record.model+" · "+java.text.SimpleDateFormat("dd/MM HH:mm",Locale.getDefault()).format(java.util.Date(record.createdAt)),size=10f,color=AksaraColors.gold)
                    AksaraText(record.prompt.take(140),size=11f,line=15f)
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){AksaraButton("Buka",{open(record)},Modifier.weight(1f),height=32.dp,size=10f);AksaraButton("Guna prompt",{usePrompt(record)},Modifier.weight(1f),height=32.dp,size=10f);AksaraButton("Padam",{confirmDelete=record.id},Modifier.weight(1f),height=32.dp,size=10f)}
                }};Spacer(Modifier.height(7.dp))
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){AksaraButton("‹",{galleryPage=current-1},Modifier.weight(1f),height=33.dp,enabled=current>0);AksaraText((current+1).toString()+"/"+total,size=11f);AksaraButton("›",{galleryPage=current+1},Modifier.weight(1f),height=33.dp,enabled=current+1<total)}
        }
        else->{
            StudioSectionHeader("Kawalan kreatif","Model, komposisi dan kualiti penjanaan.")
            listOf(Triple("klein","FLUX.2 Klein","Nisbah fleksibel · seed"),Triple("schnell","FLUX.1 Schnell","Pantas · 1:1"),Triple("ovh","OVH Beta","Eksperimen · 1:1"),Triple("horde","AI Horde","Queue sukarelawan · 512×512 · jangan hantar data sensitif")).forEach{(id,label,note)->
                AksaraGlassSurface(Modifier.fillMaxWidth().clickable{selectModel(id)},radius=13.dp,border=if(model==id)AksaraColors.gold else AksaraColors.border){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){AksaraText(label,size=13f,weight=650);AksaraText(note,size=10f,color=AksaraColors.muted)};if(model==id)AksaraText("✓",color=AksaraColors.gold)}};Spacer(Modifier.height(6.dp))
            }
            StudioSectionHeader("Nisbah","Bingkai untuk hasil akhir")
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("1:1","4:5","9:16","16:9","3:2").forEach{r->AksaraButton(r,{ratio=r;prefs.edit().putString("ratio",r).apply()},Modifier.weight(1f),height=35.dp,size=9f,enabled=model=="klein"||r=="1:1",contentColor=if(r==ratio)AksaraColors.gold else AksaraColors.text)}}
            Spacer(Modifier.height(10.dp))
            StudioSectionHeader("Kualiti","Pilih tahap penjanaan")
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("fast" to "Pantas","balanced" to "Seimbang","detail" to "Detail").forEach{(id,label)->AksaraButton(label,{quality=id;prefs.edit().putString("quality",id).apply()},Modifier.weight(1f),height=35.dp,size=10f,enabled=model!="horde",contentColor=if(quality==id)AksaraColors.gold else AksaraColors.text)}}
            if(model=="klein"){Spacer(Modifier.height(10.dp));StudioSectionHeader("Seed","Kosong untuk rawak");StudioInput(seedDraft,{if(it.length<=10&&it.all(Char::isDigit))seedDraft=it},"Seed automatik",40.dp);AksaraButton("Rawakkan seed",{seedDraft=newStudioSeed().toString()},Modifier.fillMaxWidth(),height=33.dp)}
            Spacer(Modifier.height(10.dp))
            AksaraText("Backend Cloud: Netlify · "+records.size+" rekod. Imej eksport tidak terjejas apabila sejarah dipadam.",size=10f,color=AksaraColors.muted)
            AksaraButton("Kosongkan sejarah",{confirmClear=true},Modifier.fillMaxWidth(),height=38.dp,enabled=records.isNotEmpty())
        }
    }
    if(showSpeech)StudioSpeechDialog{showSpeech=false}
    if(showTemplates)Dialog(onDismissRequest={showTemplates=false}){
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=20.dp,brush=DialogGradient){Column(Modifier.heightIn(max=580.dp).verticalScroll(rememberScrollState()).padding(12.dp)){
            StudioTemplateGallery{t->prompt=t.prompt;style=t.style;selectModel("klein");ratio=t.ratio;prefs.edit().putString("ratio",ratio).apply();showTemplates=false;page=StudioPage.GENERATE.name}
            AksaraButton("Tutup",{showTemplates=false},Modifier.fillMaxWidth(),height=36.dp)
        }}
    }
    if(showIdeas)StudioIdeas({prompt=it;showIdeas=false;page=StudioPage.GENERATE.name},{showIdeas=false})
    if(confirmDelete!=null)StudioConfirm("Padam karya ini daripada Studio?",{val id=confirmDelete!!;confirmDelete=null;scope.launch{store.delete(id);records=store.list()}},{confirmDelete=null})
    if(confirmClear)StudioConfirm("Kosongkan sejarah Studio? Imej eksport kekal.",{confirmClear=false;scope.launch{store.clear();records=emptyList();galleryPage=0}},{confirmClear=false})
    if(showViewer)preview?.let{StudioViewer(it.bitmap){showViewer=false}}
    Spacer(Modifier.height(12.dp))
}
