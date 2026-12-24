package my.aksara.nativeapp.feature.update

import my.aksara.nativeapp.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** contracts/aksara-release.json, compiled into the app. No screen repeats these names. */
internal object ReleaseIdentity {
    val wordmark get()=BuildConfig.RELEASE_PRODUCT.uppercase(java.util.Locale.ROOT)
    val name get()=BuildConfig.RELEASE_NAME
    /** The release workflow's run number, or null for a build made elsewhere. */
    val build:Long? get()=BuildConfig.BUILD_RUN_NUMBER.toLongOrNull()
}

internal enum class UpdateProblem {
    NETWORK,RATE_LIMITED,SERVER,UNSAFE_SOURCE,MALFORMED,MISSING_ASSET,INCOMPATIBLE,STORAGE,
    DAMAGED,WRONG_PACKAGE,WRONG_CERTIFICATE,VERSION_MISMATCH,NOT_NEWER,INSTALL_BLOCKED,INSTALL_FAILED
}
internal class UpdateException(val problem:UpdateProblem,val retryAtMillis:Long?=null,cause:Throwable?=null):Exception(problem.name,cause)

/** One official release as described by its metadata asset. [url] is where GitHub serves the APK. */
internal data class UpdateRelease(
    val name:String,val versionCode:Long,val versionName:String,val applicationId:String,
    val asset:String,val bytes:Long,val sha256:String,val certificateSha256:String,
    val abis:List<String>,val minSdk:Int,val notes:List<String>,val commit:String,
    val url:HttpUrl,
    /** The metadata exactly as published, so an interrupted download can be continued after a restart. */
    val metadata:String
){
    /** The same number as [ReleaseIdentity.build], read back from versionCode = 10000 + run x 100 + attempt. */
    val build:Long? get()=((versionCode-10_000)/100).takeIf{it>0}
}

/** A stable GitHub release: its assets by name. */
internal data class ListedRelease(val id:Long,val assets:Map<String,ListedAsset>)
internal data class ListedAsset(val url:HttpUrl,val bytes:Long,val sha256:String?)

internal object UpdateMetadata {
    const val SCHEMA=1
    private val hash=Regex("[a-f0-9]{64}")

    fun parse(text:String,url:HttpUrl):UpdateRelease = try{
        val root=JSONObject(text)
        fun invalid(field:String):Nothing=throw JSONException("Invalid $field")
        fun JSONObject.string(key:String,limit:Int=120):String =
            (get(key) as? String)?.takeIf{it.isNotBlank()&&it.length<=limit&&it.none(Char::isISOControl)}?:invalid(key)
        // optLong would accept "12", 1.5 and true.
        fun JSONObject.whole(key:String,range:LongRange):Long =
            when(val value=get(key)){is Int->value.toLong();is Long->value;else->invalid(key)}.takeIf{it in range}?:invalid(key)
        fun JSONObject.strings(key:String,limit:Int):List<String> = (get(key) as? JSONArray?:invalid(key)).let{array->
            List(array.length()){array.get(it) as? String?:invalid(key)}.onEach{if(it.isBlank()||it.length>limit||it.any(Char::isISOControl))invalid(key)}
        }
        if(root.whole("schema",1L..Int.MAX_VALUE)!=SCHEMA.toLong())invalid("schema")
        val apk=root.getJSONObject("apk")
        UpdateRelease(
            name=root.string("releaseName",40),versionCode=root.whole("versionCode",1L..Int.MAX_VALUE),versionName=root.string("versionName"),
            applicationId=root.string("applicationId"),asset=apk.string("asset"),bytes=apk.whole("bytes",1L..2L*1024*1024*1024),
            sha256=apk.string("sha256").also{if(!hash.matches(it))invalid("sha256")},
            certificateSha256=root.string("certificateSha256").also{if(!hash.matches(it))invalid("certificateSha256")},
            abis=root.strings("abis",20).ifEmpty{invalid("abis")},minSdk=root.whole("minSdk",1L..1000L).toInt(),
            notes=root.strings("notes",200).also{if(it.size>12)invalid("notes")},
            commit=root.string("commit").also{if(!Regex("[a-f0-9]{40}").matches(it))invalid("commit")},url=url,metadata=text)
    }catch(e:JSONException){throw UpdateException(UpdateProblem.MALFORMED,cause=e)}

