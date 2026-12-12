package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import kotlinx.coroutines.launch
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import java.io.File
import java.nio.file.Files
import java.util.Locale

/** Explorer exposes only the existing app-private Linux workspace.
 * Never walk symlinks, the Linux rootfs, or Android private application data. */
internal object WorkspaceExplorerPolicy {
    data class Entry(val name: String, val directory: Boolean, val bytes: Long)
    fun resolve(root: File, parts: List<String>): File {
        require(parts.size <= 32)
        require(!Files.isSymbolicLink(root.toPath()))
        val boundary = root.canonicalFile
        var current = boundary
        for (part in parts) {
            require(part.isNotBlank() && part != "." && part != ".." && '/' !in part && '\\' !in part && '\u0000' !in part)
            current = File(current, part)
            require(!Files.isSymbolicLink(current.toPath()))
            require(current.canonicalFile.toPath().startsWith(boundary.toPath()))
        }
        require(current.isDirectory)
        return current
    }
    fun list(root: File, parts: List<String>): List<Entry> {
        val directory = resolve(root, parts)
        val rows = ArrayList<Entry>()
        Files.newDirectoryStream(directory.toPath()).use { stream ->
            for (path in stream) {
                if (rows.size >= 200) break
                val attrs = runCatching {
                    Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java,
                        java.nio.file.LinkOption.NOFOLLOW_LINKS)
                }.getOrNull() ?: continue
                if (!attrs.isDirectory && !attrs.isRegularFile) continue
                rows.add(Entry(path.fileName.toString(), attrs.isDirectory, if (attrs.isDirectory) 0L else attrs.size()))
            }
        }
        return rows.sortedWith(compareByDescending<Entry> { it.directory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }
}
private fun bytesLabel(n: Long): String = String.format(Locale.ROOT, "%.1f MiB", n / 1048576.0)

/** Operations apply only to ordinary files under the selected workspace. */
internal object WorkspaceOperations {
    const val MAX_BYTES = 256L * 1024 * 1024
    fun child(root: File, parts: List<String>, name: String): File {
        require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name && name.none { it.code < 32 })
        val dir=WorkspaceExplorerPolicy.resolve(root,parts)
        val file=File(dir,name)
        require(!Files.isSymbolicLink(file.toPath()))
        require(file.canonicalFile.parentFile == dir.canonicalFile)
        return file
    }
    fun regular(root:File,parts:List<String>,name:String):File = child(root,parts,name).also {
        require(Files.isRegularFile(it.toPath(),NOFOLLOW_LINKS))
    }
    fun copyBounded(input:java.io.InputStream, output:java.io.OutputStream) {
        val buffer=ByteArray(65536)
        var total=0L
        while(true){
            if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Salinan dibatalkan")
            val count=input.read(buffer)
            if(count<0)break
            total+=count
            require(total<=MAX_BYTES) { "Had 256 MiB setiap fail." }
            output.write(buffer,0,count)
        }
    }
    fun importFile(root:File,parts:List<String>,name:String,input:java.io.InputStream) {
        val target=child(root,parts,name).toPath()
        val staging=Files.createTempFile(target.parent,".aksara-import-", ".tmp")
        try {
            Files.newOutputStream(staging).use { copyBounded(input,it) }
            Files.move(staging,target) // no replacement
        } finally { Files.deleteIfExists(staging) }
    }
    fun textProfile(file:File):String {
        require(Files.isRegularFile(file.toPath(),NOFOLLOW_LINKS))
        val bytes=Files.newInputStream(file.toPath(),NOFOLLOW_LINKS).use{it.readNBytes(65536)}
        require(bytes.none{it==0.toByte()}){"Fail binari; profil teks tidak tersedia."}
        val decoder=Charsets.UTF_8.newDecoder()
        val input=java.nio.ByteBuffer.wrap(bytes)
        val output=java.nio.CharBuffer.allocate(bytes.size)
        val result=decoder.decode(input,output,file.length()<=bytes.size)
        if(result.isError)result.throwException()
        if(file.length()<=bytes.size){val end=decoder.flush(output);if(end.isError)end.throwException()}
        output.flip()
        val text=output.toString()
        val lines=text.lineSequence().count()
        return "Profil setempat · "+bytes.size+" bait sampel · "+lines+" baris · "+text.split(Regex("\\s+")).count{it.isNotBlank()}+" perkataan anggaran"+if(file.length()>bytes.size)" (sampel terhad)" else ""
    }
    fun inspect(file:File):String {
        val md=MessageDigest.getInstance("SHA-256")
        require(file.length()<=MAX_BYTES)
        Files.newInputStream(file.toPath(),NOFOLLOW_LINKS).use { stream ->
            val buffer=ByteArray(65536)
            var total=0L
            while(true) {
                val n=stream.read(buffer)
                if(n<0)break
                total+=n
                require(total<=MAX_BYTES)
                md.update(buffer,0,n)
            }
        }
        return "SHA-256: "+md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }+
            "\nSaiz: "+file.length()+" bait · R/W/X: "+file.canRead()+"/"+file.canWrite()+"/"+file.canExecute()
    }
}

