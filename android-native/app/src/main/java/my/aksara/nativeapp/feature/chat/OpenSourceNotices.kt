package my.aksara.nativeapp.feature.chat

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.SharedHttp
import okhttp3.Request
import org.json.JSONObject
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.today.TodayShariahReference

internal data class OpenSourceApplication(val name:String,val origin:String,val license:String,val source:String,val descriptionEn:String,val descriptionMs:String)

/** The applications inside Aksara and the exact source each was built from. */
internal val OpenSourceApplications=listOf(
    OpenSourceApplication("Mochy","Mochy Music contributors","GPL-3.0","https://github.com/realidkroo/mochy-music/tree/2f5b168ebb3bd595570271712cf32a6af675c806","Music playback and library management.","Mainkan muzik dan urus pustaka."),
    OpenSourceApplication("Stream","NewPipe contributors","GPL-3.0-or-later","https://github.com/TeamNewPipe/NewPipe/tree/da0f329abcd316aa57122bc96034376ab0a8926f","Stream media using the NewPipe integration.","Strim media melalui integrasi NewPipe."),
    OpenSourceApplication("Editor","Concat contributors","AGPL-3.0-or-later","https://github.com/jub0t/concat/tree/08b59d72020972f5a4b31b2aa9c2ca268c5fdb25","Media editing using the Concat integration.","Sunting media melalui integrasi Concat."),
    OpenSourceApplication("Warden","Warden contributors","GPL-3.0","https://github.com/sammyZi/warden/tree/cbdff3c7eb98589beb33b0b34bfa16508bc18ac4","Inspect installed applications and their trackers.","Semak aplikasi terpasang dan penjejaknya."),
    OpenSourceApplication("Browser","Lightning Browser contributors","MPL-2.0","https://github.com/anthonycr/Lightning-Browser/tree/48b027b6c16a5faff5890925b3dbb7b270b45eb4","Browse the web using the Lightning Browser integration.","Layari web melalui integrasi Lightning Browser."),
    OpenSourceApplication("Ordinary Puzzles","Matteo Mazzarolo","MIT","https://github.com/mmazzarolo/ordinary-puzzles-app/tree/d6bc2441cadadfd7f4a477d8ce4bee1fb7fdcf6a","A number logic game, rewritten for Aksara, with its generated puzzles.","Permainan logik nombor, ditulis semula untuk Aksara, dengan puzzle janaannya."),
)
private fun checked(locale:Locale)=TodayShariahReference.checkedOn.format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale))

/** Whose data the Crypto page shows. Prices and status are information, never advice. */
private val DataSources=listOf(
    Triple("CoinGecko","Crypto prices: Powered by CoinGecko API. Not investment advice." to "Harga kripto: Powered by CoinGecko API. Bukan nasihat pelaburan.","https://www.coingecko.com/"),
    Triple("Securities Commission Malaysia","Shariah status, checked ${checked(Locale.ENGLISH)}. It covers trading through registered exchanges." to
        "Status Syariah, disemak ${checked(Locale.forLanguageTag("ms-MY"))}. Ia meliputi dagangan melalui bursa berdaftar.",TodayShariahReference.sourceUrl),
)
private const val AKSARA_SOURCE="https://github.com/AksaraAgenticAI/MigrationAksaraCode"

