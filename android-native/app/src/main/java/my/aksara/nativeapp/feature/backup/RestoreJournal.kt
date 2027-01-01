package my.aksara.nativeapp.feature.backup

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import my.aksara.nativeapp.core.storage.ArchiveCipher

/**
 * Resolve only the Android framework's sandbox prefix (which can be /data/user/0
 * or an alias). Never canonicalize a child: the journal must still reject child
 * symlinks, including a link that points inside the sandbox.
 */
internal fun restoreSandboxPath(sandbox:File,directory:File):File {
    val base=sandbox.absoluteFile.toPath().normalize()
    val path=directory.absoluteFile.toPath().normalize()
    require(path.startsWith(base)){"Restore path is outside the application sandbox"}
    return File(sandbox.canonicalFile,base.relativize(path).toString())
}

/** A device-private undo generation, armed durably BEFORE any canonical write.
 * Recovery always restores the complete old generation, even if recovery itself
 * is interrupted. Immutable encrypted payloads survive until the active journal
 * is atomically retired. No user content or raw keys are stored in plaintext.
 * The caller owns canonical store locks and must not publish new state until finish. */
internal class RestoreJournal(
    private val root:File,
    private val targets:Map<String,File>,
    private val cipher:ArchiveCipher,
    private val syncDirectory:(File)->Unit,
    private val point:(String)->Unit={}
) {
    private val active get()=File(root,"active")
    val pending get()=active.exists()
    private val aad="aksara.restore.undo.v1".toByteArray()

    fun lock():Closeable {
        check(root.isDirectory||root.mkdirs())
        val channel=FileChannel.open(File(root,"lock").toPath(),StandardOpenOption.CREATE,StandardOpenOption.WRITE)
        val lock=try{channel.lock()}catch(e:Throwable){channel.close();throw e}
        return Closeable{try{lock.release()}finally{channel.close()}}
    }

    fun discardInactive() {
        // Neither directory can name an incomplete canonical transaction.
        for(name in listOf("preparing","completed"))remove(File(root,name))
    }

    /** Leaves a recovery that cannot be completed, by the owner's decision. What the restore was changing may be half old and half new,
     * so it is never opened: every such store starts empty. The stores and the undo both move to a folder of their own; nothing is
     * deleted. The journal moves last, so an interruption leaves it pending and this can be repeated. */
    fun setAside(settings:(ByteArray)->Unit):File {
        check(pending)
        val manifest=runCatching{cipher.open(File(active,"manifest.enc").readBytes(),aad)}.getOrNull()
            ?.let{plain->try{runCatching{JSONObject(String(plain,Charsets.UTF_8))}.getOrNull()}finally{plain.fill(0)}}
        val named=manifest?.optJSONArray("targets")?.let{a->(0 until a.length()).mapNotNull{a.optJSONObject(it)?.optString("id")}}
            ?.filter{it in targets}
        // Without a readable list, any of them may have been changed.
        val ids=if(named.isNullOrEmpty())targets.keys.toList() else named
        val kept=generateSequence(1){it+1}.map{File(root,"aside-$it")}.first{!it.exists()}
        check(kept.mkdirs())
        for(id in ids.sorted()) {
            val from=targets.getValue(id)
            if(!Files.exists(from.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))continue
            Files.move(from.toPath(),File(kept,id).toPath(),StandardCopyOption.ATOMIC_MOVE)
            syncDirectory(parent(from))
            point("aside:$id")
        }
        // Settings are separate values, and the old ones are in the journal when it can be read.
        manifest?.optString("settings")?.takeIf{it.isNotEmpty()}?.let{text->
            runCatching{Base64.getDecoder().decode(text)}.getOrNull()?.let{old->try{runCatching{settings(old)}}finally{old.fill(0)}}
        }
        syncDirectory(kept)
        Files.move(active.toPath(),File(kept,"journal").toPath(),StandardCopyOption.ATOMIC_MOVE)
        syncDirectory(kept);syncDirectory(root)
        return kept
    }

    fun prepare(ids:Set<String>,settings:ByteArray) {
        check(!pending){"A restore still needs recovery"}
        require(ids.all{it in targets})
        discardInactive()
        val preparing=File(root,"preparing")
        check(preparing.mkdirs())
        val groups=JSONArray();var serial=0
        for(id in ids.sorted()) {
            val target=targets.getValue(id)
            rejectLinks(target)
            val entries=JSONArray()
            val directory=target.isDirectory
            val present=target.exists()
            if(present) {
                val files=if(directory)target.walkTopDown().onFail{_,error->throw error}.toList() else listOf(target)
                for(source in files) {
                    if(source==target&&directory)continue
                    val relative=if(directory)source.relativeTo(target).invariantSeparatorsPath else ""
                    val entry=JSONObject().put("path",relative).put("directory",source.isDirectory)
                    if(source.isFile) {
                        val key=BackupKey.ephemeral()
                        val name="${serial++}.sealed"
                        val sealed=File(preparing,name)
                        if(preparing.usableSpace<source.length()+16L*1024*1024)throw IOException("Not enough restore recovery storage")
                        FileOutputStream(sealed).use{out->
                            // Closing encryption must finish its last authenticated piece
                            // while the outer file descriptor remains open for fsync.
                            val leaveOpen=object:java.io.FilterOutputStream(out){override fun close(){flush()}}
                            key.seal(leaveOpen).use{encrypted->source.inputStream().use{it.copyTo(encrypted,64*1024)}}
                            out.fd.sync()
                        }
                        // A journal that cannot be read back must never authorize
                        // a canonical mutation, including a full-disk/short-write case.
                        key.open(sealed.inputStream().buffered()).use{saved->source.inputStream().use{original->
                            val a=ByteArray(64*1024);val b=ByteArray(64*1024)
                            while(true){
                                val count=original.read(a)
                                if(count<0){check(saved.read()==-1);break}
                                java.io.DataInputStream(saved).readFully(b,0,count)
                                check((0 until count).all{a[it]==b[it]}){"Restore undo readback differs"}
                            }
                        }}
                        val material=key.journalMaterial()
                        try{entry.put("key",Base64.getEncoder().encodeToString(material))}finally{material.fill(0)}
                        entry.put("blob",name)
                    }else require(source.isDirectory){"Unsupported restore source"}
                    entries.put(entry)
                    point("snapshot:$id:$relative")
                }
            }
            groups.put(JSONObject().put("id",id).put("present",present).put("directory",directory).put("entries",entries))
        }
        val manifest=JSONObject().put("schema",1).put("targets",groups)
            .put("settings",Base64.getEncoder().encodeToString(settings)).toString().toByteArray(Charsets.UTF_8)
        try {
            val file=File(preparing,"manifest.enc")
            FileOutputStream(file).use{it.write(cipher.seal(manifest,aad));it.fd.sync()}
            check(cipher.open(file.readBytes(),aad).contentEquals(manifest))
        }finally{manifest.fill(0)}
        syncDirectory(preparing)
        Files.move(preparing.toPath(),active.toPath(),StandardCopyOption.ATOMIC_MOVE)
        syncDirectory(root)
        syncDirectory(parent(root))
        point("armed")
    }

    /** Verify ALL sealed files before restoring ANY target. Never delete an
     * unreadable active journal: a later retry may be the only recovery path. */
    fun rollback(settings:(ByteArray)->Unit) {
        if(!pending){discardInactive();return}
        val plain=cipher.open(File(active,"manifest.enc").readBytes(),aad)
        val manifest=try{JSONObject(String(plain,Charsets.UTF_8))}finally{plain.fill(0)}
        require(manifest.getInt("schema")==1)
        val rows=manifest.getJSONArray("targets")
        val seen=HashSet<String>()
        val groups=(0 until rows.length()).map{rows.getJSONObject(it)}
        fun entries(group:JSONObject)=group.getJSONArray("entries").let{a->(0 until a.length()).map{a.getJSONObject(it)}}
        fun target(group:JSONObject):File=targets.getValue(group.getString("id"))
        fun destination(group:JSONObject,entry:JSONObject):File {
            val relative=entry.getString("path")
            require(relative.isEmpty()&&!group.getBoolean("directory") || relative.isNotEmpty()&&
                relative.split('/').all{it.isNotEmpty()&&it!="."&&it!=".."&&!it.contains('\\')})
            return if(relative.isEmpty())target(group) else File(target(group),relative)
        }
        fun open(entry:JSONObject):java.io.InputStream {
            val name=entry.getString("blob");require(Regex("[0-9]+\\.sealed").matches(name))
            val material=Base64.getDecoder().decode(entry.getString("key"))
            val key=try{BackupKey.fromJournalMaterial(material)}finally{material.fill(0)}
            return key.open(File(active,name).inputStream().buffered())
        }
        for(group in groups) {
            val id=group.getString("id");require(id in targets&&seen.add(id))
            rejectLinks(target(group))
            val paths=HashSet<String>()
            for(entry in entries(group)) {
                destination(group,entry)
                require(paths.add(entry.getString("path")))
                if(!entry.getBoolean("directory"))open(entry).use{input->
                    val buffer=ByteArray(64*1024);while(input.read(buffer)>=0){}
                }
            }
        }
        val prefs=Base64.getDecoder().decode(manifest.getString("settings"))
        // Parse/validate preference snapshots before any file changes, too.
        JSONObject(String(prefs,Charsets.UTF_8))
        point("verified")
        for(group in groups) {
            val to=target(group)
            remove(to)
            if(group.getBoolean("present")) {
                if(group.getBoolean("directory"))check(to.mkdirs())
                for(entry in entries(group)) {
                    val file=destination(group,entry)
                    if(entry.getBoolean("directory")){check(file.isDirectory||file.mkdirs());continue}
                    val folder=parent(file)
                    check(folder.isDirectory||folder.mkdirs())
                    val temp=File(folder,file.name+".restore-tmp")
                    FileOutputStream(temp).use{out->open(entry).use{it.copyTo(out,64*1024)};out.fd.sync()}
                    Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                    syncDirectory(folder)
                    point("restore:${group.getString("id")}:${entry.getString("path")}")
                }
                if(to.isDirectory)syncDirectory(to)
            }
            syncDirectory(parent(to))
            point("restored:${group.getString("id")}")
        }
        try{settings(prefs)}finally{prefs.fill(0)}
        point("settings-restored")
        finish()
    }

    /** The only success point. Rename, sync, THEN permit publication/cleanup. */
    fun finish() {
        if(!pending)return
        // Store-level atomic renames must be durable before the journal's
        // success marker. Sync every selected canonical file and its directory.
        val decoded=cipher.open(File(active,"manifest.enc").readBytes(),aad)
        val manifest=try{JSONObject(String(decoded,Charsets.UTF_8))}finally{decoded.fill(0)}
        val rows=manifest.getJSONArray("targets")
        for(index in 0 until rows.length()) {
            val target=targets.getValue(rows.getJSONObject(index).getString("id"))
            rejectLinks(target)
            val entries=if(target.isDirectory)target.walkBottomUp().onFail{_,error->throw error}.toList() else listOf(target)
            for(file in entries)when {
                file.isFile->file.inputStream().use{it.fd.sync()}
                file.isDirectory->syncDirectory(file)
            }
            syncDirectory(parent(target))
        }
        point("canonical-synced")
        val completed=File(root,"completed")
        remove(completed)
        Files.move(active.toPath(),completed.toPath(),StandardCopyOption.ATOMIC_MOVE)
        try{syncDirectory(root)}catch(e:Throwable){
            // An unsuccessful retirement must remain recoverable in this process.
            try{Files.move(completed.toPath(),active.toPath(),StandardCopyOption.ATOMIC_MOVE);syncDirectory(root)}
            catch(restore:Throwable){e.addSuppressed(restore)}
            throw e
        }
        point("retired")
        // Cleanup failure cannot turn a durably completed transaction into failure.
        runCatching{remove(completed)}
    }

    private fun remove(file:File) {
        if(file.exists()&&!file.deleteRecursively())throw IOException("Restore recovery storage unavailable")
    }
    private fun parent(file:File)=file.absoluteFile.parentFile?:throw IOException("Invalid restore destination")
    private fun rejectLinks(file:File) {
        // Targets are fixed app-owned paths, never paths supplied by an archive.
        var parent:File?=file
        while(parent!=null){require(!Files.isSymbolicLink(parent.toPath()));parent=parent.parentFile}
        if(file.isDirectory)file.walkTopDown().onFail{_,error->throw error}.forEach{require(!Files.isSymbolicLink(it.toPath()))}
    }
}
