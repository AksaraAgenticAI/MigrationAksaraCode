package my.aksara.nativeapp.feature.update

import my.aksara.nativeapp.core.storage.hex
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.SharedHttp
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The one downloaded APK and what it belongs to. A file is only ever a candidate: it is verified before each install. */
internal class UpdateFiles(private val directory:File,/** The version code of this very process. */ val running:Long) {
    val apk=File(directory,"update.apk")
    private val record=File(directory,"update.json")
    val downloaded get()=apk.length()
    val free:Long get()=(directory.takeIf{it.isDirectory}?:directory.parentFile?:directory).usableSpace

    /** What the version in use was published with. It outlives its download, so What's New can be read again. */
    private val own=File(directory,"current.json")
    val current:UpdateRelease? get()=read(own)?.takeIf{it.versionCode==running}
    fun keepCurrent(release:UpdateRelease){if(release.versionCode==running)write(own,release,null)}

    fun pending():UpdateRelease? =read(record)
    private fun read(file:File):UpdateRelease? = runCatching{
        val saved=JSONObject(file.readText())
        UpdateMetadata.parse(saved.getString("metadata"),saved.getString("url").toHttpUrl())
    }.getOrNull()
    val etag:String? get()=runCatching{JSONObject(record.readText()).getString("etag")}.getOrNull()

    /** Keeps a partial file only for exactly this APK. */
    fun prepare(release:UpdateRelease){
        val saved=pending()
        if(saved==null||saved.sha256!=release.sha256||saved.versionCode!=release.versionCode||apk.length()>release.bytes)clear()
    }
    fun remember(release:UpdateRelease,etag:String?)=write(record,release,etag)
    private fun write(file:File,release:UpdateRelease,etag:String?){
        if(!directory.isDirectory&&!directory.mkdirs())throw UpdateException(UpdateProblem.STORAGE)
        val next=File(directory,file.name+".new")
        try{
            next.writeText(JSONObject().put("metadata",release.metadata).put("url",release.url.toString()).put("etag",etag).toString())
            if(!next.renameTo(file))throw IOException("Record not saved")
        }catch(e:IOException){throw UpdateException(UpdateProblem.STORAGE,cause=e)}
    }
    /** The install session that Android was given and has not answered. It outlives this process, as Android's question does. */
    private val handed=File(directory,"install-session")
    var session:Int?
        get()=runCatching{handed.readText().substringBefore(' ').trim().toInt()}.getOrNull()
        set(value){if(value==null)handed.delete() else handed.writeText(value.toString())}
    /** Whether Android has put its question about this [session]. Without one, nobody can have pressed Cancel. */
    val asked get()=runCatching{handed.readText().endsWith(ASKED)}.getOrDefault(false)
    fun questioned(){session?.let{handed.writeText("$it$ASKED")}}
    private companion object{const val ASKED=" asked"}
    /** Removes the download. A record that describes the version now running becomes its own. */
    fun clear(){
        if(pending()?.versionCode==running)record.renameTo(own)
        directory.listFiles()?.forEach{if(it!=own)it.delete()}
    }
}

