package my.aksara.nativeapp.feature.studio

import my.aksara.nativeapp.feature.chat.aksaraGlobalSelectionRow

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
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
internal fun StudioSectionHeader(title: String, note: String = "") {
    AksaraText(title, size=14f, weight=650, family=AksaraTypography.heading)
    if(note.isNotBlank()) AksaraText(note, size=11f, color=AksaraColors.muted)
    Spacer(Modifier.height(8.dp))
}

@Composable
internal fun StudioInput(value: String, onValueChange: (String) -> Unit, hint: String, height: androidx.compose.ui.unit.Dp) {
    AksaraGlassSurface(Modifier.fillMaxWidth().height(height), radius=17.dp, blur=7.dp,
        border=Color.Transparent,role=LiquidGlassRole.Row) {
        BasicTextField(value, onValueChange,
            modifier=Modifier.fillMaxSize().padding(12.dp).semantics { contentDescription=hint },
            textStyle=AksaraTypography.style(13f, 19f,color=uiTextColor(AksaraUnifiedGlass.primary)),
            cursorBrush=SolidColor(AksaraColors.foregroundInk),
            decorationBox={ inner ->
                Box {
                    if(value.isEmpty()) AksaraText(hint, size=12f, color=AksaraColors.muted)
                    inner()
                }
            })
    }
}

@Composable
internal fun StudioViewer(bitmap: Bitmap, title:String?=null, onEdit:(()->Unit)?=null, onClose: () -> Unit) {
    AksaraNativeGlassDialog(onDismissRequest=onClose, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        var zoom by remember { mutableFloatStateOf(1f) }
        var shift by remember { mutableStateOf(Offset.Zero) }
        AksaraGlassSurface(Modifier.fillMaxSize().padding(horizontal=12.dp,vertical=8.dp),radius=27.dp,role=LiquidGlassRole.Modal,border=Color.Transparent) {
        Column(Modifier.fillMaxSize().padding(15.dp)) {
            my.aksara.nativeapp.feature.chat.AksaraDialogHeader(title?:uiLabel("Image Preview","Pratonton Imej"),onClose,size=16f)
            if(my.aksara.nativeapp.feature.chat.LocalWorkspaceInlineActivity.current) CompositionLocalProvider(my.aksara.nativeapp.feature.chat.LocalWorkspaceIslandOpen provides null){
                my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity(false,forceVisible=true)
            }
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().pointerInput(Unit) {
                detectTransformGestures { _, pan, factor, _ ->
                    zoom=(zoom * factor).coerceIn(1f, 5f)
                    shift=if(zoom>1f)shift+pan else Offset.Zero
                }
            }, contentAlignment=Alignment.Center) {
                Image(bitmap.asImageBitmap(), uiLabel("Full image view","Paparan imej penuh"), Modifier.fillMaxSize()
                    .graphicsLayer(scaleX=zoom,scaleY=zoom,translationX=shift.x,translationY=shift.y),
                    contentScale=ContentScale.Fit)
            }
            if(onEdit!=null){Spacer(Modifier.height(10.dp));AksaraButton(uiLabel("Edit in Editor","Sunting dalam Editor"),onEdit,Modifier.fillMaxWidth(),height=40.dp,size=12f)}
        }
        }
    }
}

@Composable
internal fun StudioConfirm(title: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AksaraNativeGlassDialog(onDismissRequest=onCancel) {
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
                AksaraText(title,size=14f,weight=600)
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    AksaraButton(uiLabel("Cancel","Batal"),onCancel,Modifier.weight(1f))
                    AksaraButton(uiLabel("Confirm","Sahkan"),onConfirm,Modifier.weight(1f))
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
        Image(thumb!!.asImageBitmap(),uiLabel("Studio image in Chat","Imej Studio dalam chat"),Modifier.fillMaxWidth().heightIn(max=320.dp).padding(10.dp).aksaraBouncyClick{
            scope.launch{full=store.list().firstOrNull{it.id==id}?.let{store.bitmap(it)}}
        }.clip(RoundedCornerShape(12.dp)),contentScale=ContentScale.Fit)
        AksaraText(uiLabel("Tap to view full image","Sentuh untuk lihat penuh"),Modifier.padding(horizontal=12.dp,vertical=5.dp),size=10f,color=AksaraColors.muted)
    }else AksaraText(uiLabel("Preview unavailable or image deleted.","Pratonton belum tersedia atau imej telah dipadam."),Modifier.padding(12.dp),size=10f,color=AksaraColors.muted)
    full?.let{StudioViewer(it){full=null}}
}

