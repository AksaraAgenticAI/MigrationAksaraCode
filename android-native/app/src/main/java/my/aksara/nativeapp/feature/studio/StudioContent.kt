package my.aksara.nativeapp.feature.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.BackendNetworkErrors
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Native client for the same published Studio contract, with no provider tokens in the APK. */
internal object StudioGateway {
    private val client = OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(80,TimeUnit.SECONDS).callTimeout(85,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    private val endpoint get() = BackendRoutes.configuredOrigin + BackendRoutes.STUDIO_IMAGE
    data class Result(val bitmap:Bitmap,val model:String,val elapsed:Long,val width:Int,val height:Int)
    data class HordeEdit(val mode:String,val image:String,val mask:String?=null)
    suspend fun generate(prompt:String,model:String,style:String,quality:String,ratio:String,seed:Long?=null,edit:HordeEdit?=null,allowAnonymousFallback:Boolean=false):Result = withContext(Dispatchers.IO) {
        require(prompt.trim().length in 4..1200) {"Prompt mesti 4 hingga 1200 aksara."}
        require(model in setOf("schnell","klein","ovh","horde")) {"Model tidak disokong."}
        require(style in setOf("none","antara","sastera","langit","falsafah","cinta","futuristik","realistic","illustration","minimal","fantasy")) {"Preset tidak disokong."}
        require(quality in setOf("fast","balanced","detail")) {"Kualiti tidak disokong."}
        require(ratio in setOf("1:1","4:5","9:16","16:9","3:2")) {"Nisbah tidak disokong."}
        StudioRules.cloud(model,ratio,quality,seed)
        val body=JSONObject().put("prompt",prompt.trim()).put("model",model)
            .put("style",style).put("quality",if(model=="horde")"balanced" else quality).put("ratio",ratio).apply { if(seed!=null) put("seed",seed) }
        if(allowAnonymousFallback&&model!="horde"&&edit==null&&seed==null&&BackendRoutes.configuredOrigin==BackendRoutes.nativeGatewayOrigin)body.put("anonymousFallback",true)
        if(edit!=null){require(model=="horde"&&edit.mode in setOf("img2img","inpainting")&&edit.image.length in 1..600000&&((edit.mode=="inpainting"&&edit.mask!=null&&edit.mask.length in 1..600000)||(edit.mode=="img2img"&&edit.mask==null))){"Edit Horde tidak sah."};body.put("hordeEdit",JSONObject().put("mode",edit.mode).put("image",edit.image).apply{edit.mask?.let{put("mask",it)}})}
        val origin=if(edit!=null)BackendRoutes.nativeGatewayOrigin else BackendRoutes.configuredOrigin
        val route=origin+BackendRoutes.STUDIO_IMAGE
        val request=Request.Builder().url(route).post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("Accept","application/json").header("Origin",origin).build()
        val started=android.os.SystemClock.elapsedRealtime()
        var response=try{client.newCall(request).awaitBoundedText(7_000_000)}catch(e:IOException){throw BackendNetworkErrors.translate(e,origin)}
        if(response.code==202&&JSONObject(response.text).optString("queueProvider")=="kavel"){
            val ticket=JSONObject(response.text).optString("ticket")
            require(ticket.startsWith("kavel.")&&ticket.length<=160){"Tiket Studio tidak sah."}
            val poll=Request.Builder().url(route)
                .post(JSONObject().put("studioAction","status").put("ticket",ticket).toString().toRequestBody("application/json".toMediaType()))
                .header("Accept","application/json").header("Origin",origin).build()
            while(response.code==202&&android.os.SystemClock.elapsedRealtime()-started<360000){
                kotlinx.coroutines.delay(10000)
                response=client.newCall(poll).awaitBoundedText(7_000_000)
            }
            if(response.code==202)throw IOException("Queue Kavel belum siap. Cubaan dihentikan; pembatalan upstream tidak tersedia.")
        }
        if(model=="horde"&&response.code==202){
            val ticket=JSONObject(response.text).optString("ticket")
            require(ticket.isNotBlank()&&ticket.length<=160){"Tiket queue Horde tidak sah."}
            fun action(name:String)=Request.Builder().url(route)
                .post(JSONObject().put("hordeAction",name).put("ticket",ticket).toString().toRequestBody("application/json".toMediaType()))
                .header("Accept","application/json").header("Origin",origin).build()
            var completed=false
            try{
                while(response.code==202&&android.os.SystemClock.elapsedRealtime()-started<240000){
                    kotlinx.coroutines.delay(5000)
                    response=client.newCall(action("status")).awaitBoundedText(7_000_000)
                }
                if(response.code==202)throw IOException("Queue AI Horde belum siap selepas 4 minit. Cuba lagi kemudian.")
                completed=response.isSuccessful
            }finally{
                if(!completed)kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO){
                    runCatching{client.newCall(action("cancel")).awaitBoundedText(64000)}
                }
            }
        }
        run {
            val raw=response.text.takeIf{it.isNotBlank()}
                ?: throw IOException("Respons Studio kosong atau terlalu besar.")
            val json=try{JSONObject(raw)}catch(_:Exception){throw IOException("Studio memulangkan respons yang tidak sah (HTTP "+response.code+").")}
            if(!response.isSuccessful||!json.optBoolean("ok"))
                throw IOException(json.optString("error","Studio gagal (HTTP "+response.code+")."))
            val encoded=json.optString("image")
            require(encoded.isNotBlank()&&encoded.length<=6_500_000) {"Data imej tidak sah."}
            val bytes=Base64.decode(encoded,Base64.DEFAULT)
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
            require(bounds.outWidth in 256..1920&&bounds.outHeight in 256..1920) {"Dimensi imej tidak sah."}
            // Preserve full ARGB fidelity; never perform density scaling on generated pixels.
            val decode=BitmapFactory.Options().apply {
                inPreferredConfig=Bitmap.Config.ARGB_8888
                inScaled=false
                inMutable=false
            }
            val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size,decode)
                ?: throw IOException("Imej Studio tidak dapat dibaca.")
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
        if(!response.isSuccessful||!json.optBoolean("ok"))throw IOException(json.optString("error","Audio gagal (HTTP "+response.code+")."))
        val encoded=json.optString("audio")
        require(json.optString("mime")=="audio/wav"&&encoded.length in 1..4_700_000){"Audio tidak sah."}
        val bytes=Base64.decode(encoded,Base64.DEFAULT)
        require(bytes.size in 44..3_500_000&&String(bytes,0,4,Charsets.US_ASCII)=="RIFF"&&String(bytes,8,4,Charsets.US_ASCII)=="WAVE"){"WAV tidak sah."}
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
            if(!response.isSuccessful)throw IOException(json.optString("error","Perkemas A.I. gagal."))
            val enhanced=json.optString("prompt")
            require(enhanced.length in 4..1200) {"Draf A.I. tidak sah."}
            enhanced
        }
    }
    suspend fun save(context:Context,bitmap:Bitmap):String = withContext(Dispatchers.IO) {
        val name="aksara-studio-"+System.currentTimeMillis()+".png"
        val values=ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,name)
            put(MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/AKSARA")
            put(MediaStore.Images.Media.IS_PENDING,1)
        }
        val resolver=context.contentResolver
        val uri=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
            ?: throw IOException("Gagal mencipta fail galeri.")
        try{
            resolver.openOutputStream(uri)?.use{ out->
                if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out))throw IOException("Gagal menulis imej.")
            } ?: throw IOException("Storan galeri tidak tersedia.")
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)>0) { "Gagal menerbitkan imej galeri." }
            name
        }catch(e:Exception){resolver.delete(uri,null,null);throw e}
    }
}

