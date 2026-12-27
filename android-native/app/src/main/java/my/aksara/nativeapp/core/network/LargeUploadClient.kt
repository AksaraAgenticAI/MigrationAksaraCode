package my.aksara.nativeapp.core.network

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.platform.Attachment
import my.aksara.nativeapp.core.platform.UploadCandidate
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Gemini Files resumable upload. The Netlify broker holds the API key and
 * returns a short-lived capability URL; file bytes NEVER go through Netlify.
 */
class LargeUploadClient(
    private val origin:String=BackendRoutes.configuredOrigin,
    private val client:OkHttpClient=my.aksara.nativeapp.core.network.SharedHttp.builder()
        .connectTimeout(25,TimeUnit.SECONDS)
        .readTimeout(5,TimeUnit.MINUTES)
        .writeTimeout(5,TimeUnit.MINUTES)
        .callTimeout(6,TimeUnit.MINUTES)
        .addInterceptor(InstallationToken.interceptor)
        .build()
) {
    // No redirect or automatic retry on a POST carrying an upload capability.
    private val transport=client.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build()
    private suspend fun broker(payload:JSONObject):JSONObject {
        val request=Request.Builder().url(origin+BackendRoutes.LARGE_UPLOAD)
            .header("Origin",origin)
            .header("Cache-Control","no-store")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val response=transport.newCall(request).awaitBoundedText(256_000)
        val body=runCatching{JSONObject(response.text)}.getOrDefault(JSONObject())
        if(!response.isSuccessful)throw IOException("Upload backend HTTP ${response.code}")
        return body
    }

    suspend fun upload(
        context:Context, uri:Uri, file:UploadCandidate,
        onProgress:(Int)->Unit={}
    ):Attachment=withContext(Dispatchers.IO) {
        require(uri.scheme=="content"&&file.sizeBytes>0){"Upload attachment is invalid."}
        val start=broker(JSONObject().put("action","start")
            .put("name",file.name).put("mimeType",file.mimeType)
            .put("sizeBytes",file.sizeBytes))
        val uploadUrl=start.getString("uploadUrl")
        val parsed=URI(uploadUrl)
        require(parsed.scheme=="https"&&parsed.host=="generativelanguage.googleapis.com"&&
            parsed.userInfo==null&&parsed.fragment==null&&(parsed.port==-1||parsed.port==443)){"Google upload URL is invalid."}
        val ticket=start.getString("ticket")
        val contextJob=currentCoroutineContext()
        val body=object:RequestBody(){
            override fun contentType()=file.mimeType.toMediaType()
            override fun contentLength():Long=file.sizeBytes
            override fun writeTo(sink:BufferedSink) {
                val stream=context.contentResolver.openInputStream(uri)
                    ?:throw IOException("Attachment could not be read again.")
                stream.use { input ->
                    val buffer=ByteArray(256*1024)
                    var uploaded=0L
                    var reported=-1
                    while(true) {
                        contextJob.ensureActive()
                        val n=input.read(buffer)
                        if(n<0)break
                        if(n==0)continue
                        uploaded+=n
                        if(uploaded>file.sizeBytes)throw IOException(appText("The attachment changed while it was uploading.","Saiz lampiran berubah semasa upload."))
                        sink.write(buffer,0,n)
                        val percent=(uploaded*100L/file.sizeBytes).toInt()
                        if(percent!=reported){reported=percent;onProgress(percent)}
                    }
                    if(uploaded!=file.sizeBytes)throw IOException("Attachment is incomplete. Choose it again.")
                }
            }
        }
        val uploadRequest=Request.Builder().url(uploadUrl).post(body)
            .header("X-Goog-Upload-Offset","0")
            .header("X-Goog-Upload-Command","upload, finalize")
            .header("Cache-Control","no-store").build()
        val response=transport.newCall(uploadRequest).awaitBoundedText(256_000)
        val json=runCatching{JSONObject(response.text)}.getOrDefault(JSONObject())
        if(!response.isSuccessful)throw IOException(
            "Gemini did not accept the file (HTTP ${response.code}). Check it before trying again.")
        val uploaded=json.optJSONObject("file")
            ?:throw IOException("Gemini returned no file metadata after the upload.")
        val fileName=uploaded.optString("name")
        require(Regex("^files/[A-Za-z0-9_-]{8,180}$").matches(fileName)){
            "Gemini did not return a valid file name."
        }
        var received=false
        try{
            repeat(35){ attempt ->
                currentCoroutineContext().ensureActive()
                val result=broker(JSONObject().put("action","verify")
                    .put("ticket",ticket).put("name",fileName))
                when(result.optString("status")){
                    "ready"->return@withContext Attachment(
                        name=file.name,receipt=result.getString("receipt"),sizeBytes=file.sizeBytes).also{received=true}
                    "processing"-> {
                        onProgress(100)
                        delay(if(attempt<10)1500 else 2500)
                    }
                    else->throw IOException("Gemini processing status is unknown.")
                }
            }
            throw IOException("Gemini is still processing the attachment. Try a shorter file or upload it again.")
        }finally{
            // Without its receipt nothing on this phone can name the file again, so it is removed now.
            if(!received)withContext(NonCancellable){withTimeoutOrNull(20_000){
                runCatching{broker(JSONObject().put("action","delete").put("ticket",ticket).put("name",fileName))}}}
        }
    }

    suspend fun delete(receipt:String)=withContext(Dispatchers.IO){
        try{broker(JSONObject().put("action","delete").put("receipt",receipt))}
        catch(e:CancellationException){throw e}catch(_:Exception){}
        Unit
    }
}
