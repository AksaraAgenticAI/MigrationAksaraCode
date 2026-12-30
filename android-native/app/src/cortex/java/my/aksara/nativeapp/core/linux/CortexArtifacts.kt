package my.aksara.nativeapp.core.linux

import my.aksara.nativeapp.core.design.AksaraSemanticColour
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.AksaraUnifiedGlass
import my.aksara.nativeapp.core.design.LocalAksaraSurfaceColor
import my.aksara.nativeapp.core.design.uiLabel
import my.aksara.nativeapp.core.design.uiTextColor
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import my.aksara.nativeapp.core.storage.ArtifactReadPreview
import my.aksara.nativeapp.core.storage.ArtifactTextPreview
import my.aksara.nativeapp.core.storage.ArtifactStaticHtml
import my.aksara.nativeapp.core.storage.ArtifactAnimatedGif
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

/** A file the task's directory shows as created or changed since it started. */
internal data class CortexArtifact(val entry:CortexPreviewRuntime.StorageEntry,val change:Change,
    /** False outside Ubuntu Home, where Storage cannot preview or export: listed by path only. */
    val openable:Boolean=true) {
    /** [CHANGED]: written during the task, but the earlier scan did not reach its folder, so its age is unknown. */
    enum class Change { NEW, MODIFIED, CHANGED }
}
/** The Storage folder the task worked in, whether or not it changed anything there. */
internal data class CortexTaskProject(val folder:String,val existing:Boolean)

/** Compare bounded filesystem observations, never a model's claim that it wrote a file. */
internal object CortexArtifacts {
    /** [listed] holds the folders whose files were all seen. [base] is the scanned folder (Storage-relative). */
    data class Snapshot(val entries:Map<String,CortexPreviewRuntime.StorageEntry>,val partial:Boolean,
        val listed:Set<String> = emptySet(),val base:String="",val openable:Boolean=true)
    private const val MAX_DIRECTORIES=400
    private const val MAX_FILES=6000
    private const val MAX_DEPTH=8
    private const val BUDGET_MS=1500L
    /** Installed dependencies and bytecode: never a deliverable, and far larger than any project. */
    private val generated=setOf("node_modules","__pycache__","site-packages","dist-packages")
    /** Tools mark a virtual environment and a disposable cache folder with these files. */
    private val markers=setOf("pyvenv.cfg","CACHEDIR.TAG")

