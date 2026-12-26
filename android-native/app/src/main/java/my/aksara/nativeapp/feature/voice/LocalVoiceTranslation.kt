package my.aksara.nativeapp.feature.voice

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** One pinned file of a Mozilla translation model, described after decompression. */
internal data class TranslationPackFile(val pair:String,val role:String,val bytes:Long,val sha:String,val path:String) {
    val name get()=path.substringAfterLast('/').removeSuffix(".gz")
}

/** Pure manifest parser: every download is pinned by path, size and SHA-256 before any network use. */
internal object TranslationPackManifest {
    const val ORIGIN="https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/"
    fun parse(text:String):Map<String,List<TranslationPackFile>> {
        val rows=text.lineSequence().filter{it.isNotBlank()}.map{line->
            val f=line.split('\t')
            require(f.size==5)
            TranslationPackFile(f[0],f[1],f[2].toLong(),f[3],f[4])
        }.toList()
        require(rows.all{
            it.pair.matches(Regex("[a-z]{2}-[a-z]{2}"))&&it.role in setOf("model","shortlist","vocab")&&
                it.bytes in 1..128L*1024*1024&&it.sha.matches(Regex("[0-9a-f]{64}"))&&
                it.path.matches(Regex("models/[A-Za-z0-9._/-]+\\.gz"))&&".." !in it.path
        })
        return rows.groupBy{it.pair}.also{pairs->
            require(pairs.values.all{files->files.count{it.role=="model"}==1&&files.count{it.role=="shortlist"}==1&&
                files.count{it.role=="vocab"} in 1..2&&files.map{it.name}.distinct().size==files.size})
        }
    }
}

/**
 * Offline translation with Mozilla's open Bergamot models. Malay ships in the APK; other languages
 * are user-requested downloads. English is the pivot, exactly as the published model pairs are trained.
 */
internal object LocalVoiceTranslation {
    val languages=linkedMapOf("ms" to "Malay","en" to "English","ar" to "Arabic","zh" to "Chinese","ja" to "Japanese","ko" to "Korean","ta" to "Tamil","id" to "Indonesian","fr" to "French","de" to "German")
    private const val ROOT="translation-packs-v1"
    private val modelLock=Mutex()
    private val http by lazy{my.aksara.nativeapp.core.network.SharedHttp.builder().followRedirects(false).connectTimeout(20,TimeUnit.SECONDS).readTimeout(60,TimeUnit.SECONDS).build()}
    @Volatile private var manifest:Map<String,List<TranslationPackFile>>?=null
    private fun packs(context:Context)=manifest?:TranslationPackManifest.parse(
        context.assets.open("translation-packs/packs.tsv").bufferedReader().use{it.readText()}).also{manifest=it}
    private fun pairs(code:String):List<String>{require(code in languages&&code!="en"&&code!="ms");return listOf("$code-en","en-$code")}
    private fun dir(context:Context,code:String)=File(File(context.noBackupFilesDir,ROOT),code)
    /** Renamed into place only after every file passed its pinned digest. */
    private fun ready(context:Context,code:String)=dir(context,code).let{root->
        pairs(code).all{pair->packs(context).getValue(pair).all{File(root,"$pair/${it.name}").length()==it.bytes}}
    }
    suspend fun installed(context:Context):Set<String> = withContext(Dispatchers.IO){
        (languages.keys-setOf("en","ms")).filter{ready(context,it)}.toSet()
    }
    fun downloadMegabytes(context:Context,code:String):Int=(pairs(code).sumOf{pair->packs(context).getValue(pair).sumOf{it.bytes}}/1_000_000).toInt()

    suspend fun download(context:Context,code:String)=modelLock.withLock{withContext(Dispatchers.IO){
        if(ready(context,code))return@withContext
        val files=pairs(code).flatMap{packs(context).getValue(it)}
        val base=File(context.noBackupFilesDir,ROOT)
        check(base.isDirectory||base.mkdirs())
        // Only one operation holds modelLock, so any staging folder here belongs to an interrupted download.
        base.listFiles{f->f.name.startsWith("staging-")}.orEmpty().forEach{it.deleteRecursively()}
        check(base.usableSpace>files.sumOf{it.bytes}+64L*1024*1024){"Not enough storage for this language pack"}
        val staging=Files.createTempDirectory(base.toPath(),"staging-").toFile()
        try{
            for(file in files){
                val dest=File(staging,"${file.pair}/${file.name}")
                check(dest.parentFile!!.isDirectory||dest.parentFile!!.mkdirs())
                val call=http.newCall(Request.Builder().url(TranslationPackManifest.ORIGIN+file.path).build())
                val digest=MessageDigest.getInstance("SHA-256")
                var total=0L
                call.execute().use{response->
                    check(response.isSuccessful){"Language pack download failed (HTTP ${response.code})"}
                    GZIPInputStream(checkNotNull(response.body).byteStream()).use{input->
                        dest.outputStream().use{output->
                            val buffer=ByteArray(65536)
                            while(true){
                                ensureActive()
                                val n=input.read(buffer)
                                if(n<0)break
                                total+=n
                                check(total<=file.bytes){"Language pack size mismatch"}
                                digest.update(buffer,0,n)
                                output.write(buffer,0,n)
                            }
                        }
                    }
                }
                check(total==file.bytes&&digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==file.sha){"Language pack checksum mismatch"}
            }
            val target=dir(context,code)
            BergamotRuntime.release()
            target.deleteRecursively()
            Files.move(staging.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
        }finally{staging.deleteRecursively()}
        Unit
    }}
    suspend fun remove(context:Context,code:String)=modelLock.withLock{withContext(Dispatchers.IO){
        pairs(code)
        BergamotRuntime.release()
        check(dir(context,code).deleteRecursively())
    }}
    fun isMalayPackaged(context:Context)=BundledMalayTranslation.isPackaged(context)
    suspend fun prepareMalay(context:Context){BundledMalayTranslation.prepare(context)}
    fun requiredDownloads(source:String,target:String)=setOf(source,target)-setOf("en","ms")

    suspend fun translate(context:Context,text:String,source:String,target:String,onDownloading:()->Unit):String=modelLock.withLock{
        require(source in languages&&target in languages&&source!=target)
        require(text.isNotBlank())
        // The global model owner provisions missing packs before capture; never download implicitly here.
        check(requiredDownloads(source,target).all{ready(context,it)}){"Download language packs in Voice Models"}
        if("ms" !in setOf(source,target))onDownloading()
        val english=if(source=="en")text else hop(context,text,source,"en")
        if(target=="en")english else hop(context,english,"en",target)
    }
    private suspend fun hop(context:Context,text:String,source:String,target:String):String {
        if(source=="ms"||target=="ms")return BundledMalayTranslation.translate(context,text,source,target)
        val pair="$source-$target"
        val root=File(dir(context,if(source=="en")target else source),pair)
        val files=packs(context).getValue(pair)
        return withContext(Dispatchers.IO){
            BergamotRuntime.translate(context,source,target,text,File(root,files.first{it.role=="model"}.name),
                files.filter{it.role=="vocab"}.map{File(root,it.name)},File(root,files.first{it.role=="shortlist"}.name))
        }
    }
}
