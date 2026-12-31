package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** One authoritative AtomicFile, kept private and excluded from backup like ExploreStore.
 * Legacy keys remain the existing Brain reader's explicitly selected lesson projection. */
internal object LearningLibraryStore {
    private fun file(context:Context)=AtomicFile(File(context.noBackupFilesDir,"explore-learning-library.json"))
    @Synchronized fun read(context:Context):LearningLibrary {
        val raw=try{file(context).openRead().use{ExploreStore.bytes(it,32_000_000).decodeToString(throwOnInvalidSequence=true)}}
            catch(_:java.io.FileNotFoundException){""}
        return if(raw.isNotBlank())LearningLibrary.restore(raw) else LearningLibrary.migrate(
            ExploreStore.read(context,"learning"),ExploreStore.read(context,"lesson"),ExploreStore.read(context,"attempt"),
            ExploreStore.read(context,"classroom"),ExploreStore.read(context,"inquiry"))
    }
    @Synchronized fun save(context:Context,library:LearningLibrary){
        val raw=library.save();require(raw.length<=16_000_000)
        val bytes=raw.toByteArray();require(bytes.size<=32_000_000)
        val atomic=file(context);val out=atomic.startWrite()
        try{out.write(bytes);atomic.finishWrite(out)}catch(e:Throwable){atomic.failWrite(out);throw e}
        // Project the selected lesson into existing approved read paths; do not expose the full library automatically.
        val active=library.active
        val projection=mapOf("learning" to active?.material.orEmpty(),"lesson" to (active?.let{"${it.page}\n${it.material}"}?:""),
            "attempt" to active?.quiz.orEmpty(),"classroom" to active?.classroom.orEmpty(),"inquiry" to active?.inquiry.orEmpty())
        projection.forEach{(key,text)->if(ExploreStore.read(context,key)!=text)ExploreStore.save(context,key,text)}
    }
}