@Composable
private fun StudioIdeas(onPick:(String)->Unit,onClose:()->Unit) {
    var category by remember{mutableStateOf("Semua")}
    var round by remember{mutableIntStateOf(0)}
    val filtered=StudioPromptIdeas.all.filter{category=="Semua"||it.category==category}
    val start=if(filtered.isEmpty())0 else round*4%filtered.size
    val visible=(filtered.drop(start)+filtered.take(start)).take(4)
    AksaraNativeGlassDialog(onDismissRequest=onClose) {
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().heightIn(max=580.dp).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                my.aksara.nativeapp.feature.chat.AksaraDialogHeader(uiLabel("Prompt Ideas","Idea Prompt"),onClose,size=17f)
                StudioPromptIdeas.categories.chunked(3).forEach{group->
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){group.forEach{c->AksaraButton(uiLabel(studioIdeaCategoryEnglish(c),c),{category=c;round=0},Modifier.weight(1f),height=32.dp,size=10f,contentColor=if(category==c)AksaraColors.foregroundInk else AksaraColors.text)}}
                }
                visible.forEach{idea->
                    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick{onPick(idea.prompt)},radius=12.dp,blur=4.dp){
                        Column(Modifier.padding(10.dp)){AksaraText(uiLabel(studioIdeaTitleEnglish(idea.title),idea.title),size=12f,weight=650,color=AksaraColors.foregroundInk);AksaraText(idea.prompt,size=10.5f,line=15f,color=AksaraColors.muted)}
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton(uiLabel("More ideas","Idea lain"),{round++},Modifier.weight(1f),height=36.dp)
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
    val english=uiLabel("en","ms")=="en"
    fun localized(en:String,ms:String)=if(english)en else ms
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
    var message by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var busy by remember{mutableStateOf(false)}
    my.aksara.nativeapp.feature.chat.RegisterWorkspaceCancellation("Generate Image",busy){job?.cancel()}
    var enhanced by remember{mutableStateOf<String?>(null)}
    var enhanceJob by remember{mutableStateOf<Job?>(null)}
    var enhancing by remember{mutableStateOf(false)}
    my.aksara.nativeapp.feature.chat.RegisterWorkspaceCancellation("Studio Prompt",enhancing){enhanceJob?.cancel()}
    LaunchedEffect(enhancing){my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("studio.enhance",if(enhancing)"running" else "idle")}
    // A prompt the owner approved in Chat or Voice. It is only written here; making the image stays the owner's button.
    val handed=my.aksara.nativeapp.feature.chat.ExploreLaunch.words[my.aksara.nativeapp.feature.dashboard.DashboardModules.STUDIO_ROUTE]
    LaunchedEffect(handed){
        if(handed!=null){
            enhanceJob?.cancel();enhanced=null
            page=StudioPage.GENERATE.name;prompt=handed
            my.aksara.nativeapp.feature.chat.ExploreLaunch.words.remove(my.aksara.nativeapp.feature.dashboard.DashboardModules.STUDIO_ROUTE)
        }
    }
    // One presentation route; no independent flags that can stack native dialogs.
    var studioDialog by remember{mutableStateOf<String?>(null)}
    var confirmDelete by remember{mutableStateOf<String?>(null)}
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
                    check(bitmap.compress(if(mask)Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY,if(mask)100 else 85,output)){"Image could not be read."}
                    Base64.encodeToString(output.toByteArray(),Base64.NO_WRAP).also{require(it.length<=600000){"Image is too large."}}
                }finally{bitmap.recycle()}
            }
            if(mask)hordeMask=encoded else hordeSource=encoded
            message=if(mask)localized("Mask ready.","Mask tersedia.") else localized("Source image ready.","Imej sumber tersedia.")
        }catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:localized("Could not read image.","Imej tidak dapat dibaca.")}
        finally{picking--}
    }}
    val sourcePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)loadHorde(uri,false)}
    val maskPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)loadHorde(uri,true)}

    var search by rememberSaveable{mutableStateOf("")}
    val bus by my.aksara.nativeapp.feature.chat.NativeRuntimeBus.state.collectAsState()
    LaunchedEffect(bus.latest["studio.history"]?.at){
        try{records=store.list()}catch(e:CancellationException){throw e}catch(_:Exception){message=localized("Could not read history.","Sejarah tidak dapat dibaca.")}
    }
    DisposableEffect(Unit){onDispose{job?.cancel();enhanceJob?.cancel();if(enhancing)my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("studio.enhance","idle");if(busy)my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("studio.generate","idle")}}
    fun selectModel(id:String){model=id;if(id!="klein"){ratio="1:1";seedDraft=""};prefs.edit().putString("model",model).putString("ratio",ratio).apply()}
    fun generate(replay:StudioPreview?=null,variation:Boolean=false){
        if(busy||picking>0)return
        val selected=if(replay!=null)cloudModelId(replay.model)?:run{message=localized("This older record can be viewed but cannot be regenerated with its original engine. Use its prompt as a cloud draft.","Rekod lama boleh dilihat, tetapi tidak boleh dijana semula dengan enjin asal. Guna prompt sebagai draf Cloud.");return}else model
        val clean=try{StudioRules.prompt(replay?.prompt?:prompt)}catch(e:Exception){message=e.message.orEmpty();return}
        val r=if(selected=="klein")replay?.ratio?:ratio else "1:1"
        val q=if(selected=="horde")"balanced" else replay?.quality?:quality
        val st=replay?.style?:style
        val seed=try{if(selected!="klein")null else if(variation)newStudioSeed()else if(replay!=null)replay.seed else StudioRules.seed(seedDraft)}catch(e:Exception){message=e.message.orEmpty();return}
        try{StudioRules.cloud(selected,r,q,seed)}catch(e:Exception){message=e.message.orEmpty();return}
        val edit=if(selected=="horde"&&replay==null&&hordeMode!="txt2img"){
            val source=hordeSource?:run{message=localized("Select a source image first.","Pilih imej sumber dahulu.");return}
            val mask=if(hordeMode=="inpainting")hordeMask?:run{message=localized("Select a black and white mask first.","Pilih mask hitam putih dahulu.");return}else null
            StudioGateway.HordeEdit(hordeMode,source,mask)
        }else null
        busy=true;message=localized("Generating image…","Studio Cloud sedang menghasilkan imej…")
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("studio.generate","running")
        job=scope.launch{
            val began=SystemClock.elapsedRealtime()
            try{
                val result=StudioGateway.generate(clean,selected,st,q,r,seed,edit)
                val elapsed=SystemClock.elapsedRealtime()-began
                val resultLabel=result.model+(edit?.let{" · "+it.mode}?:"")
                preview=StudioPreview(result.bitmap,StudioEngine.CLOUD,resultLabel,clean,elapsed,r,q,seed,st)
                page=StudioPage.GENERATE.name
                try{store.save(result.bitmap,"CLOUD",resultLabel,clean,elapsed,seed,r,q,st);records=store.list();message=localized("Image saved in Studio.","Imej siap · disimpan dalam Studio.")}
                catch(e:CancellationException){throw e}catch(_:Exception){message=localized("Image ready; history save failed.","Imej siap; simpanan sejarah gagal.")}
            }catch(e:CancellationException){message=localized("Generation stopped. Draft retained.","Permintaan dihentikan. Draf dikekalkan.");throw e}
            catch(e:Exception){message=e.message?:localized("Generation failed.","Penjanaan gagal.")}
            finally{busy=false;job=null;my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("studio.generate","idle")}
        }
    }
    fun open(record:StudioRecord){scope.launch{try{
        val bitmap=store.bitmap(record)?:run{message=localized("Could not read image.","Imej tidak dapat dibaca.");return@launch}
        preview=StudioPreview(bitmap,if(record.engine=="LOCAL")StudioEngine.LOCAL else StudioEngine.CLOUD,record.model,record.prompt,record.durationMs,record.ratio,record.quality,record.seed,record.style)
        if(studioDialog==null)studioDialog="viewer"
    }catch(e:CancellationException){throw e}catch(_:Exception){message=localized("Could not read image.","Imej tidak dapat dibaca.")}}}
    fun remove(work:suspend()->Unit){scope.launch{
        try{work();message=""}catch(e:CancellationException){throw e}catch(_:Exception){message=localized("Not everything could be deleted. Try again.","Tidak semua dapat dipadam. Cuba lagi.")}
        try{records=store.list()}catch(e:CancellationException){throw e}catch(_:Exception){}
    }}
    fun usePrompt(record:StudioRecord){prompt=record.prompt;selectModel(cloudModelId(record.model)?:"klein");ratio=if(model=="klein"&&record.ratio in StudioRules.cloudRatios)record.ratio else "1:1";quality=record.quality.takeIf{it in StudioRules.cloudQualities}?:"balanced";style=record.style;seedDraft=if(model=="klein")record.seed?.toString().orEmpty() else "";prefs.edit().putString("ratio",ratio).putString("quality",quality).apply();page=StudioPage.GENERATE.name}
    val editorAvailable=remember(context){StudioEditor.available(context)}
    fun edit(item:StudioPreview){scope.launch{try{StudioEditor.open(context,item.bitmap)}catch(e:CancellationException){throw e}catch(_:Exception){message=localized("Editor could not be opened.","Editor tidak dapat dibuka.")}}}
    val enhancedDraftLabel=uiLabel("Enhanced draft","Draf perkemas")
    fun copy(value:String){(context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Studio prompt",value));message=localized("Prompt copied.","Prompt disalin.")}
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
        listOf(StudioPage.GENERATE to uiLabel("Canvas","Kanvas"),StudioPage.GALLERY to uiLabel("Gallery","Galeri"),StudioPage.HISTORY to uiLabel("History","Sejarah"),StudioPage.SETTINGS to uiLabel("Settings","Tetapan")).forEach{(p,label)->
            AksaraButton(label,{page=p.name},Modifier.weight(1f),size=10f,height=36.dp,radius=12.dp,contentColor=if(page==p.name)AksaraColors.foregroundInk else AksaraColors.muted)
        }
    }
    Spacer(Modifier.height(12.dp))
    when(page){
        StudioPage.GENERATE.name->{
            AksaraGlassSurface(Modifier.fillMaxWidth().height(230.dp),radius=22.dp,blur=5.dp,border=Color.Transparent,role=LiquidGlassRole.Row){
                val item=preview
                if(item!=null)Image(item.bitmap.asImageBitmap(),uiLabel("Studio canvas","Kanvas Studio"),Modifier.fillMaxSize().padding(4.dp).aksaraBouncyClick{studioDialog="viewer"}.clip(RoundedCornerShape(18.dp)),contentScale=ContentScale.Fit)
                else Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally){
                    AksaraIcon("image",Modifier.size(40.dp),AksaraUnifiedGlass.primary)
                    AksaraText(if(busy)uiLabel("Generating image…","Sedang menjana imej…") else uiLabel("Empty canvas","Kanvas kosong"),size=16f,weight=650)
                }
                AksaraGlassSurface(Modifier.align(Alignment.TopStart).padding(9.dp),radius=8.dp,blur=5.dp,border=Color.Transparent,role=LiquidGlassRole.Row){
                    Box(Modifier.padding(7.dp)){
                    AksaraText((item?.model?:when(model){"klein"->"FLUX.2 Klein";"schnell"->"FLUX.1 Schnell";"horde"->"AI Horde Queue";else->"OVH Beta"})+" · "+(item?.ratio?:ratio),size=10f,color=AksaraUnifiedGlass.primary)
                    }
                }
            }
            if(preview!=null){
                val item=preview!!
                Spacer(Modifier.height(6.dp))
                AksaraText(item.bitmap.width.toString()+"×"+item.bitmap.height+" · "+String.format(Locale.US,"%.1f",item.elapsed/1000.0)+"s",size=10f,color=AksaraColors.muted)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    AksaraButton(uiLabel("Export","Eksport"),{scope.launch{try{message=localized("Exported: ","Dieksport: ")+StudioGateway.save(context,item.bitmap)}catch(e:Exception){message=e.message.orEmpty()}}},Modifier.weight(1f),height=34.dp,size=10f)
                    AksaraButton(uiLabel("Copy","Salin"),{copy(item.prompt)},Modifier.weight(1f),height=34.dp,size=10f)
                    AksaraButton(uiLabel("Variation","Variasi"),{generate(item,true)},Modifier.weight(1f),height=34.dp,size=10f,enabled=!busy&&cloudModelId(item.model)=="klein")
                    AksaraButton(uiLabel("Regenerate","Ulang"),{generate(item)},Modifier.weight(1f),height=34.dp,size=10f,enabled=!busy&&cloudModelId(item.model)!=null)
                }
                if(editorAvailable){Spacer(Modifier.height(5.dp));AksaraButton(uiLabel("Edit in Editor","Sunting dalam Editor"),{edit(item)},Modifier.fillMaxWidth(),height=34.dp,size=10f)}
            }
            Spacer(Modifier.height(11.dp))
            Row(verticalAlignment=Alignment.CenterVertically){AksaraText(uiLabel("Creative prompt","Arahan kreatif"),Modifier.weight(1f),size=13f,weight=650);AksaraText(prompt.length.toString()+"/1200",size=10f,color=AksaraColors.muted)}
            Spacer(Modifier.height(4.dp))
            StudioInput(prompt,{prompt=it},uiLabel("What do you want to see?","Apa yang kau nak lihat?"),94.dp)
            Spacer(Modifier.height(7.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                AksaraButton(uiLabel("Image templates","Template Imej"),{studioDialog="templates"},Modifier.weight(1.3f),size=10f,height=34.dp)
                AksaraButton(uiLabel("Prompt ideas","Idea Prompt"),{studioDialog="ideas"},Modifier.weight(1f),size=10f,height=34.dp)
                AksaraButton(if(enhancing)uiLabel("Processing","Memproses") else uiLabel("Enhance","Perkemas"),{if(!enhancing){enhancing=true;enhanceJob=scope.launch{try{enhanced=StudioGateway.enhance(prompt)}catch(e:CancellationException){throw e}catch(e:Exception){message=e.message.orEmpty()}finally{enhancing=false}}}},Modifier.weight(1f),size=10f,height=34.dp,enabled=prompt.isNotBlank()&&!enhancing)
            }
            if(enhanced!=null){
                StudioSectionHeader(uiLabel("Enhanced draft","Draf diperkemas"))
                StudioInput(enhanced.orEmpty(),{enhanced=it},enhancedDraftLabel,100.dp)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){AksaraButton(uiLabel("Cancel","Batal"),{enhanced=null},Modifier.weight(1f));AksaraButton(uiLabel("Use draft","Guna draf"),{prompt=enhanced.orEmpty();enhanced=null},Modifier.weight(1f))}
            }
            if(model=="horde"){
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    listOf("txt2img" to uiLabel("Text","Teks"), "img2img" to uiLabel("Image","Imej"), "inpainting" to "Mask").forEach{(id,label)->
                        AksaraButton(label,{hordeMode=id},Modifier.weight(1f),size=10f,height=32.dp,enabled=!busy&&picking==0,contentColor=if(hordeMode==id)AksaraColors.foregroundInk else AksaraColors.muted)
                    }
                }
                if(hordeMode!="txt2img"){
                    AksaraText(uiLabel("Images are sent to AI Horde volunteers. Do not use sensitive images. Size 512×512.","Imej dihantar kepada sukarelawan AI Horde. Jangan guna imej sensitif. Saiz 512×512."),size=10f,color=AksaraColors.muted)
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        AksaraButton(if(hordeSource==null)uiLabel("Select image","Pilih imej") else uiLabel("Change image","Tukar imej"),{sourcePicker.launch("image/*")},Modifier.weight(1f),size=10f,height=34.dp,enabled=!busy&&picking==0)
                        if(hordeMode=="inpainting")AksaraButton(if(hordeMask==null)uiLabel("Select mask","Pilih mask") else uiLabel("Change mask","Tukar mask"),{maskPicker.launch("image/*")},Modifier.weight(1f),size=10f,height=34.dp,enabled=!busy&&picking==0)
                    }
                    if(hordeMode=="inpainting")AksaraText(uiLabel("White mask: area to modify. Black: area to preserve.","Mask putih: kawasan diubah. Hitam: kawasan dikekalkan."),size=10f,color=AksaraColors.muted)
                    AksaraButton(uiLabel("Clear images","Kosongkan imej"),{hordeSource=null;hordeMask=null},Modifier.fillMaxWidth(),size=10f,height=30.dp,enabled=!busy&&picking==0)
                }
            }
            Spacer(Modifier.height(8.dp))
            AksaraButton(if(busy)uiLabel("Stop generation","Hentikan penjanaan") else uiLabel("Generate Image","Jana imej"),{if(busy)job?.cancel()else generate()},Modifier.fillMaxWidth(),height=47.dp,size=14f,enabled=busy||prompt.isNotBlank()&&picking==0,contentColor=AksaraSemanticColour.primary)
            if(message.isNotBlank()){Spacer(Modifier.height(5.dp));AksaraText(message,size=10.5f,line=15f,color=AksaraColors.muted)}
        }
        StudioPage.GALLERY.name,StudioPage.HISTORY.name->{
            val gallery=page==StudioPage.GALLERY.name
            AksaraText(if(gallery)uiLabel("Image Gallery","Galeri Imej") else uiLabel("Generation History","Sejarah penjanaan"),size=14f,weight=650,family=AksaraTypography.heading)
            Spacer(Modifier.height(8.dp))
            AksaraGlobalSearchField(value=search,onValueChange={search=it},modifier=Modifier.fillMaxWidth(),contentDescription=if(gallery)uiLabel("Search Studio Gallery","Carian Galeri Studio") else uiLabel("Search Studio History","Carian Sejarah Studio"),maxLength=100)
            Spacer(Modifier.height(8.dp))
            val found=records.filter{search.isBlank()||it.prompt.contains(search,true)||it.model.contains(search,true)}
            // One continuous, virtualized list: no page counters or navigation arrows.
            key(page,search) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=460.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(gallery) items(found.chunked(2),key={it.first().id}){group->
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){group.forEach{record->
                    AksaraGlassSurface(Modifier.weight(1f),radius=15.dp,blur=5.dp){
                        Column(Modifier.padding(7.dp)){
                            val thumb by produceState<Bitmap?>(null,record.id){value=store.thumbnail(record)}
                            if(thumb!=null)Image(thumb!!.asImageBitmap(),uiLabel("Image","Karya")+" "+record.model,Modifier.fillMaxWidth().aspectRatio(1f).aksaraBouncyClick{open(record)}.clip(RoundedCornerShape(10.dp)),contentScale=ContentScale.Crop)else Spacer(Modifier.fillMaxWidth().aspectRatio(1f))
                            AksaraText(record.model,size=10f,weight=650,color=AksaraColors.foregroundInk)
                            AksaraText(record.width.toString()+"×"+record.height,size=10f,color=AksaraColors.muted)
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){AksaraButton(uiLabel("Open","Buka"),{open(record)},Modifier.weight(1f),height=29.dp,size=10f);AksaraButton(uiLabel("Delete","Padam"),{confirmDelete=record.id;studioDialog="delete"},Modifier.weight(1f),height=29.dp,size=10f)}
                        }
                    }
                };if(group.size==1)Spacer(Modifier.weight(1f))}
                Spacer(Modifier.height(8.dp))
            }else items(found,key={it.id}){record->
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp){Column(Modifier.padding(10.dp)){
                    AksaraText(record.model+" · "+java.text.SimpleDateFormat("dd/MM HH:mm",Locale.getDefault()).format(java.util.Date(record.createdAt)),size=10f,color=AksaraColors.foregroundInk)
                    AksaraText(record.prompt.take(140),size=11f,line=15f)
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){AksaraButton(uiLabel("Open","Buka"),{open(record)},Modifier.weight(1f),height=32.dp,size=10f);AksaraButton(uiLabel("Use prompt","Guna prompt"),{usePrompt(record)},Modifier.weight(1f),height=32.dp,size=10f);AksaraButton(uiLabel("Delete","Padam"),{confirmDelete=record.id;studioDialog="delete"},Modifier.weight(1f),height=32.dp,size=10f)}
                }};Spacer(Modifier.height(7.dp))
            }

            }
            }
        }
        else->{
            StudioSectionHeader(uiLabel("Settings","Tetapan"))
            listOf(Triple("klein","FLUX.2 Klein",uiLabel("Flexible ratios · seed","Nisbah fleksibel · seed")),Triple("schnell","FLUX.1 Schnell",uiLabel("Fast · 1:1","Pantas · 1:1")),Triple("ovh","OVH Beta",uiLabel("Experimental · 1:1","Eksperimen · 1:1")),Triple("horde","AI Horde",uiLabel("Volunteer queue · 512×512","Giliran sukarelawan · 512×512"))).forEach{(id,label,note)->
                AksaraGlassSurface(Modifier.fillMaxWidth().aksaraGlobalSelectionRow(model==id){selectModel(id)},radius=13.dp,border=Color.Transparent){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){AksaraText(label,size=13f,weight=650);AksaraText(note,size=10f,color=AksaraColors.muted)}}};Spacer(Modifier.height(6.dp))
            }
            StudioSectionHeader(uiLabel("Aspect ratio","Nisbah"))
            my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(listOf("1:1","4:5","9:16","16:9","3:2"),ratio,optionEnabled={model=="klein"||it=="1:1"}){r->ratio=r;prefs.edit().putString("ratio",r).apply()}
            Spacer(Modifier.height(10.dp))
            StudioSectionHeader(uiLabel("Quality","Kualiti"))
            val qualityOptions=listOf("fast" to uiLabel("Fast","Pantas"),"balanced" to uiLabel("Balanced","Seimbang"),"detail" to "Detail")
            my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(qualityOptions.map{it.second},qualityOptions.firstOrNull{it.first==quality}?.second.orEmpty(),enabled=model!="horde"){choice->quality=qualityOptions.first{it.second==choice}.first;prefs.edit().putString("quality",quality).apply()}
            if(model=="klein"){
                Spacer(Modifier.height(10.dp))
                StudioSectionHeader("Seed")
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){StudioInput(seedDraft,{if(it.length<=10&&it.all(Char::isDigit))seedDraft=it},uiLabel("Automatic seed","Seed automatik"),40.dp)}
                    AksaraButton(uiLabel("Randomize seed","Rawakkan Seed"),{seedDraft=newStudioSeed().toString()},Modifier.widthIn(min=112.dp),height=40.dp,size=10f)
                }
            }
            Spacer(Modifier.height(10.dp))

            AksaraButton(uiLabel("Clear history","Kosongkan sejarah"),{studioDialog="clear"},Modifier.fillMaxWidth(),height=38.dp,enabled=records.isNotEmpty())
        }
    }
    when(studioDialog) {
        "templates"->AksaraNativeGlassDialog(onDismissRequest={studioDialog=null}){
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
                Column(Modifier.heightIn(max=580.dp).padding(12.dp)) {
                    my.aksara.nativeapp.feature.chat.AksaraDialogHeader(uiLabel("Image Templates","Templat Imej"),{studioDialog=null})
                    Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) {
                        StudioTemplateGallery{t->prompt=t.prompt;style=t.style;selectModel("klein");ratio=t.ratio;prefs.edit().putString("ratio",ratio).apply();studioDialog=null;page=StudioPage.GENERATE.name}
                    }
                }
            }
        }
        "ideas"->StudioIdeas({prompt=it;studioDialog=null;page=StudioPage.GENERATE.name},{studioDialog=null})
        "delete"->confirmDelete?.let{id->StudioConfirm(uiLabel("Delete this Studio work?","Padam karya ini daripada Studio?"),{confirmDelete=null;studioDialog=null;remove{store.delete(id)}},{confirmDelete=null;studioDialog=null})}
        "clear"->StudioConfirm(uiLabel("Clear Studio history? Exported images are kept.","Kosongkan sejarah Studio? Imej eksport kekal."),{studioDialog=null;remove{store.clear()}},{studioDialog=null})
        "viewer"->preview?.let{StudioViewer(it.bitmap,onEdit=if(editorAvailable)({studioDialog=null;edit(it)}) else null){studioDialog=null}}
    }
    Spacer(Modifier.height(12.dp))
}
