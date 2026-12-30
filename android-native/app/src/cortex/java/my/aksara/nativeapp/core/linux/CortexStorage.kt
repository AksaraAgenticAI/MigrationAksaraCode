package my.aksara.nativeapp.core.linux

import my.aksara.nativeapp.feature.chat.aksaraGlobalSelectionRow
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun CortexStorageBrowser(
    vm:CortexPreviewViewModel,
    folder: String,
    onFolder: (String) -> Unit,
    onImport: () -> Unit,
    onExport: (CortexPreviewRuntime.StorageEntry) -> Unit,
    onAttach: ((CortexPreviewRuntime.StorageEntry)->Unit)?=null
) {
    val context = LocalContext.current
    var listing by remember(folder) { mutableStateOf<CortexPreviewRuntime.StorageListing?>(null) }
    var error by remember(folder) { mutableStateOf<String?>(null) }
    var loading by remember(folder) { mutableStateOf(true) }
    var selected by remember(folder) { mutableStateOf<CortexPreviewRuntime.StorageEntry?>(null) }
    var preview by remember(folder){mutableStateOf<CortexPreviewRuntime.StorageEntry?>(null)}
    var previewPosition by remember(folder){mutableStateOf<Pair<Int,Int>?>(null)}
    preview?.let{entry->CortexArtifactPreview(entry.relative,vm,onClose={preview=null;previewPosition=null},onExport={preview=null;previewPosition=null;onExport(entry)},initialPosition=previewPosition,onRelated={related,position->previewPosition=position;preview=related})}
    var query by remember(folder) { mutableStateOf("") }
    val resume = CortexResumeTick()
    LaunchedEffect(folder,resume,vm.storageRevision) {
        loading=true
        error=null
        selected=null
        try {
            listing=CortexPreviewRuntime.listStorage(context,folder)
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { listing=null; error=e.message.orEmpty().ifBlank { "Storage unavailable." } }
        finally { loading=false }
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={onFolder("")}) { AksaraText(uiLabel("Home","Utama"),size=14f,weight=500,color=AksaraUnifiedGlass.primary) }
            Text(if(folder.isEmpty()) "/home" else "/$folder",color=uiTextColor(AksaraUnifiedGlass.primary),fontFamily=FluidityTypography.mono,fontSize=11.sp,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
            if(folder.isNotEmpty()) TextButton(onClick={onFolder(folder.substringBeforeLast('/', ""))}) { AksaraText(uiLabel("Up","Ke Atas"),size=14f,weight=500,color=AksaraUnifiedGlass.primary) }
        }
        CortexSearchField(query,{query=it})
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=onImport) { AksaraText("Import",size=14f,weight=500,color=AksaraUnifiedGlass.primary) }
            TextButton(onClick={selected?.let(onExport)},enabled=!loading&&selected!=null) { AksaraText(uiLabel("Export","Eksport"),size=14f,weight=500,color=cortexActionInk(!loading&&selected!=null)) }
            TextButton(onClick={runCatching { context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)) }}) { AksaraText(uiLabel("Download","Muat Turun"),size=14f,weight=500,color=AksaraUnifiedGlass.primary) }
        }
        if(vm.storageNotice.isNotBlank())Text(vm.storageNotice,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
        val shown=listing?.entries.orEmpty().filter { it.name.contains(query,ignoreCase=true) }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
            error!=null -> Text(when(error){CortexPreviewRuntime.NOT_INSTALLED->uiLabel("Ubuntu is not installed.","Ubuntu belum dipasang.");"Storage unavailable."->uiLabel("Storage unavailable.","Storage tidak tersedia.");else->error.orEmpty()},color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=13.sp)
            listing?.entries.isNullOrEmpty() -> Text(uiLabel("Empty folder.","Folder kosong."),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=13.sp)
            shown.isEmpty() -> Text(uiLabel("No matching files.","Tiada fail sepadan."),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=13.sp)
            else -> {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    items(shown,key={it.relative}) { entry ->
                        val active = selected?.relative == entry.relative
                        AksaraGlassSurface(Modifier.fillMaxWidth().aksaraGlobalSelectionRow(active) { if(entry.directory) onFolder(entry.relative) else selected=entry },radius=13.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                        Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                AksaraText(entry.name,size=13f,weight=500,color=AksaraUnifiedGlass.primary,maxLines=2)
                                AksaraText(if(entry.directory) "Folder" else (entry.name.substringAfterLast('.', "File").uppercase(java.util.Locale.ROOT) + " · " + android.text.format.Formatter.formatFileSize(context,entry.bytes)),size=11f,weight=500,color=AksaraUnifiedGlass.secondary)
                                if(entry.modified>0) Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(entry.modified)),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=10.sp)
                            }
                        }
                        }
                    }
                }
                if(listing?.truncated==true) Text(uiLabel("First 500 entries. Open subfolders to see other files.","500 entri pertama. Buka subfolder untuk melihat fail lain."),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp)
            }
        }
        val file = selected
        if(file!=null && !loading) {
            Text(uiLabel("Selected: ","Dipilih: ") + file.name,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp,maxLines=2)
            TextButton(onClick={previewPosition=null;preview=file}){AksaraText(uiLabel("Open / Preview","Buka / Pratonton"),size=14f,weight=500,color=AksaraUnifiedGlass.primary)}
            if(onAttach!=null)TextButton(enabled=file.bytes<=256L*1024*1024,onClick={onAttach(file)}){AksaraText(uiLabel("Attach to Chat","Lampirkan ke Chat"),size=14f,weight=500,color=cortexActionInk(file.bytes<=256L*1024*1024))}
        }
    }
}