    /**
     * Observe the directory a task actually ran in, with exactly the names Storage may show: hidden engine state,
     * credentials and links are never listed, so every openable entry really opens. The Ubuntu root itself is
     * observed through Home; other folders outside Home (for example /tmp) are listed by guest path only.
     */
    suspend fun snapshot(context:Context,folder:File):Snapshot = withContext(Dispatchers.IO) {
        val home=CortexPreviewRuntime.home(context).canonicalFile
        val root=CortexAgentRuntime.root(context).canonicalFile
        val dir=folder.canonicalFile
        if(dir==home||dir==root)return@withContext walk(""){CortexPreviewRuntime.listStorage(context,it)}
        if(dir.path.startsWith(home.path+"/"))return@withContext walk(dir.path.removePrefix(home.path+"/")){CortexPreviewRuntime.listStorage(context,it)}
        val guest=CortexWorkingDirectory.guestOf(listOf(root.path),dir.path)?:error("Directory outside Ubuntu")
        walk(guest){relative->
            val entries=Files.newDirectoryStream(File(root,relative.removePrefix("/")).toPath()).use{stream->
                stream.mapNotNull{child->
                    val name=child.fileName.toString()
                    val directory=Files.isDirectory(child,LinkOption.NOFOLLOW_LINKS)
                    if(CortexPreviewRuntime.privateStorageName(name)||!directory&&!Files.isRegularFile(child,LinkOption.NOFOLLOW_LINKS))null
                    else child.toFile().let{CortexPreviewRuntime.StorageEntry(name,relative.trimEnd('/')+"/"+name,directory,if(directory)0L else it.length(),it.lastModified())}
                }
            }
            CortexPreviewRuntime.StorageListing(entries,false)
        }.copy(openable=false)
    }
    /** Breadth first, so every project near the start is seen before any one of them is explored deeply. */
    internal suspend fun walk(start:String,clock:()->Long={System.nanoTime()/1_000_000},list:suspend (String)->CortexPreviewRuntime.StorageListing):Snapshot {
        val rows=linkedMapOf<String,CortexPreviewRuntime.StorageEntry>()
        val listed=linkedSetOf<String>()
        val pending=ArrayDeque(listOf(start to 0))
        val deadline=clock()+BUDGET_MS
        var partial=false
        while(pending.isNotEmpty()){
            if(listed.size>=MAX_DIRECTORIES||rows.size>=MAX_FILES||clock()>deadline){partial=true;break}
            val (relative,depth)=pending.removeFirst()
            val listing=try{list(relative)}catch(e:CancellationException){throw e}catch(e:Exception){if(relative==start)throw e;partial=true;continue}
            if(listing.entries.any{!it.directory&&it.name in markers})continue
            if(listing.truncated)partial=true else listed+=relative
            for(entry in listing.entries){
                if(!entry.directory)rows[entry.relative]=entry
                else if(entry.name !in generated){if(depth<MAX_DEPTH)pending.addLast(entry.relative to depth+1) else partial=true}
            }
        }
        return Snapshot(rows,partial,listed,start)
    }
    private fun parent(path:String)=path.substringBeforeLast('/',"")
    /** Newest first. A file missing from an incomplete earlier scan counts only when it was written since [sinceMs]. */
    fun changes(before:Snapshot?,after:Snapshot,sinceMs:Long):List<CortexArtifact> =
        after.entries.values.mapNotNull{entry->
            val old=before?.entries?.get(entry.relative)
            val change=when{
                old!=null->if(old.bytes!=entry.bytes||old.modified!=entry.modified)CortexArtifact.Change.MODIFIED else null
                before!=null&&(!before.partial||parent(entry.relative) in before.listed)->CortexArtifact.Change.NEW
                entry.modified>=sinceMs->CortexArtifact.Change.CHANGED
                else->null
            }
            change?.let{CortexArtifact(entry,it,after.openable)}
        }.sortedByDescending{it.entry.modified}
    /**
     * The project is the task's own directory, or, for a task started in Home, the folder in Home that its changes
     * and tool calls point at. [touched] are guest paths named by structured tool input.
     */
    fun project(before:Snapshot?,after:Snapshot,changes:List<CortexArtifact>,touched:List<String>):CortexTaskProject? {
        if(!after.openable)return null
        val folder=after.base.ifEmpty{
            val folders=after.listed
            fun top(path:String):String?{
                val parts=path.split('/').filter{it.isNotEmpty()}
                val depth=if(parts.firstOrNull()=="aksara-agent-workspace")2 else 1
                return parts.take(depth).joinToString("/").takeIf{parts.size>=depth&&it in folders}
            }
            (changes.mapNotNull{top(it.entry.relative)}+touched.filter{it.startsWith("/home/")}.mapNotNull{top(it.removePrefix("/home/"))})
                .groupingBy{it}.eachCount().maxByOrNull{it.value}?.key?:return null
        }
        return CortexTaskProject(folder,before!=null&&(folder in before.listed||before.entries.keys.any{it.startsWith("$folder/")}))
    }
    fun within(snapshot:Snapshot,project:CortexTaskProject?):List<String> =
        if(project==null)emptyList() else snapshot.entries.values.filter{it.bytes>0&&it.relative.startsWith(project.folder+"/")}.map{it.relative}
    fun interpreter(name:String)=when(name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)){
        "py"->"python3";"sh","bash"->"bash";"js","mjs","cjs"->"node";else->null
    }
    fun mime(name:String):String=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.',"").lowercase(java.util.Locale.ROOT))?:"application/octet-stream"
    fun isText(name:String)=ArtifactReadPreview.isText(name)||sourceSuffix(name)!=null
    /** Translate a one-based UTF-16 LSP location without clamping a foreign/stale result. */
    fun sourceOffset(text:String,line:Int,column:Int):Int? {
        if(line<1||column<1)return null
        var start=0
        repeat(line-1){
            val next=text.indexOf('\n',start)
            if(next<0)return null
            start=next+1
        }
        val end=text.indexOf('\n',start).let{if(it<0)text.length else it}
        val length=end-start
        return if(column-1<=length)start+column-1 else null
    }
    fun sourceHash(text:String):String=java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    fun sourceSuffix(name:String):String?=("."+name.substringAfterLast('.',"").lowercase(java.util.Locale.ROOT)).takeIf{it in setOf(".c",".cpp",".cc",".cxx",".h",".hpp",".py",".pyi",".go",".rs",".kt",".java",".lua",".ts",".tsx",".js",".jsx")}
    suspend fun readSource(context:Context,relative:String):String=withContext(Dispatchers.IO){
        require(sourceSuffix(relative)!=null)
        val f=CortexPreviewRuntime.exportSource(context,relative)
        val raw=Files.newInputStream(f.toPath(),LinkOption.NOFOLLOW_LINKS).use{it.readNBytes(65537)}
        require(raw.size<=65536&&!raw.contains(0.toByte()))
        Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(raw)).toString()
    }
    /** Publish a distinct revision; never overwrite a file another agent may be editing. */
    suspend fun saveSourceRevision(context:Context,relative:String,source:String):String=withContext(Dispatchers.IO){
        require(relative.startsWith("aksara-agent-workspace/"))
        val suffix=requireNotNull(sourceSuffix(relative))
        val raw=source.toByteArray(Charsets.UTF_8)
        require(raw.size<=65536&&!raw.contains(0.toByte()))
        val original=CortexPreviewRuntime.exportSource(context,relative)
        val parent=requireNotNull(original.parentFile)
        val stem=original.name.substringBeforeLast('.').take(96)
        val target=File(parent,stem+".edited-"+UUID.randomUUID().toString().take(12)+suffix)
        val temp=File.createTempFile(".aksara-source-",".tmp",parent)
        try{
            temp.outputStream().use{it.write(raw);it.fd.sync()}
            check(CortexPreviewRuntime.exportSource(context,relative)==original)
            check(LinuxPublishOnce.publish(temp,target)){"Revision name already exists"}
            target.name
        }finally{temp.delete()}
    }
    suspend fun shareUri(context:Context,relative:String):android.net.Uri=withContext(Dispatchers.IO){
        val source=CortexPreviewRuntime.exportSource(context,relative)
        val limit=256L*1024*1024
        require(source.length() in 0..limit){"File exceeds the 256 MiB preview limit."}
        val cache=File(context.cacheDir,"cortex-open").apply{mkdirs()}
        // Only copies in our own private staging directory are exposed through FileProvider.
        cache.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>24*60*60*1000L}?.forEach{it.deleteRecursively()}
        val folder=File(cache,UUID.randomUUID().toString()).apply{check(mkdir())}
        val output=File(folder,source.name)
        try{
            Files.newInputStream(source.toPath(),LinkOption.NOFOLLOW_LINKS).use{input->output.outputStream().use{out->
                val buffer=ByteArray(65536);var total=0L
                while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=limit);out.write(buffer,0,n)}
            }}
            FileProvider.getUriForFile(context,context.packageName+".autonomous.files",output)
        }catch(e:Exception){folder.deleteRecursively();throw e}
    }
}

