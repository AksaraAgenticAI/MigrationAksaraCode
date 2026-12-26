package my.aksara.nativeapp.feature.voice

import android.content.Context
import com.duckduckgo.translatekit.ModelSpec
import com.duckduckgo.translatekit.TranslateKit
import com.duckduckgo.translatekit.TranslationModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Single owner of the native Bergamot engine for packaged and downloaded models. Call off the main thread. */
internal object BergamotRuntime {
    /** A conversation goes both ways, so the two directions stay open between its sentences. */
    private val housekeeping=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private val models=KeptModels<ModelSpec,TranslationModel>(2,90_000L,housekeeping){it.close()}
    /** Also needed when the files of a model are replaced or removed. */
    fun release()=models.release()
    fun releaseWarm(){housekeeping.launch{release()}}
    @Synchronized fun prepare(context:Context) {
        if(!TranslateKit.isInitialized())try{TranslateKit.init(context.applicationContext)}
        catch(e:LinkageError){throw IllegalStateException("Bergamot runtime unavailable",e)}
        check(TranslateKit.isInitialized()){"Bergamot runtime unavailable"}
    }
    /** [vocabs] holds one shared vocabulary, or source then target. */
    fun translate(context:Context,source:String,target:String,text:String,model:File,vocabs:List<File>,shortlist:File):String {
        prepare(context)
        return try{
            val spec=ModelSpec(sourceLang=source,targetLang=target,modelPath=model.absolutePath,
                vocabPaths=vocabs.map{it.absolutePath},shortlistPath=shortlist.absolutePath)
            models.use(spec,{TranslateKit.loadModel(spec)}){loaded->loaded.translate(text,false).text}.also{check(it.isNotBlank())}
        }catch(e:LinkageError){throw IllegalStateException("Bergamot runtime unavailable",e)}
    }
}
