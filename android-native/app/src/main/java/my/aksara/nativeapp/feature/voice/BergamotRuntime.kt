package my.aksara.nativeapp.feature.voice

import android.content.Context
import com.duckduckgo.translatekit.ModelSpec
import com.duckduckgo.translatekit.TranslateKit
import java.io.File

/** Single owner of the native Bergamot engine for packaged and downloaded models. Call off the main thread. */
internal object BergamotRuntime {
    @Synchronized fun prepare(context:Context) {
        if(!TranslateKit.isInitialized())try{TranslateKit.init(context.applicationContext)}
        catch(e:LinkageError){throw IllegalStateException("Bergamot runtime unavailable",e)}
        check(TranslateKit.isInitialized()){"Bergamot runtime unavailable"}
    }
    /** [vocabs] holds one shared vocabulary, or source then target. */
    fun translate(context:Context,source:String,target:String,text:String,model:File,vocabs:List<File>,shortlist:File):String {
        prepare(context)
        return try{
            val loaded=TranslateKit.loadModel(ModelSpec(sourceLang=source,targetLang=target,modelPath=model.absolutePath,
                vocabPaths=vocabs.map{it.absolutePath},shortlistPath=shortlist.absolutePath))
            try{loaded.translate(text,false).text.also{check(it.isNotBlank())}}finally{loaded.close()}
        }catch(e:LinkageError){throw IllegalStateException("Bergamot runtime unavailable",e)}
    }
}