internal data class CortexStorageSnapshot(val granted:Boolean,val total:Long,val free:Long)

@Composable
internal fun CortexStorageStatus():CortexStorageSnapshot? {
    val context=LocalContext.current
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf<CortexStorageSnapshot?>(null) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(true) {
                status=withContext(Dispatchers.IO) {
                    runCatching {
                        val stat=android.os.StatFs(context.filesDir.absolutePath)
                        CortexStorageSnapshot(android.os.Environment.isExternalStorageManager(),stat.totalBytes,stat.availableBytes)
                    }.getOrNull()
                }
                delay(3000)
            }
        }
    }
    return status
}

/** Reuse Cortex's existing Storage browser and validated export path, not a second file manager. */
@Composable
internal fun CortexSharedWorkspace(onClose:()->Unit,onAttach:(Uri)->Unit) {
    val context=LocalContext.current
    val vm=remember { CortexSessionOwner.model(context.applicationContext as Application) }
    val scope=rememberCoroutineScope()
    var folder by rememberSaveable { mutableStateOf("") }
    var exportPath by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var staging by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var artifactView by remember { mutableStateOf(false) }
    val artifacts by produceState<List<Pair<String,my.aksara.nativeapp.feature.chat.AutonomousArtifacts.Artifact>>>(emptyList(),artifactView,revision) {
        if(artifactView)value=withContext(Dispatchers.IO){
            val root=File(context.filesDir,"autonomous-artifacts")
            if(java.nio.file.Files.isSymbolicLink(root.toPath())) emptyList()
            else root.listFiles().orEmpty().sortedByDescending{it.lastModified()}.take(100).mapNotNull{entry->
                my.aksara.nativeapp.feature.chat.AutonomousArtifacts.lookup(context,entry.name)?.let{entry.name to it}
            }
        }
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->uri?.let(vm::importDocument)}
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->uri?.let{vm.exportDocument(exportPath,it)}}
    AksaraGlassModal(onClose=onClose,preferredHeight=650.dp) {
        Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader("Shared Workspace",onClose)
            if(error.isNotBlank())Text(error,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
            if(staging)LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                TextButton(onClick={artifactView=false}) { Text(uiLabel("Linux Files","Fail Linux"),color=uiTextColor(AksaraUnifiedGlass.primary).copy(alpha=if(!artifactView)1f else .75f)) }
                TextButton(onClick={artifactView=true}) { Text(uiLabel("Chat Artifacts","Artifak Chat"),color=uiTextColor(AksaraUnifiedGlass.primary).copy(alpha=if(artifactView)1f else .75f)) }
            }
            if(artifactView) {
                if(artifacts.isEmpty())Text(uiLabel("No artifacts","Tiada artifak"),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=12.sp)
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    items(artifacts,key={it.first}){(id,artifact)->
                        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                            Column(Modifier.fillMaxWidth().padding(10.dp)){
                                Text(artifact.file.name,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp)
                                Text(android.text.format.Formatter.formatFileSize(context,artifact.file.length()),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=10.sp)
                                Row {
                                    TextButton(enabled=!staging&&artifact.file.length()<=256L*1024*1024,onClick={
                                        scope.launch {
                                            staging=true
                                            try {
                                                val verified=requireNotNull(my.aksara.nativeapp.feature.chat.AutonomousArtifacts.lookup(context,id))
                                                val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".autonomous.files",verified.file)
                                                onAttach(uri)
                                            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"Unable to attach"}
                                            finally{staging=false}
                                        }
                                    }){Text(uiLabel("Attach to Chat","Lampirkan ke Chat"),color=uiTextColor(AksaraUnifiedGlass.primary))}
                                    TextButton(enabled=!staging&&artifact.file.length()<=256L*1024*1024,onClick={
                                        scope.launch {
                                            staging=true
                                            try {
                                                val verified=requireNotNull(my.aksara.nativeapp.feature.chat.AutonomousArtifacts.lookup(context,id))
                                                val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".autonomous.files",verified.file)
                                                error=CortexPreviewRuntime.importFile(context,uri)
                                                folder="aksara-imports";artifactView=false;revision++
                                            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"Unable to import"}
                                            finally{staging=false}
                                        }
                                    }){AksaraText(uiLabel("Import to Linux","Import ke Linux"),size=14f,weight=500,color=AksaraUnifiedGlass.primary)}
                                }
                            }
                        }
                    }
                }
            } else key(revision){
                CortexStorageBrowser(vm,folder,{folder=it},{importer.launch(arrayOf("*/*"))},{entry->
                    exportPath=entry.relative;exporter.launch(entry.name)
                },onAttach={entry->
                    if(!staging)scope.launch {
                        staging=true
                        try { onAttach(CortexArtifacts.shareUri(context,entry.relative)) }
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){error=e.message?:"Unable to attach file"}
                        finally{staging=false}
                    }
                })
            }
        }
    }
}