@Composable
internal fun AksaraExplorer() {
    val context = LocalContext.current
    val root = remember(context) { File(context.filesDir, "linux-workspace") }
    val scope=rememberCoroutineScope()
    var parts by remember { mutableStateOf(emptyList<String>()) }
    var revision by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf(emptyList<WorkspaceExplorerPolicy.Entry>()) }
    var notice by remember { mutableStateOf("Membaca workspace…") }
    var actionNotice by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf("") }
    var moving by remember { mutableStateOf<Pair<List<String>,String>?>(null) }
    var previewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var search by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exportFile by remember { mutableStateOf<Pair<List<String>,String>?>(null) }
    fun perform(work:suspend ()->String) {
        if(busy)return
        busy=true
        scope.launch {
            try {
                actionNotice=withContext(Dispatchers.IO){work()}
                revision++
            } catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){actionNotice="Operasi gagal: "+(e.message ?: "tidak tersedia").take(180)}
            finally {busy=false}
        }
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri ->
        if(uri!=null){
            val folder=parts
            perform {
                val display=context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor ->
                    if(cursor.moveToFirst())cursor.getString(0) else null
                } ?: error("Nama dokumen tidak tersedia.")
                context.contentResolver.openInputStream(uri)?.use { WorkspaceOperations.importFile(root,folder,display,it) } ?: error("Dokumen tidak dapat dibaca.")
                "Import berjaya: "+display
            }
        }
    }
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){ uri ->
        val source=exportFile
        exportFile=null
        if(uri!=null && source!=null)perform {
            val f=WorkspaceOperations.regular(root,source.first,source.second)
            require(f.length()<=WorkspaceOperations.MAX_BYTES)
            context.contentResolver.openOutputStream(uri,"wt")?.use { out ->
                Files.newInputStream(f.toPath(),NOFOLLOW_LINKS).use { WorkspaceOperations.copyBounded(it,out) }
            } ?: error("Destinasi tidak dapat ditulis.")
            "Eksport berjaya."
        }
    }
    val treeImport=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null){val folder=parts;perform{WorkspaceArchives.importTree(context,root,folder,uri)}}
    }
    val treeExport=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null){val folder=parts;perform{WorkspaceArchives.exportTree(context,root,folder,uri)}}
    }
    LaunchedEffect(root, parts, revision) {
        entries = emptyList()
        notice = "Membaca workspace…"
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (!root.exists()) error("Workspace Linux belum tersedia. Buka Aksara Linux dahulu.")
                WorkspaceExplorerPolicy.list(root, parts)
            }
        }
        result.onSuccess {
            entries = it
            notice = if (it.isEmpty()) "Folder kosong." else "${it.size} item (paparan maksimum 200)."
        }.onFailure { notice = it.message ?: "Workspace tidak dapat dibaca." }
    }
    AksaraText("AKSARA EXPLORER", size=14f, weight=700, color=AksaraColors.foregroundInk)
    AksaraText("/workspace" + parts.joinToString("") { "/"+it },size=11f,line=15f)
    Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        AksaraButton(uiLabel("Parent folder","Naik"),{ parts=parts.dropLast(1);selected="";confirmDelete=false },Modifier.weight(1f),height=35.dp,enabled=parts.isNotEmpty()&&!busy)
        AksaraButton("Refresh",{ revision++ },Modifier.weight(1f),height=35.dp,enabled=!busy)
    }
    AksaraGlobalSearchField(search,{search=it},contentDescription="Search folder",maxLength=100)
    AksaraButton(uiLabel("Import from Android","Import dari Android"),{importer.launch(arrayOf("*/*"))},Modifier.fillMaxWidth(),height=35.dp,enabled=!busy)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraButton("Import folder",{treeImport.launch(null)},Modifier.weight(1f),height=35.dp,enabled=!busy)
        AksaraButton(uiLabel("Export folder","Eksport folder"),{treeExport.launch(null)},Modifier.weight(1f),height=35.dp,enabled=!busy)
    }
    AksaraText(notice,size=10f,color=AksaraColors.muted)
    entries.filter { it.name.contains(search,ignoreCase=true) }.forEach { entry ->
        Box(Modifier.fillMaxWidth().heightIn(min=35.dp).aksaraGlobalSelectionRow(!entry.directory&&selected==entry.name,enabled=!busy){
            if(entry.directory){parts=parts+entry.name;selected=""}else{selected=entry.name;name=entry.name}
            confirmDelete=false
        }.padding(8.dp),contentAlignment=androidx.compose.ui.Alignment.CenterStart){
            AksaraText(entry.name+(if(entry.directory)"" else " · "+bytesLabel(entry.bytes)),size=11f)
        }
    }
    AksaraText(uiLabel("New folder / file name","Nama folder baharu / nama fail baharu"),size=10f,color=AksaraColors.muted)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=10.dp){
        BasicTextField(name,{name=it.take(200)},Modifier.fillMaxWidth().padding(10.dp),textStyle=AksaraTypography.style(12f,17f),cursorBrush=SolidColor(AksaraColors.foregroundInk))
    }
    moving?.let{source->
        AksaraText("Pindah: "+source.second+" → folder semasa",size=10f,color=AksaraColors.foregroundInk)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Move here","Pindah ke sini"),{val folder=parts;val n=name.ifBlank{source.second};perform{
                Files.move(WorkspaceOperations.regular(root,source.first,source.second).toPath(),WorkspaceOperations.child(root,folder,n).toPath());"Fail dipindahkan."
            };moving=null},Modifier.weight(1f),height=35.dp,enabled=!busy)
            AksaraButton(uiLabel("Cancel","Batal"),{moving=null},Modifier.weight(1f),height=35.dp,enabled=!busy)
        }
    }
    AksaraButton(uiLabel("New folder","Folder baharu"),{val folder=parts;val n=name;perform{
        Files.createDirectory(WorkspaceOperations.child(root,folder,n).toPath());"Folder dicipta."
    }},Modifier.fillMaxWidth(),height=35.dp,enabled=!busy&&name.isNotBlank())
    AksaraButton(uiLabel("ZIP current folder","ZIP folder semasa"),{val folder=parts;val n=name;perform{WorkspaceArchives.zipCurrent(context,root,folder,n)}},Modifier.fillMaxWidth(),height=35.dp,enabled=!busy&&name.endsWith(".zip",true))
    if(selected.isNotBlank()){
        AksaraText("Fail: "+selected,size=11f,color=AksaraColors.foregroundInk)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton("Preview",{val folder=parts;val n=selected;busy=true;previewBitmap=null;scope.launch{
                try{
                    val result=withContext(Dispatchers.IO){
                        val file=WorkspaceOperations.regular(root,folder,n)
                        val ext=n.substringAfterLast('.',"").lowercase(Locale.ROOT)
                        if(ext in setOf("jpg","jpeg","png","webp","gif","bmp")){
                            val opts=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                            android.graphics.BitmapFactory.decodeFile(file.absolutePath,opts)
                            require(opts.outWidth>0&&opts.outHeight>0){"Imej tidak sah."}
                            var sample=1
                            while(opts.outWidth/sample>1024||opts.outHeight/sample>1024)sample*=2
                            val bitmap=android.graphics.BitmapFactory.decodeFile(file.absolutePath,android.graphics.BitmapFactory.Options().apply{inSampleSize=sample})
                                ?:error("Imej tidak boleh dibaca.")
                            ("Imej "+opts.outWidth+" × "+opts.outHeight) to bitmap
                        }else if(ext in setOf("mp3","wav","ogg","m4a","mp4","webm","mkv","flac")){
                            val meta=android.media.MediaMetadataRetriever()
                            try{meta.setDataSource(file.absolutePath)
                                val duration=meta.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                                val frame=if(ext in setOf("mp4","webm","mkv"))runCatching{meta.getScaledFrameAtTime(0L,android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,180)}.getOrNull() else null
                                ("Media · "+(duration?.let{"${it/1000} saat"}?:"tempoh tidak dilaporkan")) to frame
                            }finally{meta.release()}
                        }else{
                            val buffer=ByteArray(16384)
                            val count=Files.newInputStream(file.toPath(),NOFOLLOW_LINKS).use{it.read(buffer)}.coerceAtLeast(0)
                            val bytes=buffer.copyOf(count)
                            require(bytes.none{it==0.toByte()}){"Format binari; preview teks tidak tersedia."}
                            String(bytes,Charsets.UTF_8) to null
                        }
                    }
                    actionNotice=result.first;previewBitmap=result.second
                }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){actionNotice=e.message?:"Preview gagal."}
                finally{busy=false}
            }},Modifier.weight(1f),height=35.dp,enabled=!busy)
            AksaraButton("SHA-256",{val folder=parts;val n=selected;perform{WorkspaceOperations.inspect(WorkspaceOperations.regular(root,folder,n))}},Modifier.weight(1f),height=35.dp,enabled=!busy)
        }
        if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED&&my.aksara.nativeapp.core.platform.NativeLocalOcr.supports(selected)){
            AksaraButton(uiLabel("Local OCR (Latin)","OCR setempat (Latin)"),{val folder=parts;val n=selected;perform{
                my.aksara.nativeapp.core.platform.NativeLocalOcr.read(context,WorkspaceOperations.regular(root,folder,n))
            }},Modifier.fillMaxWidth(),height=35.dp,enabled=!busy)
        }
        AksaraButton(uiLabel("Local text analysis","Analisis teks setempat"),{val folder=parts;val n=selected;perform{WorkspaceOperations.textProfile(WorkspaceOperations.regular(root,folder,n))}},Modifier.fillMaxWidth(),height=35.dp,enabled=!busy)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton("Rename",{val folder=parts;val old=selected;val n=name;perform{
                Files.move(WorkspaceOperations.regular(root,folder,old).toPath(),WorkspaceOperations.child(root,folder,n).toPath());"Nama ditukar; segar semula pilihan."
            }},Modifier.weight(1f),height=35.dp,enabled=!busy&&name!=selected&&name.isNotBlank())
            AksaraButton("Copy",{val folder=parts;val old=selected;val n=name;perform{
                Files.newInputStream(WorkspaceOperations.regular(root,folder,old).toPath(),NOFOLLOW_LINKS).use {WorkspaceOperations.importFile(root,folder,n,it)};"Salinan dicipta."
            }},Modifier.weight(1f),height=35.dp,enabled=!busy&&name!=selected&&name.isNotBlank())
        }
        AksaraButton(uiLabel("Select to move folder","Pilih untuk pindah folder"),{moving=parts to selected;actionNotice="Pilih folder destinasi dan nama fail."},Modifier.fillMaxWidth(),height=35.dp,enabled=!busy)
        if(selected.endsWith(".zip",true))AksaraButton(uiLabel("Extract ZIP","Ekstrak ZIP"),{val folder=parts;val n=selected;perform{WorkspaceArchives.unzip(context,root,folder,n)}},Modifier.fillMaxWidth(),height=35.dp,enabled=!busy)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Export","Eksport"),{exportFile=parts to selected;exporter.launch(selected)},Modifier.weight(1f),height=35.dp,enabled=!busy)
            AksaraButton(if(confirmDelete)uiLabel("Confirm delete","Sahkan padam") else uiLabel("Delete","Padam"),{
                if(!confirmDelete)confirmDelete=true else {
                    val folder=parts;val n=selected
                    confirmDelete=false;selected=""
                    perform { Files.delete(WorkspaceOperations.regular(root,folder,n).toPath());"Fail dipadam." }
                }
            },Modifier.weight(1f),height=35.dp,enabled=!busy)
        }
    }
    previewBitmap?.let{Image(it.asImageBitmap(),contentDescription="Preview media",modifier=Modifier.fillMaxWidth().heightIn(max=220.dp),contentScale=ContentScale.Fit)}
    if(actionNotice.isNotBlank()) AksaraText(actionNotice,size=11f,line=16f)
    AksaraText(uiLabel("Workspace only, 256 MiB per file. No root access, automatic overwrite or symlinks.","Had workspace sahaja, 256 MiB/fail. Tiada akses root, overwrite automatik atau symlink."),size=10f,color=AksaraColors.muted)
}

