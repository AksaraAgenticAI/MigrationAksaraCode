package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import my.aksara.nativeapp.core.network.ChatApi
import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Import only the Studio record generated for this explicit request. */
internal object AutonomousStudioArtifact {
    suspend fun create(context:Context,api:ChatApi,id:String,prompt:String,emit:(String,String)->Unit):File {
        require(UUID.fromString(id).toString()==id)
        val result=AksaraNativeSystemBridge(context,api).execute(NativeToolRouter.Request(NativeToolRouter.Tool.STUDIO_GENERATE,prompt),emit)
        val imageId=requireNotNull(result.studioImageId){"Studio could not generate the image."}
        return importRecord(context,id,imageId)
    }
    internal suspend fun importRecord(context:Context,id:String,imageId:String):File {
        require(UUID.fromString(id).toString()==id)
        require(UUID.fromString(imageId).toString()==imageId)
        return withContext(Dispatchers.IO){
            val source=File(context.filesDir,"studio-v2/"+imageId+".png")
            require(source.isFile&&!Files.isSymbolicLink(source.toPath())&&source.length() in 1..AutonomousVideo.MAX_BYTES)
            val base=File(context.filesDir,"autonomous-artifacts")
            require(!Files.isSymbolicLink(base.toPath())&&(base.isDirectory||base.mkdir()))
            val folder=File(base,id);require(folder.mkdir())
            val out=File(folder,"output.png")
            var ok=false
            try{
                source.inputStream().buffered().use{input->out.outputStream().buffered().use{output->
                    val buffer=ByteArray(65536)
                    while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;output.write(buffer,0,n)}
                }}
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(out.absolutePath,bounds)
                require(bounds.outWidth>0&&bounds.outHeight>0&&out.length()==source.length())
                AutonomousArtifacts.mark(context,id,AutonomousCore.Kind.IMAGE,out)
                ok=true;out
            }finally{if(!ok){out.delete();File(folder,"ready.json").delete();folder.delete()}}
        }
    }
}