    /** Published, stable releases only. An unreadable list is an error, never "no release". */
    fun stable(list:JSONArray):List<ListedRelease> = try{
        List(list.length()){list.getJSONObject(it)}.filter{!it.getBoolean("draft")&&!it.getBoolean("prerelease")}.map{release->
            val assets=release.getJSONArray("assets")
            ListedRelease(release.getLong("id"),List(assets.length()){assets.getJSONObject(it)}.filter{it.optString("state","uploaded")=="uploaded"}.mapNotNull{asset->
                asset.getString("browser_download_url").toHttpUrlOrNull()?.let{url->
                    asset.getString("name") to ListedAsset(url,asset.getLong("size"),(asset.opt("digest") as? String)?.removePrefix("sha256:")?.takeIf(hash::matches))
                }
            }.toMap())
        }
    }catch(e:JSONException){throw UpdateException(UpdateProblem.MALFORMED,cause=e)}

    /** What GitHub serves must be what the metadata describes. */
    fun bind(text:String,listed:ListedRelease,applicationId:String):UpdateRelease {
        val asset=runCatching{JSONObject(text).getJSONObject("apk").getString("asset")}.getOrElse{throw UpdateException(UpdateProblem.MALFORMED,cause=it)}
        val file=listed.assets[asset]?:throw UpdateException(UpdateProblem.MISSING_ASSET)
        val release=parse(text,file.url)
        if(release.applicationId!=applicationId||release.bytes!=file.bytes||file.sha256!=null&&file.sha256!=release.sha256)throw UpdateException(UpdateProblem.MALFORMED)
        return release
    }

    fun fits(release:UpdateRelease,sdk:Int,abis:List<String>)=sdk>=release.minSdk&&release.abis.any{it in abis}

    /**
     * The release to offer or compare with, by version code only: names, titles and tags are never read for order.
     * [results] is newest first. A broken older release is ignored; a broken newest one is reported unless another
     * release is an update, because "up to date" could then be untrue.
     */
    fun choose(results:List<Result<UpdateRelease>>,installed:Long,sdk:Int,abis:List<String>):UpdateRelease? {
        if(results.isEmpty())return null
        val readable=results.mapNotNull{it.getOrNull()}
        val best=readable.filter{fits(it,sdk,abis)}.maxByOrNull{it.versionCode}
        if(best!=null&&best.versionCode>installed)return best
        results.first().exceptionOrNull()?.let{throw it}
        if(best==null||readable.any{it.versionCode>installed})throw UpdateException(UpdateProblem.INCOMPATIBLE)
        return best
    }
}

/** Signing certificates by SHA-256. [lineage] includes the current one and every key Android proved it was rotated from. */
internal data class PackageSigners(val current:Set<String>,val lineage:Set<String>)
internal data class PackageFacts(val packageName:String,val versionCode:Long,val signers:PackageSigners,val minSdk:Int=1,val debuggable:Boolean=false)

internal object UpdateTrust {
    fun official(signers:PackageSigners,certificate:String)=signers.current.size==1&&certificate in signers.lineage

    /** An installation Android can replace with the official APK: the public package, signed by the official key. */
    fun updatable(installed:PackageFacts,applicationId:String,certificate:String)=
        installed.packageName==applicationId&&official(installed.signers,certificate)

    /** Every reason to refuse an APK whose bytes already match the metadata. A checksum alone proves nothing about its author. */
    fun rejection(apk:PackageFacts?,release:UpdateRelease,installed:PackageFacts,certificate:String,sdk:Int):UpdateProblem? = when{
        apk==null->UpdateProblem.DAMAGED
        apk.packageName!=release.applicationId||apk.packageName!=installed.packageName->UpdateProblem.WRONG_PACKAGE
        !official(apk.signers,certificate)||release.certificateSha256 !in apk.signers.lineage||
            !official(installed.signers,certificate)||!apk.signers.lineage.containsAll(installed.signers.current)->UpdateProblem.WRONG_CERTIFICATE
        apk.debuggable->UpdateProblem.WRONG_PACKAGE
        apk.versionCode!=release.versionCode->UpdateProblem.VERSION_MISMATCH
        apk.versionCode<=installed.versionCode->UpdateProblem.NOT_NEWER
        apk.minSdk>sdk->UpdateProblem.INCOMPATIBLE
        else->null
    }
}

/** A line that starts with "Fixed:" belongs under Fix. The metadata keeps one list, which installed copies already read. */
internal fun releaseNoteSections(notes:List<String>):List<Pair<String,List<String>>>{
    val (fixes,news)=notes.partition{it.startsWith(FIXED,ignoreCase=true)}
    return buildList{
        if(news.isNotEmpty()||fixes.isEmpty())add("What's New" to news)
        if(fixes.isNotEmpty())add("Fix" to fixes.map{it.drop(FIXED.length).trim()})
    }
}
private const val FIXED="Fixed:"
