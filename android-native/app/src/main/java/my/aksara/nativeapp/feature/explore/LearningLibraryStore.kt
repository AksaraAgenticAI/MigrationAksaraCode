package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** One authoritative AtomicFile, kept private and excluded from backup like ExploreStore.
 * Legacy keys remain the existing Brain reader's explicitly selected lesson projection. */
internal object LearningLibraryStore {
    data class Opened(val library:LearningLibrary,val projectionReady:Boolean)
    private fun file(context:Context)=AtomicFile(File(context.noBackupFilesDir,"explore-learning-library.json"))

    private fun canonical(context:Context):LearningLibrary? {
        val atomic=file(context)
        val raw=try{atomic.openRead().use{ExploreStore.bytes(it,32_000_000).decodeToString(throwOnInvalidSequence=true)}}
        catch(e:FileNotFoundException){
            if(atomic.baseFile.exists()||File(atomic.baseFile.path+".bak").exists())throw e
            return null
        }
        // An existing empty/malformed file is a failed read, not permission to
        // replace the authoritative library with the smaller legacy projection.
        return LearningLibrary.restore(raw)
    }

    private fun legacy(context:Context)=LearningLibrary.migrate(
        ExploreStore.read(context,"learning"),ExploreStore.read(context,"lesson"),ExploreStore.read(context,"attempt"),
        ExploreStore.read(context,"classroom"),ExploreStore.read(context,"inquiry"))

    /** Brain reads may reconstruct legacy state but must never migrate or repair files. */
    @Synchronized fun read(context:Context):LearningLibrary=canonical(context)?:legacy(context)

    /** Workspace entry repairs derived keys without rewriting an existing canonical library.
     * Only migrate when it is absent, and verify the migration before touching old data. */
    @Synchronized fun openForWorkspace(context:Context):Opened {
        val library=canonical(context)?:legacy(context).also{
            writeCanonical(context,it)
        }
        return Opened(library,repairProjection(context,library))
    }

    /** Authoritative failures throw. A derived-key failure must not make the caller roll
     * back the in-memory library after the canonical write has already committed. */
    @Synchronized fun save(context:Context,library:LearningLibrary):Boolean{
        writeCanonical(context,library)
        return repairProjection(context,library)
    }

    private fun writeCanonical(context:Context,library:LearningLibrary){
        val raw=library.save();require(raw.length<=16_000_000)
        val bytes=raw.toByteArray();require(bytes.size<=32_000_000)
        val atomic=file(context);val out=atomic.startWrite()
        try{out.write(bytes);atomic.finishWrite(out)}catch(e:Throwable){atomic.failWrite(out);throw e}
        // AtomicFile's finishWrite returns Unit, and some platform failures are logged.
        // Check the committed bytes before legacy projection writes, using bounded scratch space.
        atomic.openRead().use{input->
            val buffer=ByteArray(16_384)
            var offset=0
            while(offset<bytes.size){
                val count=input.read(buffer,0,minOf(buffer.size,bytes.size-offset))
                check(count>0){"Learning library write was not persisted"}
                for(i in 0 until count)check(buffer[i]==bytes[offset+i]){"Learning library write was not persisted"}
                offset+=count
            }
            check(input.read()==-1){"Learning library write was not persisted"}
        }
    }

    private fun repairProjection(context:Context,library:LearningLibrary):Boolean {
        // Project only the selected lesson; private notes and other course contents stay out.
        val active=library.active
        val projection=mapOf("learning" to active?.material.orEmpty(),"lesson" to (active?.let{"${it.page}\n${it.material}"}?:""),
            "attempt" to active?.quiz.orEmpty(),"classroom" to active?.classroom.orEmpty(),"inquiry" to active?.inquiry.orEmpty())
        return try{
            projection.forEach{(key,text)->if(ExploreStore.read(context,key)!=text){
                ExploreStore.save(context,key,text)
                check(ExploreStore.read(context,key)==text){"Learning projection was not persisted"}
            }}
            true
        }catch(e:java.util.concurrent.CancellationException){throw e}
        catch(_:Exception){false}
    }
}
