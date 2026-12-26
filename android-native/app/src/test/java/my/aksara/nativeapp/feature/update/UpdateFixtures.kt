package my.aksara.nativeapp.feature.update

import my.aksara.nativeapp.core.storage.hex
import java.io.File
import java.security.MessageDigest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject

/** Invented releases for tests. Names, keys, hosts and bytes are fixtures; none of them was published. */
internal object UpdateFixtures {
    const val PACKAGE="fixture.package"
    const val NAME="Fixture Release"
    const val METADATA="fixture-metadata.json"
    const val APK="Fixture.apk"
    val key="aa".repeat(32)
    val otherKey="bb".repeat(32)
    val url="https://fixture.invalid/$APK".toHttpUrl()

    fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    fun metadata(code:Any=2,bytes:ByteArray=ByteArray(8),edit:JSONObject.()->Unit={}):JSONObject=JSONObject()
        .put("schema",1).put("product","Fixture").put("releaseName",NAME).put("applicationId",PACKAGE)
        .put("versionCode",code).put("versionName","fixture").put("certificateSha256",key)
        .put("apk",JSONObject().put("asset",APK).put("bytes",bytes.size).put("sha256",sha(bytes)))
        .put("abis",JSONArray(listOf("arm64-v8a"))).put("minSdk",31).put("notes",JSONArray(listOf("Fixture note"))).put("commit","0".repeat(40)).apply(edit)
    fun release(code:Any=2,bytes:ByteArray=ByteArray(8),url:HttpUrl=this.url)=UpdateMetadata.parse(metadata(code,bytes).toString(),url)
    fun signers(vararg lineage:String,current:Set<String> =setOf(lineage.last()))=PackageSigners(current,lineage.toSet())
    fun facts(code:Long,signers:PackageSigners=signers(key),name:String=PACKAGE)=PackageFacts(name,code,signers,31)

    fun listed(id:Int,base:String,bytes:ByteArray,draft:Boolean=false,prerelease:Boolean=false,name:String=NAME,vararg assets:String=arrayOf(METADATA,APK)):JSONObject=
        JSONObject().put("id",id).put("name",name).put("tag_name","fixture-$id").put("draft",draft).put("prerelease",prerelease)
            .put("assets",JSONArray(assets.map{JSONObject().put("name",it).put("state","uploaded").put("size",if(it==APK)bytes.size else 1).put("browser_download_url","$base/$id/$it")}))
}

internal class FixtureDevice(@Volatile var installed:PackageFacts=UpdateFixtures.facts(1),@Volatile var candidate:PackageFacts?=UpdateFixtures.facts(2)):UpdateDevice {
    override val sdk=34
    override val abis=listOf("arm64-v8a")
    @Volatile var permitted=true
    @Volatile var tamper=false
    val written=java.io.ByteArrayOutputStream()
    @Volatile var committed=0
    @Volatile var abandoned=0
    override fun installed()=installed
    override fun inspect(apk:File)=candidate
    override fun mayInstall()=permitted
    /** The sessions Android still holds. */
    val held=java.util.concurrent.CopyOnWriteArrayList<Int>()
    /** Called while the engine asks, as a broadcast can arrive at that moment. */
    @Volatile var asked:()->Unit={}
    override fun waiting(session:Int):Boolean{asked();return session in held}
    /** For each installation, whether Android was told to ask. */
    val asks=java.util.concurrent.CopyOnWriteArrayList<Boolean>()
    override fun install(apk:File,release:UpdateRelease,ask:Boolean,check:()->Unit,handing:(Int)->Unit){
        if(tamper)apk.writeBytes(ByteArray(release.bytes.toInt()){1})
        written.reset()
        apk.inputStream().use{copyVerified(it,release,check){buffer,count->written.write(buffer,0,count)}}
        (committed+1).let{held+=it;handing(it)}
        asks+=ask;committed++
    }
    override fun abandon(){abandoned++;held.clear()}
}