@Composable internal fun LegacyStudioContent() {
    val context=androidx.compose.ui.platform.LocalContext.current
    val scope=rememberCoroutineScope()
    var prompt by rememberSaveable{mutableStateOf("")}
    var model by rememberSaveable{mutableStateOf("klein")}
    var style by rememberSaveable{mutableStateOf("antara")}
    var quality by rememberSaveable{mutableStateOf("balanced")}
    var ratio by rememberSaveable{mutableStateOf("1:1")}
    var result by remember{mutableStateOf<StudioGateway.Result?>(null)}
    var message by remember{mutableStateOf("Hasil imej akan muncul di sini.")}
    var job by remember{mutableStateOf<Job?>(null)}
    DisposableEffect(Unit){onDispose{job?.cancel()}}
    Spacer(Modifier.height(15.dp))
    AksaraText("Studio Antara · Cloud",size=14f,weight=650)
    AksaraText("FLUX melalui pelayan Studio yang sama dengan web. Kuota dan ketersediaan penyedia masih terpakai.",size=11f,color=AksaraColors.muted)
    Spacer(Modifier.height(10.dp))
    AksaraGlassSurface(Modifier.fillMaxWidth().height(116.dp),radius=16.dp) {
        BasicTextField(prompt,{if(it.length<=1200)prompt=it},Modifier.fillMaxSize().padding(12.dp),
            textStyle=AksaraTypography.style(13f,19f),cursorBrush=SolidColor(AksaraColors.gold),
            decorationBox={inner->Box {if(prompt.isBlank())AksaraText("Apa yang kau nak lihat?",size=13f,color=AksaraColors.muted);inner()}})
    }
    Spacer(Modifier.height(8.dp))
    AksaraText("Model",size=11f,color=AksaraColors.muted)
    val modelOptions=listOf("klein" to "Klein","schnell" to "Schnell","ovh" to "OVH Beta","horde" to "Horde")
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(modelOptions.map{it.second},modelOptions.firstOrNull{it.first==model}?.second.orEmpty()){choice->
        model=modelOptions.first{it.second==choice}.first;if(model!="klein")ratio="1:1"
    }
    Spacer(Modifier.height(8.dp))
    AksaraText("Nisbah",size=11f,color=AksaraColors.muted)
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(listOf("1:1","4:5","9:16","16:9","3:2"),ratio,optionEnabled={model=="klein"||it=="1:1"}){ratio=it}
    Spacer(Modifier.height(8.dp))
    AksaraText("Preset visual",size=11f,color=AksaraColors.muted)
    val styleOptions=listOf("none" to "Ikut prompt","antara" to "Cahaya/Gelap","sastera" to "Sastera","langit" to "Langit",
        "falsafah" to "Falsafah","cinta" to "Cinta","futuristik" to "Futuristik","realistic" to "Realistik",
        "illustration" to "Ilustrasi","minimal" to "Minimal","fantasy" to "Fantasi")
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(styleOptions.map{it.second},styleOptions.firstOrNull{it.first==style}?.second.orEmpty(),horizontalScroll=true){choice->style=styleOptions.first{it.second==choice}.first}
    Spacer(Modifier.height(8.dp))
    val qualityOptions=listOf("fast" to "Pantas","balanced" to "Seimbang","detail" to "Detail")
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(qualityOptions.map{it.second},qualityOptions.firstOrNull{it.first==quality}?.second.orEmpty()){choice->quality=qualityOptions.first{it.second==choice}.first}
    Spacer(Modifier.height(12.dp))
    AksaraButton(if(job?.isActive==true)"Menghasilkan…" else "Generate Image",{
        if(job?.isActive!=true){
            job=scope.launch {
                message="Menghubungi Studio…"
                try{result=StudioGateway.generate(prompt,model,style,quality,ratio,allowAnonymousFallback=true);message="Imej berjaya dijana."}
                catch(_:CancellationException){message="Penjanaan dihentikan."}
                catch(e:Exception){message=e.message?:"Penjanaan gagal."}
            }
        }
    },Modifier.fillMaxWidth(),enabled=job?.isActive!=true&&prompt.trim().length>=4)
    Spacer(Modifier.height(8.dp))
    if(job?.isActive==true) AksaraButton("Henti",{
        job?.cancel();message="Dihentikan. Kuota pelayan yang telah digunakan mungkin tidak dipulangkan."
    },Modifier.fillMaxWidth(),height=36.dp)
    AksaraText(message,size=11f,line=17f,color=AksaraColors.muted)
    result?.let{image->
        Spacer(Modifier.height(10.dp))
        Image(bitmap=image.bitmap.asImageBitmap(),contentDescription="Hasil sebenar Studio Antara",modifier=Modifier.fillMaxWidth().height(260.dp)
            .border(1.dp,AksaraColors.border,RoundedCornerShape(16.dp)),contentScale=ContentScale.Fit)
        AksaraText(image.model+" · "+image.width+"×"+image.height+" · "+image.elapsed+" ms",size=10f,color=AksaraColors.muted)
        AksaraButton("Simpan ke galeri",{
            scope.launch{
                try{message="Disimpan: "+StudioGateway.save(context,image.bitmap)}
                catch(e:Exception){message=e.message?:"Gagal menyimpan imej."}
            }
        },Modifier.fillMaxWidth(),height=40.dp)
    }
}
