package my.aksara.nativeapp.feature.studio

import my.aksara.nativeapp.core.runCatchingCancellable
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.BackendNetworkErrors
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Native client for the same published Studio contract, with no provider tokens in the APK. */
internal object StudioGateway {
    private val client = my.aksara.nativeapp.core.network.SharedHttp.builder().addInterceptor(my.aksara.nativeapp.core.network.InstallationToken.interceptor).connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(80,TimeUnit.SECONDS).callTimeout(85,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    private val endpoint get() = BackendRoutes.configuredOrigin + BackendRoutes.STUDIO_IMAGE
    data class Result(val bitmap:Bitmap,val model:String,val elapsed:Long,val width:Int,val height:Int)
    data class HordeEdit(val mode:String,val image:String,val mask:String?=null)
    suspend fun generate(prompt:String,model:String,style:String,quality:String,ratio:String,seed:Long?=null,edit:HordeEdit?=null):Result = withContext(Dispatchers.IO) {
        require(prompt.trim().length in 4..1200) {"Prompt mesti 4 hingga 1200 aksara."}
        require(model in setOf("schnell","klein","ovh","horde")) {"Model is not supported."}
        require(style in setOf("none","antara","sastera","langit","falsafah","cinta","futuristik","realistic","illustration","minimal","fantasy")) {"Preset is not supported."}
        require(quality in setOf("fast","balanced","detail")) {"Quality is not supported."}
        require(ratio in setOf("1:1","4:5","9:16","16:9","3:2")) {"Aspect ratio is not supported."}
        StudioRules.cloud(model,ratio,quality,seed)
        val body=JSONObject().put("prompt",prompt.trim()).put("model",model)
            .put("style",style).put("quality",if(model=="horde")"balanced" else quality).put("ratio",ratio).apply { if(seed!=null) put("seed",seed) }
        if(edit!=null){require(model=="horde"&&edit.mode in setOf("img2img","inpainting")&&edit.image.length in 1..600000&&((edit.mode=="inpainting"&&edit.mask!=null&&edit.mask.length in 1..600000)||(edit.mode=="img2img"&&edit.mask==null))){"Horde edit is invalid."};body.put("hordeEdit",JSONObject().put("mode",edit.mode).put("image",edit.image).apply{edit.mask?.let{put("mask",it)}})}
        val origin=if(edit!=null)BackendRoutes.nativeGatewayOrigin else BackendRoutes.configuredOrigin
        val route=origin+BackendRoutes.STUDIO_IMAGE
        val request=Request.Builder().url(route).post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("Accept","application/json").header("Origin",origin).build()
        val started=android.os.SystemClock.elapsedRealtime()
        var response=try{client.newCall(request).awaitBoundedText(7_000_000)}catch(e:IOException){throw BackendNetworkErrors.translate(e,origin)}
        if(model=="horde"&&response.code==202){
            val ticket=JSONObject(response.text).optString("ticket")
            require(ticket.isNotBlank()&&ticket.length<=160){"Horde queue ticket is invalid."}
            fun action(name:String)=Request.Builder().url(route)
                .post(JSONObject().put("hordeAction",name).put("ticket",ticket).toString().toRequestBody("application/json".toMediaType()))
                .header("Accept","application/json").header("Origin",origin).build()
            var completed=false
            try{
                while(response.code==202&&android.os.SystemClock.elapsedRealtime()-started<240000){
                    kotlinx.coroutines.delay(5000)
                    response=client.newCall(action("status")).awaitBoundedText(7_000_000)
                }
                if(response.code==202)throw IOException("The AI Horde queue is not ready after 4 minutes. Try again later.")
                completed=response.isSuccessful
            }finally{
                if(!completed)kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO){
                    runCatchingCancellable{client.newCall(action("cancel")).awaitBoundedText(64000)}
                }
            }
        }
        run {
            val raw=response.text.takeIf{it.isNotBlank()}
                ?: throw IOException("Studio response is empty or too large.")
            val json=try{JSONObject(raw)}catch(_:Exception){throw IOException("Studio returned an invalid response (HTTP "+response.code+").")}
            if(!response.isSuccessful||!json.optBoolean("ok"))
                throw IOException(json.optString("error","Studio failed (HTTP "+response.code+")."))
            val encoded=json.optString("image")
            require(encoded.isNotBlank()&&encoded.length<=6_500_000) {"Image data is invalid."}
            val bytes=Base64.decode(encoded,Base64.DEFAULT)
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
            require(bounds.outWidth in 256..1920&&bounds.outHeight in 256..1920) {"Image dimensions are invalid."}
            // Preserve full ARGB fidelity; never perform density scaling on generated pixels.
            val decode=BitmapFactory.Options().apply {
                inPreferredConfig=Bitmap.Config.ARGB_8888
                inScaled=false
                inMutable=false
            }
            val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size,decode)
                ?: throw IOException("The Studio image could not be read.")
            Result(bitmap,json.optString("modelName",model),json.optLong("durationMs",android.os.SystemClock.elapsedRealtime()-started),bounds.outWidth,bounds.outHeight)
        }
    }
    data class Speech(val bytes:ByteArray,val model:String)
    suspend fun speech(text:String,provider:String,language:String):Speech=withContext(Dispatchers.IO){
        require(text.trim().length in 1..200){"Teks audio mesti 1–200 aksara."}
        val body=JSONObject().put("speechAction","generate").put("provider",provider).put("language",language).put("text",text.trim())
        val origin=BackendRoutes.nativeGatewayOrigin
        val req=Request.Builder().url(origin+BackendRoutes.STUDIO_IMAGE).post(body.toString().toRequestBody("application/json".toMediaType())).header("Accept","application/json").header("Origin",origin).build()
        val response=client.newCall(req).awaitBoundedText(4_800_000)
        val json=JSONObject(response.text)
        if(!response.isSuccessful||!json.optBoolean("ok"))throw IOException(json.optString("error","Audio failed (HTTP "+response.code+")."))
        val encoded=json.optString("audio")
        require(json.optString("mime")=="audio/wav"&&encoded.length in 1..4_700_000){"Audio is invalid."}
        val bytes=Base64.decode(encoded,Base64.DEFAULT)
        require(bytes.size in 44..3_500_000&&String(bytes,0,4,Charsets.US_ASCII)=="RIFF"&&String(bytes,8,4,Charsets.US_ASCII)=="WAVE"){"WAV is invalid."}
        Speech(bytes,json.optString("modelName",provider))
    }
    suspend fun enhance(prompt:String):String = withContext(Dispatchers.IO) {
        val clean=StudioRules.prompt(prompt)
        require(clean.length<=850) {"Perkemas A.I. menerima prompt maksimum 850 aksara."}
        val req=Request.Builder().url(BackendRoutes.configuredOrigin + BackendRoutes.STUDIO_ENHANCE)
            .post(JSONObject().put("prompt",clean).toString().toRequestBody("application/json".toMediaType()))
            .header("Accept","application/json").build()
        client.newCall(req).awaitBoundedText(64_000).let { response ->
            val json=JSONObject(response.text)
            if(!response.isSuccessful)throw IOException(json.optString("error","A.I. enhancement failed."))
            val enhanced=json.optString("prompt")
            require(enhanced.length in 4..1200) {"The A.I. draft is invalid."}
            enhanced
        }
    }
    suspend fun save(context:Context,bitmap:Bitmap,prefix:String="aksara-studio-"):String = withContext(Dispatchers.IO) {
        val name=prefix+System.currentTimeMillis()+".png"
        val values=ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,name)
            put(MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/AKSARA")
            put(MediaStore.Images.Media.IS_PENDING,1)
        }
        val resolver=context.contentResolver
        val uri=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
            ?: throw IOException("Gallery file could not be created.")
        try{
            resolver.openOutputStream(uri)?.use{ out->
                if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out))throw IOException("Image could not be written.")
            } ?: throw IOException("Gallery storage is unavailable.")
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)>0) { "Gallery image could not be published." }
            name
        }catch(e:Exception){resolver.delete(uri,null,null);throw e}
    }
}