/** Licence, warranty and source notices that the GPL and AGPL require an interactive application to show. */
@Composable internal fun OpenSourceNotices(){
    val context=LocalContext.current
    fun open(url:String)=runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,url.toUri()))}
    var reading by remember{mutableStateOf<String?>(null)}
    val text by produceState("",reading){
        value=reading?.let{file->withContext(Dispatchers.IO){context.assets.open("licenses/$file").bufferedReader().use{it.readText()}}}.orEmpty()
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        AksaraText(uiLabel("Aksara is free software under the GNU AGPL 3.0. You may use, study, change and share it under that licence. It comes with no warranty.",
            "Aksara ialah perisian bebas di bawah GNU AGPL 3.0. Anda boleh menggunakan, mengkaji, mengubah dan berkongsi mengikut lesen itu. Tiada jaminan diberikan."),size=12f,line=18f)
        AksaraButton(uiLabel("Aksara source code","Kod sumber Aksara"),{open(AKSARA_SOURCE)},Modifier.fillMaxWidth(),height=38.dp)
        for(app in OpenSourceApplications){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Column(Modifier.weight(1f)){
                    AksaraText(app.name,size=13f,line=18f,weight=600)
                    AksaraText(app.origin+" · "+app.license,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                }
                AksaraButton("View Repo",{open(app.source)},height=36.dp)
            }
        }
        AksaraText(uiLabel("Stream, Editor and Browser are modified versions of NewPipe, Concat and Lightning Browser. They are not made or endorsed by those projects.",
            "Stream, Editor dan Browser ialah versi NewPipe, Concat dan Lightning Browser yang diubah suai. Ia bukan buatan atau disahkan oleh projek tersebut."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
        for((name,credit,link) in DataSources)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Column(Modifier.weight(1f)){
                AksaraText(name,size=13f,line=18f,weight=600)
                AksaraText(uiLabel(credit.first,credit.second),size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
            }
            AksaraButton(uiLabel("Source","Sumber"),{open(link)},height=36.dp)
        }
        AksaraText(uiLabel("Weather: Open-Meteo. IP locations: DB-IP.",
            "Cuaca: Open-Meteo. Lokasi IP: DB-IP."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
        for((label,file) in listOf("GNU AGPL 3.0" to "AGPL-3.0.txt","GNU GPL 3.0" to "GPL-3.0.txt","Mozilla Public License 2.0" to "MPL-2.0.txt",uiLabel("Other components","Komponen lain") to "THIRD-PARTY-LICENSES.txt")){
            AksaraButton(label,{reading=if(reading==file)null else file},Modifier.fillMaxWidth(),height=36.dp)
            // One text node per paragraph group keeps a long licence scrollable without a single huge layout.
            if(reading==file)text.chunked(4000).forEach{AksaraText(it,size=10f,line=14f,color=AksaraUnifiedGlass.secondary)}
        }
    }
}

/** Repository identity pinned in a Journal source URL, or null for non-repository sources. */
internal fun journalRepository(source:String):Pair<String,String>? =
    Regex("^https://github\\.com/([^/]+)/([^/]+)(?:/.*)?$").matchEntire(source.trim())
        ?.let{it.groupValues[1] to it.groupValues[2]}

/** SPDX identifiers GitHub may report for the licence stated in the Journal.
 * GitHub reports the licence family (for example GPL-3.0 for an or-later
 * repository), so verification is at family level, not only/or-later level. */
internal fun journalExpectedSpdx(license:String):Set<String> = when(license){
    "GPL-3.0"->setOf("GPL-3.0","GPL-3.0-only","GPL-3.0-or-later")
    "GPL-3.0-or-later"->setOf("GPL-3.0","GPL-3.0-only","GPL-3.0-or-later")
    "AGPL-3.0-or-later"->setOf("AGPL-3.0","AGPL-3.0-only","AGPL-3.0-or-later")
    "MPL-2.0"->setOf("MPL-2.0")
    else->setOf(license)
}

/** A refresh verifies licence and repository URL only; it never rewrites attribution. */
internal fun journalVerified(app:OpenSourceApplication,htmlUrl:String?,spdx:String?):Boolean {
    val repo=journalRepository(app.source)?:return false
    return htmlUrl?.trimEnd('/')=="https://github.com/${repo.first}/${repo.second}" &&
        spdx!=null && spdx in journalExpectedSpdx(app.license)
}

/**
 * Manual Journal refresh (owner decision 2027-01-01): unauthenticated GitHub
 * repository checks for licence + URL only — no stars, forks or statistics.
 * Conditional ETag requests, sequential, no retry on rate limit; the cached
 * attribution stays exactly as shown unless every check succeeds.
 */
internal suspend fun refreshOpenSourceJournal(context:android.content.Context):Boolean =
    withContext(Dispatchers.IO){
        val file=File(context.filesDir,"open-source-journal-cache.json")
        val cache=runCatching{JSONObject(file.readText())}.getOrElse{JSONObject()}
        // Rate-limit respect: honour a stored cooldown and a minimum manual interval.
        val now=System.currentTimeMillis()
        if(now<cache.optLong("rateLimitedUntil",0L))return@withContext false
        if(now-cache.optLong("lastAttemptAt",0L)<60_000L)return@withContext false
        val next=JSONObject()
        for(app in OpenSourceApplications)cache.optJSONObject(app.name)?.let{next.put(app.name,it)}
        next.put("lastAttemptAt",now)
        val client=SharedHttp.base.newBuilder()
            .connectTimeout(10,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS)
            .callTimeout(15,TimeUnit.SECONDS).build()
        for(app in OpenSourceApplications){
            currentCoroutineContext().ensureActive()
            val repo=journalRepository(app.source)?:return@withContext false
            val etag=cache.optJSONObject(app.name)?.optString("etag")?.takeIf{it.isNotBlank()}
            val request=Request.Builder()
                .url("https://api.github.com/repos/${repo.first}/${repo.second}")
                .header("Accept","application/vnd.github+json")
                .header("User-Agent","Aksara")
                .apply{if(etag!=null)header("If-None-Match",etag)}
                .build()
            val call=client.newCall(request)
            val ok=try{
                journalResponse(call){response->
                    when(response.code){
                        304->etag!=null
                        200->{
                            val body=JSONObject(response.body?.string().orEmpty())
                            val htmlUrl=body.optString("html_url").takeIf{it.isNotBlank()}
                            val spdx=body.optJSONObject("license")?.optString("spdx_id")?.takeIf{it.isNotBlank()}
                            if(!journalVerified(app,htmlUrl,spdx))false else {
                                next.put(app.name,JSONObject()
                                    .apply{response.header("ETag")?.let{put("etag",it)}}
                                    .put("htmlUrl",htmlUrl).put("license",spdx)
                                    .put("verifiedAt",System.currentTimeMillis()))
                                true
                            }
                        }
                        403,429->{
                            val retryAfter=response.header("Retry-After")?.toLongOrNull()
                            val reset=response.header("X-RateLimit-Reset")?.toLongOrNull()?.times(1000L)
                            val until=minOf(now+3_600_000L,maxOf(now+60_000L,
                                retryAfter?.let{now+it*1000L}?:reset?:now+60_000L))
                            next.put("rateLimitedUntil",until)
                            false
                        }
                        else->false
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){false}
            currentCoroutineContext().ensureActive()
            if(!ok){
                // Persist only the attempt/cooldown metadata; attribution cache is untouched.
                runCatching{
                    val meta=JSONObject(cache.toString())
                    meta.put("lastAttemptAt",now)
                    if(next.has("rateLimitedUntil"))meta.put("rateLimitedUntil",next.optLong("rateLimitedUntil"))
                    val tmp=File(context.filesDir,"open-source-journal-cache.json."+System.nanoTime()+".new")
                    tmp.writeText(meta.toString());check(tmp.renameTo(file))
                }
                return@withContext false
            }
        }
        runCatching{
            val tmp=File(context.filesDir,"open-source-journal-cache.json."+System.nanoTime()+".new")
            tmp.writeText(next.toString())
            check(tmp.renameTo(file))
            true
        }.getOrDefault(false)
    }

/** Cancellation belongs to the suspended continuation and cancels the OkHttp call. */
private suspend fun <T> journalResponse(call:Call,read:(Response)->T):T =
    suspendCancellableCoroutine{continuation->
        continuation.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){continuation.resumeWith(Result.failure(e))}
            override fun onResponse(call:Call,response:Response){
                continuation.resumeWith(runCatching{response.use(read)})
            }
        })
    }

/** Open Source Journal: attribution for retained applications, in Core below E5-Small. */
@Composable internal fun OpenSourceJournal(){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var refreshing by remember{mutableStateOf(false)}
    fun open(url:String)=runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,url.toUri()))}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            AksaraText("Open Source Journal",Modifier.weight(1f),size=18f,weight=650)
            WorkspaceHeaderIcon("refresh",uiLabel("Refresh","Muat Semula"),{
                if(!refreshing){
                    refreshing=true
                    scope.launch{
                        try{PageRefresh.run({refreshOpenSourceJournal(context)})}
                        finally{refreshing=false}
                    }
                }
            })
        }
        for(app in OpenSourceApplications){
            JournalCard(
                name=app.name,
                status=uiLabel("Integrated","Diintegrasi"),
                description=uiLabel(app.descriptionEn,app.descriptionMs),
                credit=app.origin+" · "+app.license,
                action="View Repo",
                onOpen={open(app.source)}
            )
        }
        // External data is credited without suggesting that it is an integrated open-source app.
        for((name,description,link) in DataSources){
            JournalCard(
                name=name,
                status=uiLabel("Reference","Rujukan"),
                description=uiLabel(description.first,description.second),
                credit=if(name=="CoinGecko")uiLabel("Market data API","API data pasaran") else uiLabel("Official Shariah reference","Rujukan rasmi Syariah"),
                action=uiLabel("Source","Sumber"),
                onOpen={open(link)}
            )
        }
    }
}

/** Editorial content is local and read-only; use the existing shared surface and control tokens. */
@Composable private fun JournalCard(
    name:String,status:String,description:String,credit:String,action:String,onOpen:()->Unit
){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=20.dp,border=androidx.compose.ui.graphics.Color.Transparent,readable=true){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            // Match ProviderRow's inline typography; keep the long reference name readable.
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                AksaraText(name,Modifier.weight(1f,fill=false).alignByBaseline(),size=15f,line=20f,weight=600)
                AksaraText(status,Modifier.alignByBaseline(),size=12f,line=17f,weight=AksaraTypeRole.STATUS.weight,
                    color=uiTextColor(AksaraUnifiedGlass.primary).copy(alpha=.7f))
            }
            AksaraText(description,size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                AksaraText(credit,Modifier.weight(1f),size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                AksaraButton(action,onOpen,Modifier.width(104.dp),height=36.dp)
            }
        }
    }
}