/** Reads the official releases and downloads one APK. Redirects are followed by hand so that every hop is checked. */
internal class UpdateTransport(
    base:OkHttpClient=SharedHttp.base,
    private val api:HttpUrl="https://api.github.com/repos/${BuildConfig.RELEASE_REPOSITORY}/releases".toHttpUrl(),
    private val metadataAsset:String=BuildConfig.RELEASE_METADATA_ASSET,
    private val applicationId:String=BuildConfig.RELEASE_APPLICATION_ID,
    private val allowed:(HttpUrl)->Boolean=::officialHost,
    private val now:()->Long=System::currentTimeMillis
) {
    private val client=base.newBuilder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(20,TimeUnit.SECONDS).readTimeout(60,TimeUnit.SECONDS).build()

    /** Null when GitHub has no stable release. [installed] decides only which broken releases matter. */
    suspend fun latest(installed:Long,sdk:Int,abis:List<String>):UpdateRelease? {
        // GitHub's own "latest" skips drafts and prereleases, and answers 404 when nothing else exists.
        val newest=api("latest"){if(it.code==404)null else JSONArray().put(JSONObject(it.text(API_LIMIT)))}?:return null
        val recent=api(null){JSONArray(it.text(API_LIMIT))}
        // The list is not in order of time: one day's releases are sorted by tag. The latest goes first, or the limit cuts it off.
        val releases=(UpdateMetadata.stable(newest)+UpdateMetadata.stable(recent)).distinctBy{it.id}
        val results=releases.take(MAX_RELEASES).map{listed->
            try{
                val asset=listed.assets[metadataAsset]?:throw UpdateException(UpdateProblem.MISSING_ASSET)
                Result.success(UpdateMetadata.bind(exchange(asset.url){it.succeed();it.text(METADATA_LIMIT)},listed,applicationId))
            }catch(e:UpdateException){
                if(e.problem!=UpdateProblem.MALFORMED&&e.problem!=UpdateProblem.MISSING_ASSET)throw e
                Result.failure(e)
            }
        }
        return UpdateMetadata.choose(results,installed,sdk,abis)
    }

    private suspend fun <T> api(path:String?,read:(Response)->T):T {
        val url=if(path==null)api.newBuilder().addQueryParameter("per_page","30").build() else api.newBuilder().addPathSegment(path).build()
        return exchange(url,mapOf("Accept" to "application/vnd.github+json","X-GitHub-Api-Version" to "2022-11-28")){
            if(path==null||it.code!=404)it.succeed()
            try{read(it)}catch(e:JSONException){throw UpdateException(UpdateProblem.MALFORMED,cause=e)}
        }
    }

    /** Continues the partial file when the server proves it still serves the same bytes; otherwise starts again. */
    suspend fun download(release:UpdateRelease,files:UpdateFiles,progress:(Long)->Unit) {
        files.prepare(release)
        repeat(2){
            val etag=files.etag
            if(files.downloaded>0&&files.downloaded<release.bytes&&etag==null)files.apk.delete()
            val offset=files.downloaded
            if(offset==release.bytes)return
            val headers=mutableMapOf("Accept-Encoding" to "identity")
            if(offset>0){headers["Range"]="bytes=$offset-";headers["If-Range"]=etag!!}
            val job=currentCoroutineContext().job
            val done=exchange(release.url,headers){response->
                val tag=response.header("ETag")?.takeUnless{it.startsWith("W/")}
                // Asset storage can ignore If-Range, so a partial answer must carry the same ETag as well.
                if(response.code==416||response.code==206&&(offset==0L||tag!=etag||!validRange(response.header("Content-Range"),offset,release.bytes))){
                    files.apk.delete();return@exchange false
                }
                response.succeed()
                val start=if(response.code==206)offset else 0L
                val length=response.body.contentLength()
                if(length>=0&&length!=release.bytes-start)throw UpdateException(UpdateProblem.DAMAGED)
                // An old partial must never be paired with a new ETag.
                if(start==0L)files.apk.delete()
                files.remember(release,tag)
                append(response.body.byteStream(),files.apk,start,release.bytes,{job.ensureActive()},progress)
                true
            }
            if(done){
                if(files.downloaded!=release.bytes)throw UpdateException(UpdateProblem.NETWORK)
                return
            }
        }
        throw UpdateException(UpdateProblem.SERVER)
    }

    private fun append(input:InputStream,file:File,start:Long,expected:Long,check:()->Unit,progress:(Long)->Unit){
        var received=start
        val output=try{FileOutputStream(file,start>0)}catch(e:IOException){throw UpdateException(UpdateProblem.STORAGE,cause=e)}
        output.use{
            val buffer=ByteArray(64*1024)
            while(true){
                check()
                val count=input.read(buffer)
                if(count<0)break
                if(received+count>expected)throw UpdateException(UpdateProblem.DAMAGED)
                try{output.write(buffer,0,count)}catch(e:IOException){throw UpdateException(UpdateProblem.STORAGE,cause=e)}
                received+=count
                progress(received)
            }
        }
    }

    /** One GET. Cancelling the caller closes the connection at once. */
    private suspend fun <T> exchange(url:HttpUrl,headers:Map<String,String> =emptyMap(),read:(Response)->T):T {
        var next=url
        repeat(MAX_HOPS){
            if(!allowed(next))throw UpdateException(UpdateProblem.UNSAFE_SOURCE)
            val target=next
            val call=client.newCall(Request.Builder().url(target).header("User-Agent","Aksara").apply{headers.forEach{(name,value)->header(name,value)}}.build())
            var redirect:HttpUrl?=null
            val answer:Result<T>? =suspendCancellableCoroutine{continuation->
                continuation.invokeOnCancellation{call.cancel()}
                continuation.resumeWith(Result.success(try{
                    call.execute().use{response->
                        if(response.code in REDIRECTS){
                            redirect=response.header("Location")?.let(target::resolve)?:throw UpdateException(UpdateProblem.UNSAFE_SOURCE)
                            null
                        }else Result.success(read(response))
                    }
                }catch(e:IOException){Result.failure(UpdateException(UpdateProblem.NETWORK,cause=e))}
                catch(e:Exception){Result.failure(e)}))
            }
            currentCoroutineContext().ensureActive()
            if(answer!=null)return answer.getOrThrow()
            next=redirect!!
        }
        throw UpdateException(UpdateProblem.UNSAFE_SOURCE)
    }

    private fun Response.succeed(){
        if(isSuccessful)return
        throw UpdateException(if(rateLimited(code,header("X-RateLimit-Remaining"),header("Retry-After")))UpdateProblem.RATE_LIMITED else UpdateProblem.SERVER,
            retryAt(header("Retry-After"),header("X-RateLimit-Remaining"),header("X-RateLimit-Reset"),now()))
    }
    private fun Response.text(limit:Long):String {
        val source=body.source()
        if(source.request(limit+1))throw UpdateException(UpdateProblem.MALFORMED)
        return source.readUtf8()
    }

    companion object {
        private const val MAX_HOPS=5
        private const val MAX_RELEASES=5
        private const val API_LIMIT=8L*1024*1024
        private const val METADATA_LIMIT=64L*1024
        private val REDIRECTS=setOf(301,302,303,307,308)
        private val HOSTS=setOf("api.github.com","github.com","objects.githubusercontent.com","release-assets.githubusercontent.com")

        fun officialHost(url:HttpUrl)=url.isHttps&&url.port==443&&url.host in HOSTS&&url.username.isEmpty()&&url.password.isEmpty()
        fun validRange(header:String?,offset:Long,size:Long)=header=="bytes $offset-${size-1}/$size"
        fun rateLimited(code:Int,remaining:String?,retryAfter:String?)=code==429||code==403&&(remaining=="0"||retryAfter!=null)
        fun retryAt(retryAfter:String?,remaining:String?,reset:String?,now:Long):Long? =
            retryAfter?.toLongOrNull()?.takeIf{it in 0..86_400}?.let{now+it*1000}
                ?:reset?.toLongOrNull()?.takeIf{remaining=="0"&&it in 1..32_503_680_000L}?.let{it*1000}
    }
}

/** Copies exactly the bytes it hashes. The copy is trusted only when this returns; anything else throws. */
internal fun copyVerified(input:InputStream,release:UpdateRelease,check:()->Unit,write:(ByteArray,Int)->Unit={_,_->}){
    val digest=MessageDigest.getInstance("SHA-256")
    val buffer=ByteArray(256*1024)
    var total=0L
    while(true){
        check()
        val count=input.read(buffer)
        if(count<0)break
        total+=count
        if(total>release.bytes)throw UpdateException(UpdateProblem.DAMAGED)
        digest.update(buffer,0,count)
        write(buffer,count)
    }
    if(total!=release.bytes||digest.digest().hex()!=release.sha256)throw UpdateException(UpdateProblem.DAMAGED)
}
