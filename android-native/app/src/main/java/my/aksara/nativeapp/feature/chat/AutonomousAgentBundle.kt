package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import my.aksara.nativeapp.core.concurrency.runCatchingCancellable
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.linux.CortexPreviewRuntime
import my.aksara.nativeapp.core.network.NativeSensitiveInput
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Import only explicit deliverables, never execute imported files. */
internal object AutonomousAgentBundle {
    private val mediaExtensions=setOf("mp4","webm","mov","mp3","wav","flac","aac","m4a","ogg")
    private val imageExtensions=setOf("png","jpg","jpeg","webp","gif")
    private val officeParts=mapOf("xlsx" to "xl/workbook.xml","pptx" to "ppt/presentation.xml","docx" to "word/document.xml","ods" to "content.xml")
    /** Build leftovers and files that hold keys by definition. Any other name says nothing about what is inside. */
    private val forbidden=setOf("node_modules","__pycache__","keystore","local.properties","gradle.properties")
    private val keyStores=setOf("jks","keystore","ppk","kdbx")
    fun accepted(name:String):Boolean {
        val lower=name.lowercase()
        return lower !in forbidden&&lower.substringAfterLast('.',"") !in keyStores&&!CortexPreviewRuntime.privateStorageName(name)
    }
    internal data class Inventory(val files:List<File>,val withheld:List<File>)
    /** Every regular file below [root]. A file or folder that cannot be delivered is listed, never dropped without a word. */
    internal fun inventory(root:File):Inventory {
        val files=mutableListOf<File>();val withheld=mutableListOf<File>()
        fun walk(dir:File,depth:Int){
            require(depth<=16){"Project structure is nested too deeply."}
            for(f in dir.listFiles().orEmpty().sortedBy{it.name}){
                if(Files.isSymbolicLink(f.toPath())){withheld+=f;continue}
                require(f.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
                if(!accepted(f.name))withheld+=f
                else if(f.isDirectory)walk(f,depth+1)
                else if(f.isFile)files+=f
                require(files.size<=4096){"Too many files."}
            }
        }
        walk(root,0)
        return Inventory(files,withheld)
    }
    /** An actual key or token inside the file, whatever it is called. */
    internal fun holdsCredential(file:File):Boolean = file.inputStream().reader(Charsets.UTF_8).buffered().use{reader->
        val buffer=CharArray(65536);var tail="";var found=false
        while(!found){
            val n=reader.read(buffer);if(n<0)break
            val text=tail+String(buffer,0,n)
            found=NativeSensitiveInput.credential(text)
            tail=text.takeLast(512)
        }
        found
    }
    /** What the file check found, and whether the file passed it. A damaged file is described, not thrown. */
    internal fun finding(file:File):Pair<Boolean,String> = runCatchingCancellable{verify(file)}
        .fold({true to it},{false to "check failed: "+(it.message?:"unreadable").take(160)})
    private fun verify(file:File):String {
        val ext=file.extension.lowercase()
        when {
            file.length()==0L->return "empty file"
            ext in officeParts->{
                ZipFile(file).use{z->require(z.getEntry(officeParts.getValue(ext))!=null){"Office package is incomplete."}}
                return "package structure"
            }
            ext in mediaExtensions->{
                val r=MediaMetadataRetriever()
                try{
                    r.setDataSource(file.absolutePath)
                    require((r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0)>0){"Media has no valid duration."}
                    if(ext in setOf("mp4","webm","mov")){
                        val frame=r.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?:error("Video could not be decoded.")
                        frame.recycle()
                    }
                }finally{r.release()}
                return "media metadata/decode"
            }
            ext in imageExtensions->{
                val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(file.absolutePath,opts)
                require(opts.outWidth>0&&opts.outHeight>0){"Image is invalid."}
                return "image bounds"
            }
            ext=="pdf"->{require(file.inputStream().use{val b=ByteArray(5);it.read(b)==5&&String(b)=="%PDF-"});return "PDF signature"}
            ext=="json"||ext=="ipynb"->{
                if(file.length()>16*1024*1024)return "present; too large to parse here"
                val p=JSONTokener(file.readText());val v=p.nextValue();require(v is JSONObject||v is JSONArray);require(p.nextClean()==0.toChar())
                return "JSON parsed"
            }
            ext=="glb"->{require(file.inputStream().use{val b=ByteArray(4);it.read(b)==4&&String(b)=="glTF"});return "GLB signature"}
            ext in setOf("sqlite","db")->{require(file.inputStream().use{val b=ByteArray(16);it.read(b)==16&&String(b)=="SQLite format 3\u0000"});return "SQLite signature"}
            else->return "present; not executed by importer"
        }
    }
    internal fun requiredFormats(objective:String):Set<String> {
        val q=objective.lowercase()
        val requested=linkedSetOf<String>()
        if(Regex("""\b(?:dataset|fail|data)\s+csv\b|\bcsv\s+(?:dataset|file)\b""").containsMatchIn(q))requested+="csv"
        if(Regex("""\b(?:graf|chart|plot|imej|gambar)\s+png\b|\bpng\s+(?:chart|plot|image)\b""").containsMatchIn(q))requested+="png"
        return requested
    }
    internal fun checkedSource(root:File,source:File):File {
        val boundary=root.canonicalFile
        require(!Files.isSymbolicLink(root.toPath())&&root.isDirectory)
        // Android app storage can have a legitimate alias above the workspace
        // (for example /data/user/0 versus /data/data). Resolve only that
        // trusted root, never a symlink within the deliverables directory.
        val lexicalRoot=root.toPath().toAbsolutePath().normalize()
        val lexicalSource=source.toPath().toAbsolutePath().normalize()
        require(lexicalSource.startsWith(lexicalRoot)&&lexicalSource!=lexicalRoot)
        var current=boundary.toPath()
        for(part in lexicalRoot.relativize(lexicalSource)){
            current=current.resolve(part)
            require(!Files.isSymbolicLink(current)){"A linked file cannot be delivered."}
        }
        require(Files.isRegularFile(current,NOFOLLOW_LINKS)){"Deliverable is not a regular file."}
        return current.toFile()
    }
    suspend fun export(context:Context,id:String,workspace:File,objective:String=""):File {
        require(UUID.fromString(id).toString()==id)
        val root=File(workspace,"deliverables")
        require(root.isDirectory&&!Files.isSymbolicLink(root.toPath())&&root.canonicalFile.parentFile==workspace.canonicalFile){"The agent has not produced a deliverables folder yet."}
        val (files,leftOut)=inventory(root)
        val withheld=JSONArray();var withheldTotal=0
        fun withhold(file:File,reason:String){withheldTotal++;if(withheld.length()<200)withheld.put(JSONObject().put("path",file.relativeTo(root).invariantSeparatorsPath).put("reason",reason))}
        leftOut.forEach{withhold(it,"private, hidden, linked or build file")}
        require(files.any{it.length()>0}){"No deliverable can be imported."}
        val total=files.sumOf{it.length()}
        require(total in 1..AutonomousVideo.MAX_BYTES-4_000_000){appText("The project is too large to export.","Saiz projek melebihi kapasiti eksport.")}
        val base=File(context.filesDir,"autonomous-artifacts")
        require(!Files.isSymbolicLink(base.toPath())&&(base.isDirectory||base.mkdir()))
        require(base.usableSpace>total+files.maxOf{it.length()}+4_000_000){"Not enough storage."}
        val dir=File(base,id);require(!Files.isSymbolicLink(dir.toPath())&&dir.mkdir())
        val output=File(dir,"output.zip");var success=false
        try{
            val records=JSONArray()
            var copiedTotal=0L
            var failed=0;var usable=0;val soundFormats=mutableSetOf<String>()
            ZipOutputStream(output.outputStream().buffered()).use{z->
                for(f in files){
                    currentCoroutineContext().ensureActive()
                    val relative=f.relativeTo(root).invariantSeparatorsPath
                    require(!relative.contains('\\')&&!relative.contains(':')&&relative.split('/').all{it.isNotBlank()&&it!=".."&&it!="."})
                    val source=checkedSource(root,f)
                    val expected=source.length();val modified=source.lastModified()
                    require(copiedTotal+expected<=total){"The deliverables changed while they were being copied."}
                    // Verify the exact staged bytes, not a mutable agent workspace path.
                    val staged=Files.createTempFile(dir.toPath(),".snapshot-","."+source.extension).toFile()
                    try{
                        var count=0L
                        Files.newInputStream(source.toPath(),NOFOLLOW_LINKS).buffered().use{input->
                            staged.outputStream().buffered().use{out->
                                val buffer=ByteArray(65536)
                                while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break
                                    count+=n;require(count<=expected);out.write(buffer,0,n)}
                            }
                        }
                        require(count==expected&&checkedSource(root,f).length()==expected&&source.lastModified()==modified){appText("A file changed while it was being copied.","Deliverable berubah semasa disalin.")}
                        if(f.extension.lowercase() !in mediaExtensions+imageExtensions+officeParts.keys&&holdsCredential(staged)){withhold(f,"contains a key or token");continue}
                        // One damaged file is delivered under its own finding; it does not take the rest of the project with it.
                        val (sound,validation)=finding(staged)
                        if(!sound)failed++ else if(expected>0){usable++;soundFormats+=f.extension.lowercase()}
                        val md=MessageDigest.getInstance("SHA-256")
                        z.putNextEntry(ZipEntry("deliverables/"+relative))
                        var written=0L
                        staged.inputStream().buffered().use{input->val buffer=ByteArray(65536);while(true){
                            currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break
                            written+=n;require(written<=count);md.update(buffer,0,n);z.write(buffer,0,n)
                        }}
                        require(written==count);z.closeEntry()
                        copiedTotal+=count
                        val digest=md.digest().joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
                        records.put(JSONObject().put("path",relative).put("bytes",count).put("sha256",digest).put("validation",validation))
                    }finally{staged.delete()}
                }
                // An empty marker file is legitimate, but it does not make a set of damaged files a result.
                require(usable>0){"No deliverable passed its file check."}
                // Read from the wording, so it is reported and never decides: the task may only have mentioned the format.
                val unseen=requiredFormats(objective)-soundFormats
                z.putNextEntry(ZipEntry("manifest.json"))
                z.write(JSONObject().put("projectId",id).put("state","imported").put("agentReview","not_requested").put("note","File checks do not independently establish correctness or test claims. Review agent README/logs.").put("files",records).put("failedChecks",failed).put("formatsNotFound",JSONArray(unseen.toList())).put("withheldTotal",withheldTotal).put("withheld",withheld).toString(2).toByteArray())
                z.closeEntry()
            }
            ZipFile(output).use{z->require(z.size()==records.length()+1&&z.getEntry("manifest.json")!=null)}
            AutonomousArtifacts.mark(context,id,AutonomousCore.Kind.ZIP,output)
            success=true;return output
        }finally{if(!success){output.delete();File(dir,"ready.json").delete();dir.delete()}}
    }
}
