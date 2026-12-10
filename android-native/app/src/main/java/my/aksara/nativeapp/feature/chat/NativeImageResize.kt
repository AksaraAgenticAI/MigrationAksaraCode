package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlin.math.roundToInt

/** Bounded, deterministic Android execution, using the existing task, artifact and cancellation owners. */
internal object NativeImageResize {
    private val intent=Regex("""^(?:resize (?:the |this )?image(?: to)?|resize image:|kecilkan gambar(?: ini| ni)?(?: kepada| ke)?)[ ]+([0-9]{1,4})(?:[ ]*(?:px|pixels?|piksel))?[.!]?$""",RegexOption.IGNORE_CASE)
    private val rotateIntent=Regex("""^(?:rotate (?:the |this )?image(?: by)?|putar gambar(?: ini| ni)?(?: sebanyak)?)\\s+(90|180|270)(?:\\s*(?:degrees?|darjah|°))?[.!]?$""",RegexOption.IGNORE_CASE)
    fun rotation(text:String):Int?=rotateIntent.matchEntire(text.trim())?.groupValues?.get(1)?.toIntOrNull()
    fun rotatedDimensions(width:Int,height:Int,degrees:Int):Pair<Int,Int>{
        require(width in 1..2048&&height in 1..2048&&degrees in setOf(90,180,270))
        return if(degrees==180)width to height else height to width
    }
    fun edge(text:String):Int?=intent.matchEntire(text.trim())?.groupValues?.get(1)?.toIntOrNull()
    fun dimensions(width:Int,height:Int,edge:Int):Pair<Int,Int>{
        require(width>0&&height>0&&edge in 64..2048)
        val scale=minOf(1.0,edge.toDouble()/maxOf(width,height))
        return maxOf(1,(width*scale).roundToInt()) to maxOf(1,(height*scale).roundToInt())
    }
    suspend fun execute(context:Context,id:String,input:AutonomousInlineInput,edge:Int,emit:(String,String)->Unit,rotation:Int?=null):File=withContext(Dispatchers.IO){
        require(UUID.fromString(id).toString()==id&&edge in 64..2048&&(rotation==null||rotation in setOf(90,180,270)))
        require(NativeResourceGovernor.allowExtraWork(context)){"Device resources restricted"}
        val base=File(context.filesDir,"autonomous-artifacts").apply{mkdirs()}
        require(base.isDirectory&&!Files.isSymbolicLink(base.toPath()))
        val dir=File(base,id);require(dir.mkdir()&&dir.canonicalFile.parentFile==base.canonicalFile)
        val output=File(dir,AutonomousCore.Kind.IMAGE.nameOnDisk)
        var original:Bitmap?=null
        var resized:Bitmap?=null
        var complete=false
        try{
            emit("autonomous.native.image","running")
            input.stage(dir)
            val sources=File(dir,"aksara-input").listFiles().orEmpty()
            require(sources.size==1&&sources[0].extension.lowercase() in setOf("jpg","png","webp")){"Attach exactly one JPEG, PNG or WebP image."}
            val source=sources[0]
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(source.path,bounds)
            require(bounds.outWidth in 1..16000&&bounds.outHeight in 1..16000&&bounds.outWidth.toLong()*bounds.outHeight<=64_000_000L)
            val (w,h)=if(rotation==null)dimensions(bounds.outWidth,bounds.outHeight,edge) else rotatedDimensions(bounds.outWidth,bounds.outHeight,rotation)
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>edge*2)sample*=2
            currentCoroutineContext().ensureActive()
            val decoded=requireNotNull(BitmapFactory.decodeFile(source.path,BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888}))
            original=decoded
            val scaled=if(rotation==null)Bitmap.createScaledBitmap(decoded,w,h,true) else Bitmap.createBitmap(decoded,0,0,decoded.width,decoded.height,android.graphics.Matrix().apply{postRotate(rotation.toFloat())},true)
            resized=scaled
            currentCoroutineContext().ensureActive()
            output.outputStream().use{require(scaled.compress(Bitmap.CompressFormat.PNG,100,it))}
            val verify=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(output.path,verify)
            require(verify.outWidth==w&&verify.outHeight==h)
            currentCoroutineContext().ensureActive()
            AutonomousInlineInput.clean(dir)
            AutonomousArtifacts.mark(context,id,AutonomousCore.Kind.IMAGE,output)
            complete=true
            emit("autonomous.native.image","returned")
            output
        }finally{
            if(resized!==original)resized?.recycle()
            original?.recycle()
            AutonomousInlineInput.clean(dir)
            if(!complete){output.delete();File(dir,"ready.json").delete();dir.delete()}
        }
    }
}