internal data class CortexProjectBuffer(val request:CortexProjectRequest,val slot:CortexSlot,val source:String,val offset:Int=0)

@Composable
internal fun CortexArtifactPreview(relative:String,vm:CortexPreviewViewModel,onClose:()->Unit,onExport:()->Unit,initialPosition:Pair<Int,Int>?=null,onRelated:((CortexPreviewRuntime.StorageEntry,Pair<Int,Int>)->Unit)?=null,buffer:CortexProjectBuffer?=null,onDefinition:((String,Int,Int)->Unit)?=null){
    val project=buffer?.request
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val name=relative.substringAfterLast('/')
    val mime=CortexArtifacts.mime(name)
    var text by remember(relative){mutableStateOf<String?>(null)}
    var image by remember(relative){mutableStateOf<Bitmap?>(null)}
    var pdfPage by remember(relative){mutableIntStateOf(0)}
    var pdfCount by remember(relative){mutableIntStateOf(0)}
    var file by remember(relative){mutableStateOf<File?>(null)}
    var error by remember(relative){mutableStateOf("")}
    var loading by remember(relative){mutableStateOf(true)}
    var play by remember(relative){mutableStateOf(false)}
    var renderHtml by remember(relative){mutableStateOf(false)}
    var run by remember(relative){mutableStateOf(false)}
    var sharing by remember(relative){mutableStateOf(false)}
    val accent=uiTextColor(AksaraUnifiedGlass.primary)
    val workspace=relative.split('/').takeIf{it.size>=3&&it.first()=="aksara-agent-workspace"}?.get(1)
    val suffix=CortexArtifacts.sourceSuffix(name)
    val editorSlot=buffer?.slot?:listOf(vm.selectedSlot,CortexSlot.OPENCODE).distinct().firstOrNull{it!=CortexSlot.MAIN&&workspace!=null&&vm.nativeAgents.state(it).workspace==workspace}
    var editing by remember(relative){mutableStateOf(false)}
    var editorValue by remember(relative){mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))}
    val draft=editorValue.text
    var original by remember(relative){mutableStateOf("")}
    var diskHash by remember(relative){mutableStateOf("")}
    var writeConsent by remember(relative){mutableStateOf(false)}
    var checking by remember(relative){mutableStateOf(false)}
    var results by remember(relative){mutableStateOf(emptyList<String>())}
    var inspectedDraft by remember(relative){mutableStateOf<String?>(null)}
    var inspectedCursor by remember(relative){mutableStateOf<Int?>(null)}
    val clipboard=androidx.compose.ui.platform.LocalClipboardManager.current
    val closeWarning=uiLabel("Save a copy or discard the edited buffer before closing.","Simpan salinan atau buang buffer yang diedit sebelum menutup.")
    val busyWarning=uiLabel("Workspace engine is busy.","Engine workspace sedang sibuk.")
    val invalidSource=uiLabel("Source is not bounded UTF-8 text.","Sumber bukan teks UTF-8 dalam had.")
    val saveFailure=uiLabel("Revision could not be saved.","Revisi tidak dapat disimpan.")
    val originalSaved=uiLabel("Original saved","Fail asal disimpan")
    val navigationFailure=uiLabel("Definition file or location is no longer available.","Fail atau lokasi definisi tidak lagi tersedia.")
    var savedName by remember(relative){mutableStateOf("")}
    var saving by remember(relative){mutableStateOf(false)}
    var debugConsent by remember(relative){mutableStateOf(false)}
    var attachMode by remember(relative){mutableStateOf(false)}
    var projectConsent by remember(relative){mutableStateOf(false)}
    var liveSession by remember(relative){mutableStateOf<CortexInspectorSession?>(null)}
    var sessionKind by remember(relative){mutableStateOf("")}
    DisposableEffect(liveSession){val owned=liveSession;onDispose{owned?.close()}}
    val sessionActive=liveSession?.let{!it.finished}==true
    fun endSession(){liveSession?.close();liveSession=null;sessionKind="";inspectedDraft=null;inspectedCursor=null;results=emptyList()}
    fun closeEditor(){if(!checking&&!saving){if(editing&&draft!=original){error=closeWarning}else{endSession();onClose()}}}
    LaunchedEffect(relative,pdfPage){
        if(buffer!=null){
            original=buffer.source
            diskHash=CortexArtifacts.sourceHash(original)
            editorValue=androidx.compose.ui.text.input.TextFieldValue(original,selection=androidx.compose.ui.text.TextRange(buffer.offset))
            editing=true
            loading=false
            return@LaunchedEffect
        }
        loading=true
        try{
            val f=withContext(Dispatchers.IO){CortexPreviewRuntime.exportSource(context,relative)}
            file=f
            if(name.endsWith(".zip",true)||name.endsWith(".docx",true)||name.endsWith(".xlsx",true)||name.endsWith(".pptx",true)||name.endsWith(".ods",true)){
                text=withContext(Dispatchers.IO){ArtifactReadPreview.archive(f)}
            }else if(CortexArtifacts.isText(name)){
                text=withContext(Dispatchers.IO){ArtifactReadPreview.readText(f)}
                if(initialPosition!=null&&editorSlot!=null&&suffix!=null){
                    original=CortexArtifacts.readSource(context,relative)
                    diskHash=CortexArtifacts.sourceHash(original)
                    val offset=requireNotNull(CortexArtifacts.sourceOffset(original,initialPosition.first,initialPosition.second))
                    editorValue=androidx.compose.ui.text.input.TextFieldValue(original,selection=androidx.compose.ui.text.TextRange(offset));editing=true
                }
            }else if(mime.startsWith("image/")&&mime!="image/gif"){
                image=withContext(Dispatchers.IO){ArtifactReadPreview.image(f)}
            }else if(mime=="application/pdf"){
                val pdf=withContext(Dispatchers.IO){ArtifactReadPreview.pdf(f,pdfPage)}
                image=pdf.bitmap;pdfCount=pdf.count
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message.orEmpty().ifBlank{"Preview unavailable"}}
        finally{loading=false}
    }
    my.aksara.nativeapp.core.design.AksaraGlassAlertDialog(onDismissRequest={closeEditor()},title={Text(if(project==null)name else project.target.label+" · "+project.path,maxLines=4,color=accent)},
        text={Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
            if(loading)LinearProgressIndicator(Modifier.fillMaxWidth(),color=accent,trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
            if(error.isNotBlank())Text(error,color=Color(0xFFE07A88),fontSize=12.sp)
            val f=file
            if(f!=null||buffer!=null&&editing){
                if(f!=null)Text(mime+" · "+f.length()+" bytes",fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                if(project!=null)Text(uiLabel("Save, language tools and debugging send this buffer to the displayed target. Debug runs code there.","Simpan, alat bahasa dan debug menghantar buffer ini ke sasaran tertera. Debug menjalankan kod di sana."),fontSize=11.sp,color=accent)
                if(run)CortexArtifactTerminal(relative,vm,onError={error=it})
                else if(play&&(mime.startsWith("video/")||mime.startsWith("audio/")))AndroidView(
                    factory={ctx->android.widget.VideoView(ctx).apply{
                        setVideoPath(requireNotNull(f).absolutePath)
                        setMediaController(android.widget.MediaController(ctx).also{it.setAnchorView(this)})
                        setOnPreparedListener{start()}
                        setOnErrorListener{_,_,_->error="Media playback unavailable";true}
                    }},modifier=Modifier.fillMaxWidth().height(220.dp),onRelease={it.stopPlayback()})
                else if(image!=null)Image(image!!.asImageBitmap(),contentDescription=name,modifier=Modifier.fillMaxWidth().heightIn(max=280.dp))
                else if(name.endsWith(".gif",true))ArtifactAnimatedGif(requireNotNull(f))
                else if(editing){
                    androidx.compose.foundation.text.BasicTextField(value=editorValue,onValueChange={if(it.text.toByteArray(Charsets.UTF_8).size<=65536){editorValue=it}},enabled=!checking&&!saving&&!(sessionActive&&sessionKind=="debug"),modifier=Modifier.fillMaxWidth().heightIn(min=100.dp,max=220.dp).verticalScroll(rememberScrollState()),textStyle=androidx.compose.ui.text.TextStyle(color=uiTextColor(AksaraUnifiedGlass.primary),fontFamily=FontFamily.Monospace,fontSize=12.sp),cursorBrush=androidx.compose.ui.graphics.SolidColor(accent))
                    if(inspectedDraft!=null&&(inspectedDraft!=draft||inspectedCursor?.let{it!=editorValue.selection.end}==true))Text(uiLabel("Results are from an older buffer.","Hasil daripada buffer terdahulu."),fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                    if(!sessionActive)Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        listOf("workspace-diagnostics" to uiLabel("Diagnostics","Diagnostik"),"workspace-symbols" to uiLabel("Symbols","Simbol")).forEach{(kind,label)->
                            TextButton(enabled=!checking&&!saving&&editorSlot!=null,onClick={
                                val slot=editorSlot?:return@TextButton
                                val ext=suffix?:return@TextButton
                                val snapshot=draft
                                checking=true;results=emptyList();inspectedDraft=snapshot;inspectedCursor=null
                                val done:(List<String>)->Unit={rows->results=rows;checking=false}
                                val accepted=if(project==null)vm.nativeAgents.inspect(slot,kind,ext to snapshot){done(it)}
                                    else vm.nativeAgents.inspect(slot,kind,ext to snapshot,project=project,onResult=done)
                                if(!accepted){checking=false;error=busyWarning}
                            }){Text(label,color=accent)}
                        }
                    }
                    if(!sessionActive)Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        listOf("hover" to uiLabel("Hover","Maklumat"),"completion" to uiLabel("Complete","Cadangan"),"definition" to uiLabel("Definition","Definisi")).forEach{(query,label)->
                            TextButton(enabled=!checking&&!saving&&editorSlot!=null,onClick={
                                val slot=editorSlot?:return@TextButton
                                val ext=suffix?:return@TextButton
                                val snapshot=draft
                                val offset=editorValue.selection.end.coerceIn(0,snapshot.length)
                                val before=snapshot.substring(0,offset)
                                val line=before.count{it=='\n'}
                                val column=before.length-(before.lastIndexOf('\n')+1)
                                checking=true;results=emptyList();inspectedDraft=snapshot;inspectedCursor=offset
                                if(!vm.nativeAgents.inspect(slot,"workspace-symbols",ext to snapshot,Triple(query,line,column),project=project){rows->results=rows;checking=false}){checking=false;error=busyWarning}
                            }){Text(label,color=accent)}
                        }
                    }
                    if(!sessionActive&&editorSlot!=null){
                        if(!projectConsent)TextButton(enabled=!checking&&!saving,onClick={projectConsent=true}){Text(uiLabel("Project LSP","LSP Projek"),color=accent)}
                        else{
                            Text(uiLabel("Allow the installed language server to inspect this workspace and its project configuration. This is not an extra sandbox.","Benarkan language server terpasang memeriksa ruang kerja dan konfigurasi projek. Ini bukan sandbox tambahan."),fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                            Row{
                                TextButton(enabled=!checking&&!saving,onClick={
                                    val slot=editorSlot?:return@TextButton
                                    val ext=suffix?:return@TextButton
                                    val owned=CortexInspectorSession(project?.path?:relative.split('/').drop(2).joinToString("/"))
                                    if(vm.nativeAgents.inspect(slot,"workspace-symbols",ext to draft,interaction=owned,project=project)){
                                        liveSession=owned;sessionKind="lsp";results=emptyList();inspectedDraft=null;projectConsent=false
                                    }else error=busyWarning
                                }){Text(uiLabel("Start LSP","Mula LSP"),color=accent)}
                                TextButton(onClick={projectConsent=false}){Text(uiLabel("Cancel","Batal"),color=accent)}
                            }
                        }
                    }
                    if(!sessionActive&&suffix in setOf(".c",".cpp",".cc",".cxx",".py")&&editorSlot!=null){
                        if(!debugConsent)Row{
                            TextButton(enabled=!checking&&!saving,onClick={attachMode=false;debugConsent=true}){Text(uiLabel("Debug at Cursor","Debug di Kursor"),color=accent)}
                            if(suffix!=".py")TextButton(enabled=!checking&&!saving,onClick={attachMode=true;debugConsent=true}){Text(uiLabel("Attach to Owned Run","Attach Proses Milik Cortex"),color=accent)}
                        }
                        else{
                            Text(if(project!=null||suffix==".py")uiLabel("Execute this buffer on the displayed target with its account permissions. The debugger can inspect runtime values.","Jalankan buffer ini pada sasaran tertera dengan izin akaunnya. Debugger boleh memeriksa nilai semasa.") else if(attachMode)uiLabel("Compile and start this buffer, then attach only to its verified owned process. Android may refuse ptrace. No other process is eligible.","Kompil dan mulakan buffer ini, kemudian attach hanya kepada proses miliknya yang disahkan. Android mungkin menolak ptrace. Proses lain tidak layak.") else uiLabel("Compile and execute this unsaved buffer in Cortex with application permissions. No additional sandbox. The session holds the workspace until closed.","Kompil dan jalankan buffer belum disimpan dalam Cortex dengan izin aplikasi. Tiada sandbox tambahan. Sesi memegang ruang kerja sehingga ditutup."),fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                            Row{
                                TextButton(enabled=!checking&&!saving,onClick={
                                    val slot=editorSlot?:return@TextButton
                                    val ext=suffix?:return@TextButton
                                    val snapshot=draft
                                    val offset=editorValue.selection.end.coerceIn(0,snapshot.length)
                                    val line=snapshot.substring(0,offset).count{it=='\n'}
                                    val owned=CortexInspectorSession()
                                    if(vm.nativeAgents.inspect(slot,"debugger-source",ext to snapshot,Triple(if(attachMode)"attach" else "breakpoint",line,0),interaction=owned,project=project)){
                                        debugConsent=false;liveSession=owned;sessionKind="debug";results=emptyList();inspectedDraft=snapshot;inspectedCursor=offset
                                    }else error=busyWarning
                                }){Text(uiLabel("Confirm Debug","Sahkan Debug"),color=accent)}
                                TextButton(onClick={debugConsent=false}){Text(uiLabel("Cancel","Batal"),color=accent)}
                            }
                        }
                    }
                    liveSession?.let{owned->
                        if(!owned.ready&&!owned.finished)LinearProgressIndicator(Modifier.fillMaxWidth(),color=accent,trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
                        if(sessionKind=="debug"&&!owned.finished){
                            listOf(listOf("next" to uiLabel("Step Over","Langkah Atas"),"step" to uiLabel("Step Into","Langkah Masuk"),"finish" to uiLabel("Step Out","Langkah Keluar")),
                                listOf("continue" to uiLabel("Continue","Teruskan"),"locals" to uiLabel("Locals","Pemboleh Ubah"),"backtrace" to uiLabel("Stack","Tindan"))).forEach{group->
                                Row(horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                    group.forEach{(action,label)->TextButton(enabled=owned.ready,onClick={owned.send(action)}){Text(label,color=accent,fontSize=11.sp)}}
                                }
                            }
                            TextButton(enabled=owned.ready,onClick={val line=draft.substring(0,editorValue.selection.end.coerceIn(0,draft.length)).count{it=='\n'};owned.send("breakpoint",line=line)}){Text(uiLabel("Add Breakpoint at Cursor","Tambah Breakpoint di Kursor"),color=accent)}
                        }else if(sessionKind=="lsp"&&!owned.finished){
                            listOf(listOf("diagnostics" to uiLabel("Diagnostics","Diagnostik"),"symbols" to uiLabel("Symbols","Simbol")),
                                listOf("hover" to uiLabel("Hover","Maklumat"),"completion" to uiLabel("Complete","Cadangan"),"definition" to uiLabel("Definition","Definisi"))).forEach{group->
                                Row(horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                    group.forEach{(action,label)->TextButton(enabled=owned.ready,onClick={
                                        val offset=editorValue.selection.end.coerceIn(0,draft.length)
                                        val before=draft.substring(0,offset)
                                        val line=before.count{it=='\n'}
                                        val column=before.length-(before.lastIndexOf('\n')+1)
                                        if(owned.send(action,draft,line,column)){inspectedDraft=draft;inspectedCursor=offset}
                                    }){Text(label,color=accent,fontSize=11.sp)}}
                                }
                            }
                        }
                        if(owned.rows.isNotEmpty())SelectionContainer{Text(owned.rows.joinToString("\n"),fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.primary),modifier=Modifier.heightIn(max=120.dp).verticalScroll(rememberScrollState()))}
                        TextButton(onClick={if(owned.finished)endSession() else if(owned.ready)owned.send("close") else owned.close()}){Text(uiLabel("Close Session","Tutup Sesi"),color=accent)}
                    }
                    if(checking||saving)LinearProgressIndicator(Modifier.fillMaxWidth(),color=accent,trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
                    if(results.isNotEmpty())SelectionContainer{Text(results.joinToString("\n"),fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.primary),modifier=Modifier.heightIn(max=100.dp).verticalScroll(rememberScrollState()))}
                    if(!checking&&!saving&&inspectedDraft==draft&&inspectedCursor==editorValue.selection.end&&(liveSession?.ready!=false)){
                        val definition=(liveSession?.rows?:results).firstOrNull{it.startsWith("Editor buffer: Definition: ")}
                        if(definition!=null){
                            val locations=definition.removePrefix("Editor buffer: Definition: ").split(" | ")
                            val targets=locations.mapNotNull{Regex("""^line (\d+), column (\d+)$""").matchEntire(it)}.mapNotNull{match->
                                    val line=match.groupValues[1].toIntOrNull()?:return@mapNotNull null
                                    val column=match.groupValues[2].toIntOrNull()?:return@mapNotNull null
                                    CortexArtifacts.sourceOffset(draft,line,column)?.let{Triple(line,column,it)}
                                }.distinct().take(5).toList()
                            targets.forEach{(line,column,offset)->
                                TextButton(onClick={editorValue=editorValue.copy(selection=androidx.compose.ui.text.TextRange(offset));results=emptyList();inspectedDraft=null;inspectedCursor=null}){
                                    Text(uiLabel("Go to","Pergi ke")+" "+line+":"+column,color=accent)
                                }
                            }
                            if(sessionKind=="lsp"&&((onRelated!=null&&workspace!=null)||(onDefinition!=null&&project!=null))){
                                val related=locations.mapNotNull{Regex("""^([A-Za-z0-9_./ -]{1,180}):([1-9]\d{0,8}):([1-9]\d{0,8})$""").matchEntire(it)}
                                    .mapNotNull{m->
                                        val path=m.groupValues[1]
                                        if(path.split('/').any{it.isBlank()||it.startsWith(".")}||CortexArtifacts.sourceSuffix(path)==null)return@mapNotNull null
                                        val line=m.groupValues[2].toIntOrNull()?:return@mapNotNull null
                                        val column=m.groupValues[3].toIntOrNull()?:return@mapNotNull null
                                        Triple(path,line,column)
                                    }.distinct().take(5)
                                related.forEach{(path,line,column)->
                                    TextButton(enabled=draft==original&&!saving,onClick={
                                        saving=true;error=""
                                        scope.launch{
                                            try{
                                                if(onDefinition!=null&&project!=null){
                                                    endSession()
                                                    kotlinx.coroutines.withTimeout(10000){
                                                        while(vm.nativeAgents.isBusy(requireNotNull(editorSlot)))kotlinx.coroutines.delay(100)
                                                    }
                                                    onDefinition(path,line,column)
                                                    return@launch
                                                }
                                                val target="aksara-agent-workspace/"+workspace+"/"+path
                                                val entry=withContext(Dispatchers.IO){
                                                    val f=CortexPreviewRuntime.exportSource(context,target)
                                                    val source=CortexArtifacts.readSource(context,target)
                                                    require(CortexArtifacts.sourceOffset(source,line,column)!=null)
                                                    CortexPreviewRuntime.StorageEntry(f.name,target,false,f.length(),f.lastModified())
                                                }
                                                endSession();requireNotNull(onRelated)(entry,line to column)
                                            }catch(ex:CancellationException){throw ex}catch(_:Exception){error=navigationFailure}finally{saving=false}
                                        }
                                    }){Text(uiLabel("Open Definition","Buka Definisi")+" · "+path+":"+line,color=accent,maxLines=2)}
                                }
                                if(related.isNotEmpty()&&draft!=original)Text(uiLabel("Save a copy or discard edits before opening another file.","Simpan salinan atau buang edit sebelum membuka fail lain."),fontSize=10.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                            }
                        }
                    }
                    if(savedName.isNotEmpty())Text(savedName,fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.primary))
                    if(!sessionActive&&editorSlot!=null&&suffix!=null&&diskHash.isNotBlank()){
                        if(!writeConsent)TextButton(enabled=!checking&&!saving&&CortexArtifacts.sourceHash(draft)!=diskHash,onClick={writeConsent=true}){Text(uiLabel("Save Original","Simpan Asal"),color=accent)}
                        else{
                            Text(uiLabel("Replace the original workspace file only if its content and identity still match. Close other editors first; external writers are not covered by the workspace lock.","Ganti fail asal hanya jika kandungan dan identitinya masih sepadan. Tutup editor lain dahulu; penulis luaran tidak dilindungi oleh kunci workspace."),fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                            Row{
                                TextButton(enabled=!checking&&!saving,onClick={
                                    val slot=editorSlot?:return@TextButton
                                    val ext=suffix?:return@TextButton
                                    val snapshot=draft
                                    val hash=CortexArtifacts.sourceHash(snapshot)
                                    saving=true;writeConsent=false;error=""
                                    if(!vm.nativeAgents.inspect(slot,"workspace-save",ext to snapshot,writeTarget=CortexSourceWrite(project?.path?:relative.split('/').drop(2).joinToString("/"),diskHash),project=project){rows->
                                        saving=false
                                        if(rows==listOf("Saved source: "+hash)){diskHash=hash;original=snapshot;text=snapshot;savedName=originalSaved}
                                        else{error=rows.joinToString("\n").take(600).ifBlank{saveFailure}}
                                    }){saving=false;error=busyWarning}
                                }){Text(uiLabel("Confirm Save","Sahkan Simpan"),color=accent)}
                                TextButton(onClick={writeConsent=false}){Text(uiLabel("Cancel","Batal"),color=accent)}
                            }
                        }
                    }
                    Row{
                        if(project==null)TextButton(enabled=!checking&&!saving&&!sessionActive&&draft!=original,onClick={
                            val revision=draft;saving=true;error=""
                            scope.launch{try{savedName=CortexArtifacts.saveSourceRevision(context,relative,revision);original=revision}catch(e:CancellationException){throw e}catch(_:Exception){error=saveFailure}finally{saving=false}}
                        }){Text(uiLabel("Save Copy","Simpan Salinan"),color=accent)}
                        TextButton(enabled=!checking&&!saving,onClick={clipboard.setText(androidx.compose.ui.text.AnnotatedString(draft))}){Text(uiLabel("Copy Buffer","Salin Buffer"),color=accent)}
                        TextButton(enabled=!checking&&!saving&&!sessionActive,onClick={endSession();editorValue=androidx.compose.ui.text.input.TextFieldValue(original);if(project==null)editing=false;debugConsent=false;results=emptyList();inspectedDraft=null;inspectedCursor=null;error=""}){Text(uiLabel("Discard","Buang"),color=accent)}
                    }
                    if(project==null)Text(uiLabel("Save Copy creates a separate revision. Save Original requires confirmation and unchanged source.","Simpan Salinan mencipta revisi berasingan. Simpan Asal memerlukan pengesahan dan sumber tidak berubah."),fontSize=10.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                }
                else if(text!=null){
                    if(name.endsWith(".html",true)||name.endsWith(".htm",true))TextButton(onClick={renderHtml=!renderHtml}){Text(if(renderHtml)uiLabel("View Source","Lihat Sumber") else uiLabel("Static HTML Preview","Pratonton HTML Statik"),color=accent)}
                    if(renderHtml)ArtifactStaticHtml(text.orEmpty()) else ArtifactTextPreview(name,text.orEmpty())
                }
                if(!editing&&!run&&!play&&editorSlot!=null&&suffix!=null&&f!=null&&f.length()<=65536)TextButton(enabled=!loading,onClick={scope.launch{
                    try{original=CortexArtifacts.readSource(context,relative);diskHash=CortexArtifacts.sourceHash(original);editorValue=androidx.compose.ui.text.input.TextFieldValue(original);editing=true;error=""}catch(e:CancellationException){throw e}catch(_:Exception){error=invalidSource}
                }}){Text(uiLabel("Source Editor","Editor Sumber"),color=accent)}
                if(!editing&&!run&&!play&&pdfCount>1)Row{TextButton(onClick={pdfPage--},enabled=pdfPage>0&&!loading){Text(uiLabel("Previous","Sebelum"),color=accent)};Text((pdfPage+1).toString()+"/"+pdfCount,color=uiTextColor(AksaraUnifiedGlass.secondary));TextButton(onClick={pdfPage++},enabled=pdfPage<pdfCount-1&&!loading){Text(uiLabel("Next","Seterusnya"),color=accent)}}
                if(!editing&&!run&&!play&&CortexArtifacts.interpreter(name)!=null){
                    Text(uiLabel("Run executes the real file in Ubuntu with existing application permissions. Review the code first.","Run menjalankan fail sebenar dalam Ubuntu dengan akses aplikasi sedia ada. Semak kod dahulu."),fontSize=10.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
                    TextButton(onClick={run=true}){Text(uiLabel("Run in Terminal","Jalankan dalam Terminal"),color=accent)}
                }
                if(!editing&&!run&&!play&&(mime.startsWith("video/")||mime.startsWith("audio/")))TextButton(onClick={play=true}){Text(uiLabel("Play","Main"),color=accent)}
                if(!editing&&!run&&!play)TextButton(enabled=!sharing,onClick={
                    sharing=true
                    scope.launch{
                        try{
                            val uri=CortexArtifacts.shareUri(context,relative)
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Open file"))
                        }catch(e:CancellationException){throw e}catch(_:Exception){error="No suitable app is available or the file cannot be opened."}
                        finally{sharing=false}
                    }
                }){Text(if(sharing)uiLabel("Preparing…","Menyediakan…") else uiLabel("Open With","Buka Dengan"),color=accent)}
            }
        }},
        confirmButton={TextButton(onClick={closeEditor()},enabled=!checking&&!saving){Text(uiLabel("Close","Tutup"),color=accent)}},
        dismissButton={TextButton(onClick=onExport,enabled=!loading&&file!=null&&!run&&!editing){Text(uiLabel("Export / Storage","Eksport / Storan"),color=accent)}})
}

/** A separate user-started PTY; closing it never writes a command into Main Session. */
@Composable
private fun CortexArtifactTerminal(relative:String,vm:CortexPreviewViewModel,onError:(String)->Unit){
    val context=LocalContext.current
    var session by remember(relative){mutableStateOf<TerminalSession?>(null)}
    var view by remember(relative){mutableStateOf<TerminalView?>(null)}
    var exit by remember(relative){mutableStateOf<Int?>(null)}
    var input by remember(relative){mutableStateOf("")}
    val accent=uiTextColor(AksaraUnifiedGlass.primary)
    LaunchedEffect(relative){
        try{
            val f=withContext(Dispatchers.IO){CortexPreviewRuntime.exportSource(context,relative)}
            val tool=requireNotNull(CortexArtifacts.interpreter(f.name))
            val args=CortexPreviewRuntime.agentArgv(context,"-c","cd -- \"\$1\" || exit 1; shift; exec \"\$@\"", "aksara-artifact",requireNotNull(f.parent),tool,f.absolutePath)
            val client=object:TerminalSessionClient by vm{
                override fun onTextChanged(changedSession:TerminalSession){view?.onScreenUpdated()}
                override fun onTitleChanged(changedSession:TerminalSession){view?.invalidate()}
                override fun onSessionFinished(finishedSession:TerminalSession){exit=runCatching{finishedSession.exitStatus}.getOrDefault(-1);view?.onScreenUpdated()}
                override fun onColorsChanged(session:TerminalSession){view?.let{vm.refreshArtifactTerminal(it,session)}}
                override fun onPasteTextFromClipboard(session:TerminalSession?){}
                override fun onTerminalCursorStateChange(state:Boolean){}
            }
            session=TerminalSession(CortexPreviewRuntime.runner(context).absolutePath,requireNotNull(f.parent),args,CortexPreviewRuntime.agentEnv(context),3000,client)
        }catch(e:CancellationException){throw e}catch(_:Exception){onError("The runtime cannot open this file.")}
    }
    val active=session
    if(active!=null){
        DisposableEffect(active){onDispose{vm.detachArtifactTerminal(active);active.finishIfRunning();view=null}}
        CompositionLocalProvider(LocalAksaraSurfaceColor provides null) {
            val theme=AksaraThemeState.theme
            // The Termux scheme is process-wide; resolve the same workspace
            // default as the main terminal, not temporary modal chrome.
            val terminalInk=uiTextColor(AksaraThemeState.foreground).toArgb()
            val appearance=CortexTerminalPalette.appearance(theme,terminalInk,AksaraThemeState.wallpaperLuminance)
            AndroidView(factory={ctx->TerminalView(ctx,null).apply{
                CortexTerminalStyle.apply(this,theme)
                val terminalView=this
                setTerminalViewClient(object:TerminalViewClient by vm{
                    override fun onEmulatorSet(){vm.refreshArtifactTerminal(terminalView,active);terminalView.onScreenUpdated()}
                    override fun onSingleTapUp(e:android.view.MotionEvent){terminalView.requestFocus();(ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(terminalView,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)}
                    override fun readControlKey()=false
                })
                isFocusable=true;isFocusableInTouchMode=true
                vm.attachArtifactTerminal(this,active,appearance);view=this
            }},update={CortexTerminalStyle.applyShadow(it,theme);vm.attachArtifactTerminal(it,active,appearance)},modifier=Modifier.fillMaxWidth().height(235.dp))
        }
        if(exit==null){
            OutlinedTextField(value=input,onValueChange={input=it.take(8192)},singleLine=true,label={Text(uiLabel("Terminal input","Input Terminal"))},modifier=Modifier.fillMaxWidth())
            Row{TextButton(onClick={if(active.isRunning){active.write(input.filter{!Character.isISOControl(it)}+"\r");input=""}}){Text(uiLabel("Enter","Masuk"),color=accent)}
                TextButton(onClick={if(active.isRunning)active.write("\u0003")}){Text("Ctrl+C",color=accent)}
                TextButton(onClick={active.finishIfRunning()}){Text(uiLabel("Stop","Henti"),color=AksaraSemanticColour.error)}}
        }else Text("Process exit: "+exit,fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
    }else Text(uiLabel("Starting terminal…","Memulakan terminal…"),fontSize=11.sp,color=uiTextColor(AksaraUnifiedGlass.secondary))
}