/** OS-reported measurements only. This is not a device-wide process/CPU profiler. */
internal object AksaraRuntimeSampler {
    data class Sample(val memory: String, val storage: String, val heap: String,
        val thermal: String, val battery: String, val network: String, val cpuMs: Long, val elapsedMs: Long,
        val pssKiB:Long?=null,val rxBytes:Long?=null,val txBytes:Long?=null)
    fun sample(context: Context): Sample {
        val am = requireNotNull(context.getSystemService(ActivityManager::class.java))
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val storage = StatFs(context.filesDir.absolutePath)
        val runtime = Runtime.getRuntime()
        val pm = requireNotNull(context.getSystemService(PowerManager::class.java))
        val thermal = when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Ringan"
            PowerManager.THERMAL_STATUS_MODERATE -> "Sederhana"
            PowerManager.THERMAL_STATUS_SEVERE -> "Teruk"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Kritikal"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Kecemasan"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
            else -> "Tidak tersedia"
        }
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE,-1) ?: -1
        val temperature = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE) ?: Int.MIN_VALUE
        val battery = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Tidak tersedia"
        val cm = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
        val network = cm.getNetworkCapabilities(cm.activeNetwork)
        val transport = when {
            network == null -> "Tiada rangkaian aktif"
            network.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Selular"
            network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Rangkaian lain"
        }
        return Sample(bytesLabel(mem.availMem)+" tersedia / "+bytesLabel(mem.totalMem),
            bytesLabel(storage.availableBytes)+" tersedia / "+bytesLabel(storage.totalBytes),
            bytesLabel(runtime.totalMemory()-runtime.freeMemory())+" / "+bytesLabel(runtime.maxMemory()),
            thermal, battery + if (temperature != Int.MIN_VALUE) " · ${temperature / 10.0} °C (bateri)" else "",
            transport, Process.getElapsedCpuTime(), SystemClock.elapsedRealtime(),
            android.os.Debug.getPss().takeIf{it>=0},
            android.net.TrafficStats.getUidRxBytes(Process.myUid()).takeIf{it>=0},
            android.net.TrafficStats.getUidTxBytes(Process.myUid()).takeIf{it>=0})
    }
    fun processCpuPercent(previous: Sample?, current: Sample): Double? {
        if (previous == null) return null
        val wall = current.elapsedMs - previous.elapsedMs
        val cpu = current.cpuMs - previous.cpuMs
        if (wall <= 0 || cpu < 0) return null
        return cpu * 100.0 / wall
    }
}
@Composable
internal fun AksaraSystemMonitor(state:ChatState) {
    val context=LocalContext.current.applicationContext
    var current by remember { mutableStateOf<AksaraRuntimeSampler.Sample?>(null) }
    var cpu by remember { mutableStateOf<Double?>(null) }
    var cpuHistory by remember { mutableStateOf(emptyList<Double>()) }
    var pssHistory by remember { mutableStateOf(emptyList<Double>()) }
    var notice by remember { mutableStateOf("Mengambil sampel…") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
        var previous: AksaraRuntimeSampler.Sample? = null
        while (true) {
            val result = withContext(Dispatchers.IO) { runCatching { AksaraRuntimeSampler.sample(context) } }
            result.onSuccess {
                cpu = AksaraRuntimeSampler.processCpuPercent(previous,it)
                cpu?.let{value->cpuHistory=(cpuHistory+value).takeLast(30)}
                it.pssKiB?.let{value->pssHistory=(pssHistory+value/1024.0).takeLast(30)}
                previous=it
                current=it
                notice="Sampel OS · selang adaptif 2–5 saat semasa panel aktif"
            }.onFailure {
                previous=null; current=null; cpu=null
                notice="Sampel OS tidak tersedia."
            }
            delay(if(NativeResourceGovernor.allowExtraWork(context))2000L else 5000L)
        }
        }
    }
    AksaraText("AKSARA SYSTEM MONITOR",size=14f,weight=700,color=AksaraColors.foregroundInk)
    AksaraText(notice,size=10f,color=AksaraColors.muted)
    AksaraRuntimeGraph(uiLabel("Process CPU · % of one core","CPU proses · % satu teras"),cpuHistory,100.0)
    AksaraRuntimeGraph(uiLabel("Process PSS · MiB","PSS proses · MiB"),pssHistory,1.0)
    current?.let { sample ->
        if(sample.thermal in setOf("Teruk","Kritikal","Kecemasan","Shutdown")) AksaraText(uiLabel("Android detected thermal pressure; reduce heavy workloads.","Tekanan haba dikesan oleh Android; kurangkan kerja berat."),size=11f,color=AksaraSemanticColour.warning)
        if(sample.network=="Tiada rangkaian aktif") AksaraText(uiLabel("No active network; cloud inference may fail.","Tiada rangkaian aktif; inferens cloud mungkin gagal."),size=11f,color=AksaraSemanticColour.warning)
        listOf(uiLabel("Physical RAM (OS)","RAM fizikal (OS)") to sample.memory, uiLabel("App storage","Storan app") to sample.storage,
            uiLabel("Process Java heap","Java heap proses") to sample.heap, "Thermal OS" to sample.thermal,
            uiLabel("Battery","Bateri") to sample.battery, uiLabel("Active network","Rangkaian aktif") to sample.network,
            uiLabel("Process PSS","PSS proses") to (sample.pssKiB?.let{bytesLabel(it*1024)}?:"Tidak tersedia"),
            uiLabel("UID traffic since boot","Trafik UID sejak boot") to ((sample.rxBytes?.let(::bytesLabel)?:"?")+" RX / "+(sample.txBytes?.let(::bytesLabel)?:"?")+" TX"),
            uiLabel("Aksara process CPU","CPU proses Aksara") to (cpu?.let { String.format(Locale.ROOT,"%.1f%% (100%% = 1 teras)",it) } ?: uiLabel("Waiting for second sample","Menunggu sampel kedua")))
            .forEach { (label,value) ->
                AksaraText(label,size=10f,color=AksaraColors.muted)
                AksaraText(value,size=11f,line=15f)
            }
    }
    val sessions by my.aksara.nativeapp.core.linux.LinuxMonitorSnapshot.sessions.collectAsState()
    AksaraText(uiLabel("Linux PTY · app-owned sessions","Linux PTY · sesi milik aplikasi"),size=12f,weight=650,color=AksaraSemanticColour.primary)
    if(sessions.isEmpty())AksaraText(uiLabel("No sessions registered; Monitor does not start Linux.","Tiada sesi didaftarkan; Monitor tidak memulakan Linux."),size=10f,color=AksaraColors.muted)
    var confirmPid by remember{mutableIntStateOf(0)}
    sessions.forEach{session->
        AksaraText(session.name+" · PID "+(if(session.pid>0)session.pid.toString() else "belum mula")+
            " · "+(if(session.ended)"Tamat (exit "+(session.exitCode?.toString()?:"?")+")" else if(session.running)"Aktif" else "Belum aktif"),size=11f,line=15f)
        if(session.running&&session.pid>0)AksaraButton(if(confirmPid==session.pid)uiLabel("Confirm stop session","Sahkan hentikan sesi") else uiLabel("Stop PTY","Hentikan PTY"),{
            if(confirmPid!=session.pid)confirmPid=session.pid
            else {my.aksara.nativeapp.core.linux.LinuxMonitorSnapshot.stop(session.pid);confirmPid=0}
        },Modifier.fillMaxWidth(),height=32.dp,size=10f)
    }
    var exits by remember{mutableStateOf(emptyList<String>())}
    LaunchedEffect(context){
        exits=withContext(Dispatchers.IO){
            runCatching{
                val manager=requireNotNull(context.getSystemService(ActivityManager::class.java))
                manager.getHistoricalProcessExitReasons(context.packageName,0,5).map{exit->
                    java.text.DateFormat.getDateTimeInstance().format(java.util.Date(exit.timestamp))+
                        " · sebab OS "+exit.reason+" · status "+exit.status
                }
            }.getOrDefault(emptyList())
        }
    }
    AksaraText(uiLabel("Android process exit records","Rekod exit proses Android"),size=12f,weight=650,color=AksaraSemanticColour.primary)
    if(exits.isEmpty())AksaraText(uiLabel("No records available.","Tiada rekod yang tersedia."),size=10f,color=AksaraColors.muted)
    else exits.forEach{AksaraText(it,size=10f,line=14f)}
    AksaraText(uiLabel("AI & diagnostics","A.I. & diagnostik"),size=12f,weight=650,color=AksaraSemanticColour.primary)
    AksaraText("Backend health RTT: "+(state.healthRoundTripMs?.let{"$it ms"}?:"Tidak diukur"),size=11f)
    AksaraText("Respons terakhir: "+(state.lastProvider.ifBlank{"Tidak dilaporkan"})+" · "+(state.lastModel.ifBlank{"Model tidak dilaporkan"}),size=11f)
    AksaraText("Masa inferens (RTT): "+(state.lastRequestMs?.let{"$it ms"}?:"Tidak diukur")+" · token pertama: "+(state.lastFirstTokenMs?.let{"$it ms"}?:"Tidak diukur"),size=11f)
    AksaraText("Permintaan sesi proses: "+state.completedRequests+" selesai / "+state.failedRequests+" gagal",size=11f)
    AksaraText("Mesej sesi aktif: "+state.messages.size+" · Arkib tersulit: "+state.archive.size,size=11f)
    AksaraText("Status permintaan: "+if(state.busy)"Sedang memproses" else "Tiada permintaan aktif",size=11f)
    val frames=my.aksara.nativeapp.AksaraPerfFrames.snapshot()
    AksaraText(if(frames.first>0)"Debug frames: "+frames.first+" · jank "+frames.second+" · max "+(frames.third/1_000_000L)+" ms" else "JankStats: tiada trace debug diaktifkan.",size=11f)
    AksaraText(uiLabel("CPU measures Aksara only. PTY is not a list of all guest/device processes. RTT includes network time, not pure model latency.","CPU hanya proses Aksara. Senarai PTY bukan senarai semua proses guest/telefon. RTT termasuk rangkaian, bukan latency model tulen."),size=10f,color=AksaraColors.muted)
}


@Composable
private fun AksaraRuntimeGraph(label:String,values:List<Double>,minScale:Double){
    val peak=maxOf(minScale,values.maxOrNull()?:minScale)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
        Column(Modifier.fillMaxWidth().padding(10.dp)){
            AksaraText(label,size=11f,weight=650,color=AksaraColors.foregroundInk)
            AksaraText(if(values.isEmpty())"Menunggu sampel" else "Skala 0–"+String.format(Locale.ROOT,"%.1f",peak)+" · "+values.size+" sampel sebenar",size=10f,color=AksaraColors.muted)
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(76.dp).padding(vertical=6.dp)){
                val spacing=size.width/29f
                val baseline=size.height
                for(i in 0..2){
                    val y=baseline*i/2
                    drawLine(AksaraColors.muted.copy(alpha=.22f),androidx.compose.ui.geometry.Offset(0f,y),androidx.compose.ui.geometry.Offset(size.width,y),strokeWidth=1f)
                }
                values.zipWithNext().forEachIndexed{i,(a,b)->
                    val x1=spacing*(30-values.size+i)
                    val x2=x1+spacing
                    drawLine(AksaraColors.foregroundInk,androidx.compose.ui.geometry.Offset(x1,baseline*(1-(a/peak).coerceIn(0.0,1.0).toFloat())),androidx.compose.ui.geometry.Offset(x2,baseline*(1-(b/peak).coerceIn(0.0,1.0).toFloat())),strokeWidth=2.dp.toPx())
                }
            }
        }
    }
}
