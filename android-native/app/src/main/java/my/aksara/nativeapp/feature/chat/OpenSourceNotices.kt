package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.SharedHttp
import okhttp3.Request
import org.json.JSONObject
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.dashboard.openInBrowser
import my.aksara.nativeapp.feature.today.TodayCommit
import my.aksara.nativeapp.feature.today.TodayRepository
import my.aksara.nativeapp.feature.today.TodayShariahReference

private fun checked(locale:Locale)=TodayShariahReference.checkedOn.format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale))
@Composable private fun DataReference.description()=uiLabel(descriptionEn.replace("{checked}",checked(Locale.ENGLISH)),
    descriptionMs.replace("{checked}",checked(Locale.forLanguageTag("ms-MY"))))
@Composable private fun rememberInventory():OpenSourceInventory? {
    val context=LocalContext.current.applicationContext
    return produceState<OpenSourceInventory?>(null){value=OpenSourceInventory.load(context)}.value
}
private const val AKSARA_SOURCE="https://github.com/AksaraAgenticAI/MigrationAksaraCode"

/** The author of Aksara, as the owner asked to be credited. */
private const val AKSARA_AUTHOR="Shaiful Ridhwan"

/** Licence, warranty and source notices that the GPL and AGPL require an interactive application to show. */
@Composable internal fun OpenSourceNotices(){
    val context=LocalContext.current
    fun open(url:String)=runCatching{openInBrowser(context,url)}
    val inventory=rememberInventory()
    var reading by remember{mutableStateOf<String?>(null)}
    val text by produceState("",reading){
        value=reading?.let{file->withContext(Dispatchers.IO){context.assets.open("licenses/$file").bufferedReader().use{it.readText()}}}.orEmpty()
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        AksaraText(uiLabel("Aksara is free software under the GNU AGPL 3.0. You may use, study, change and share it under that licence. It comes with no warranty.",
            "Aksara ialah perisian bebas di bawah GNU AGPL 3.0. Anda boleh menggunakan, mengkaji, mengubah dan berkongsi mengikut lesen itu. Tiada jaminan diberikan."),size=12f,line=18f)
        AksaraButton(uiLabel("Aksara source code","Kod sumber Aksara"),{open(AKSARA_SOURCE)},Modifier.fillMaxWidth(),height=38.dp)
        for(app in inventory?.apps.orEmpty()){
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
        for(reference in inventory?.references.orEmpty())Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Column(Modifier.weight(1f)){
                AksaraText(reference.name,size=13f,line=18f,weight=600)
                AksaraText(reference.description(),size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
            }
            AksaraButton(uiLabel("Source","Sumber"),{open(reference.source)},height=36.dp)
        }
        AksaraText(uiLabel("IP locations: DB-IP. Every other component has its card in the Journal.",
            "Lokasi IP: DB-IP. Setiap komponen lain ada kadnya dalam Journal."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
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
internal fun journalExpectedSpdx(license:String):Set<String> {
    val family=license.removeSuffix("-only").removeSuffix("-or-later")
    return if(family.contains("GPL-"))setOf(family,"$family-only","$family-or-later") else setOf(license)
}

/** A refresh verifies licence and repository URL only; it never rewrites attribution. */
internal fun journalVerified(app:OpenSourceComponent,htmlUrl:String?,spdx:String?):Boolean {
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
        // The applications built from a pinned source. Every other licence was read when its component was added.
        val applications=OpenSourceInventory.load(context).apps
        val file=File(context.filesDir,"open-source-journal-cache.json")
        val cache=runCatching{JSONObject(file.readText())}.getOrElse{JSONObject()}
        // Rate-limit respect: honour a stored cooldown and a minimum manual interval.
        val now=System.currentTimeMillis()
        if(now<cache.optLong("rateLimitedUntil",0L))return@withContext false
        // Asked again within the minute: what was found then still holds.
        if(now-cache.optLong("lastAttemptAt",0L)<60_000L)return@withContext !cache.optBoolean("failed")
        val next=JSONObject()
        for(app in applications)cache.optJSONObject(app.name)?.let{next.put(app.name,it)}
        next.put("lastAttemptAt",now)
        val client=SharedHttp.base.newBuilder()
            .connectTimeout(10,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS)
            .callTimeout(15,TimeUnit.SECONDS).build()
        for(app in applications){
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
                    meta.put("lastAttemptAt",now).put("failed",true)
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

/** What the last change on GitHub says, and whether this app already contains it. */
internal class LatestChange(val text:String,val status:Pair<String,String>,val url:String)
internal fun latestChange(commit:TodayCommit,installed:String):LatestChange {
    val pull=commit.pullRequest
    return LatestChange(if(pull==null)commit.message.lineSequence().first() else "PR #${pull.number}"+pull.title.let{if(it.isBlank())"" else " · $it"},when{
        installed.equals(commit.sha,ignoreCase=true)->"Installed" to "Dipasang"
        commit.releaseApk=="Lulus"->"Released" to "Dikeluarkan"
        else->"Not released yet" to "Belum dikeluarkan"
    },commit.url.ifBlank{AKSARA_SOURCE})
}

/** What the Journal shows, kept while Core is open. */
internal class OpenSourceJournalState(private val page:android.content.Context,private val scope:CoroutineScope) {
    private val context=page.applicationContext
    var inventory by mutableStateOf<OpenSourceInventory?>(null);private set
    var latest by mutableStateOf<TodayCommit?>(null);private set
    var loaded by mutableStateOf(false);private set
    /** What the window of the Journal looks for, and where it was left. */
    var search by mutableStateOf("")
    val place=LazyListState()
    private var refreshing=false
    suspend fun read(){inventory=OpenSourceInventory.load(context)}
    suspend fun readLatest(force:Boolean=false){TodayRepository(context).github(force).value?.let{latest=it};loaded=true}
    fun refresh(){
        if(refreshing)return
        refreshing=true
        scope.launch{
            try{PageRefresh.run({readLatest(force=true);refreshOpenSourceJournal(context)})}
            finally{refreshing=false}
        }
    }
    fun open(url:String){runCatching{openInBrowser(page,url)}}
}
@Composable internal fun rememberOpenSourceJournal():OpenSourceJournalState {
    val page=LocalContext.current;val scope=rememberCoroutineScope()
    val journal=remember(page){OpenSourceJournalState(page,scope)}
    LaunchedEffect(journal){journal.read()}
    return journal
}

private fun groupTitle(group:String)=when(group){
    "apps"->"Integrated Apps" to "Aplikasi Diintegrasi";"models"->"AI Models" to "Model AI";"engines"->"Engines" to "Enjin"
    "design"->"Character, Fonts and Marks" to "Watak, Fon dan Tanda";else->"Linux Workstation" to "Stesen Kerja Linux"}
private fun groupStatus(group:String)=when(group){
    "apps"->"Integrated" to "Diintegrasi";"models"->"Model" to "Model";"engines"->"Engine" to "Enjin"
    "design"->"Design" to "Reka Bentuk";else->"Tool" to "Alat"}

/** Open Source Journal in Core, below E5-Small: one card with the latest change of Aksara, and a button for everything inside it.
 * Pressing the card opens that change on GitHub. */
@Composable internal fun OpenSourceJournalHome(journal:OpenSourceJournalState,onMore:()->Unit){
    LaunchedEffect(journal){if(journal.latest==null)journal.readLatest()}
    val change=journal.latest?.let{latestChange(it,BuildConfig.SOURCE_COMMIT_SHA)}
    AksaraGlassSurface(Modifier.fillMaxWidth().testTag("journal-latest-change").aksaraMotionClick(onClick={journal.open(change?.url?:AKSARA_SOURCE)}).semantics(mergeDescendants=true){},
        radius=20.dp,border=androidx.compose.ui.graphics.Color.Transparent,readable=true){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            AksaraText("Open Source Journal",Modifier.semantics{heading()},size=16f,line=20f,weight=600)
            JournalHead("Aksara",change?.let{uiLabel(it.status.first,it.status.second)}?:uiLabel("Latest on GitHub","Terkini di GitHub"))
            AksaraText(change?.text?:if(journal.loaded)uiLabel("The latest change could not be read.","Perubahan terkini tidak dapat dibaca.") else uiLabel("Loading the latest change…","Memuatkan perubahan terkini…"),
                size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
            AksaraText("$AKSARA_AUTHOR · AGPL-3.0",size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
            AksaraButton(uiLabel("View More","Lihat Lagi"),onMore,Modifier.fillMaxWidth().testTag("journal-more"),height=36.dp)
        }
    }
}

/** One card of the Journal. */
private class JournalEntry(val key:String,val name:String,val status:String,val description:String,val credit:String,val action:String,val onOpen:()->Unit)
private class JournalGroup(val key:String,val title:String,val entries:List<JournalEntry>)

/** Everything inside Aksara, in its groups. */
@Composable private fun journalGroups(journal:OpenSourceJournalState,inventory:OpenSourceInventory,onList:(OpenSourceList)->Unit):List<JournalGroup> =
    OpenSourceInventory.groups.map{group->
        val title=groupTitle(group);val status=groupStatus(group)
        JournalGroup(group,uiLabel(title.first,title.second),inventory.group(group).map{component->JournalEntry(
            key="component-"+component.name,
            name=component.name,
            status=uiLabel(status.first,status.second),
            description=uiLabel(component.descriptionEn,component.descriptionMs),
            credit=component.origin+" · "+component.license,
            action=if(journalRepository(component.source)!=null)"View Repo" else uiLabel("Source","Sumber"),
            onOpen={journal.open(component.source)})})
    }+JournalGroup("lists",uiLabel("Full Lists","Senarai Penuh"),OpenSourceList.entries.map{list->JournalEntry(
        key="list-"+list.file,
        name=uiLabel(list.en,list.ms),
        status=uiLabel("List","Senarai"),
        description=uiLabel(list.aboutEn,list.aboutMs),
        credit=list.asOf(inventory),
        action=uiLabel("View List","Lihat Senarai"),
        onOpen={onList(list)})})+
    // External data is credited without suggesting that it is an integrated open-source work.
    JournalGroup("references",uiLabel("Data Sources","Sumber Data"),inventory.references.map{reference->JournalEntry(
        key="reference-"+reference.name,
        name=reference.name,
        status=uiLabel("Reference","Rujukan"),
        description=reference.description(),
        credit=reference.origin,
        action=uiLabel("Source","Sumber"),
        onOpen={journal.open(reference.source)})})

/** The groups and the cards of the Journal that [search] finds. Each card is an item of its own, so only what is seen is drawn. */
@Composable internal fun OpenSourceJournalCards(journal:OpenSourceJournalState,search:String,onLicences:()->Unit,onList:(OpenSourceList)->Unit,modifier:Modifier=Modifier){
    val groups=journal.inventory?.let{journalGroups(journal,it,onList)}.orEmpty()
    val asked=search.trim()
    val notices=JournalEntry(
        key="licences",
        name=uiLabel("Licences & Notices","Lesen & Notis"),
        status="AGPL-3.0",
        description=uiLabel("The full licence texts, no warranty, and the source code of Aksara.","Teks penuh lesen, tiada jaminan, dan kod sumber Aksara."),
        credit=AKSARA_AUTHOR,
        action=uiLabel("Read","Baca"),
        onOpen=onLicences)
    fun JournalEntry.found()=asked.isEmpty()||listOf(name,status,description,credit).any{it.contains(asked,true)}
    val shown=groups.map{it to it.entries.filter{entry->entry.found()}}.filter{it.second.isNotEmpty()}
    LazyColumn(modifier.testTag("journal"),state=journal.place,contentPadding=PaddingValues(4.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        for((group,entries) in shown){
            item(key="heading-"+group.key,contentType="heading"){AksaraText(group.title,Modifier.padding(top=6.dp).semantics{heading()},size=18f,weight=650)}
            items(entries,key={it.key},contentType={"card"}){JournalCard(it)}
        }
        // Always the last card, also before the inventory has been read: the GPL and AGPL want these notices within reach.
        if(notices.found())item(key=notices.key,contentType="card"){JournalCard(notices)}
        else if(shown.isEmpty())item(key="nothing"){AksaraText(uiLabel("Nothing found.","Tiada dijumpai."),size=11f,line=15f,color=AksaraUnifiedGlass.secondary)}
    }
}

/** The whole Journal in a window of its own. What was searched and where it was left stay while a list is open. */
@Composable internal fun OpenSourceJournalPage(journal:OpenSourceJournalState,onClose:()->Unit,onLicences:()->Unit,onList:(OpenSourceList)->Unit)=
    AksaraGlassModal(onClose=onClose,preferredHeight=640.dp,imeAware=true){
        Column(Modifier.fillMaxSize().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(10.dp)){
            AksaraDialogHeader("Open Source Journal",onBack=onClose)
            AksaraGlobalSearchField(journal.search,{journal.search=it},contentDescription=uiLabel("Search","Cari"))
            OpenSourceJournalCards(journal,journal.search,onLicences,onList,Modifier.weight(1f).fillMaxWidth())
        }
    }

/** The notices on a page of their own, over the Journal. */
@Composable internal fun OpenSourceNoticesPage(onClose:()->Unit)=AksaraGlassModal(onClose=onClose,preferredHeight=640.dp){
    Column(Modifier.fillMaxSize().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(10.dp)){
        AksaraDialogHeader(uiLabel("Licences & Notices","Lesen & Notis"),onBack=onClose)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("open-source-notices").padding(4.dp)){OpenSourceNotices()}
    }
}

/** A list either comes from this very build, or from the last release whose packages were examined. */
@Composable private fun OpenSourceList.asOf(inventory:OpenSourceInventory):String {
    fun day(locale:Locale)=inventory.examined.format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale))
    return if(ofThisBuild)uiLabel("From this build","Daripada build ini") else uiLabel("Release of "+day(Locale.ENGLISH),"Keluaran "+day(Locale.forLanguageTag("ms-MY")))
}

/** One full list with a search of its own. */
@Composable internal fun OpenSourceListPage(list:OpenSourceList,onClose:()->Unit){
    val context=LocalContext.current.applicationContext
    val entries by produceState<List<OpenSourceEntry>?>(null,list){value=OpenSourceInventory.entries(context,list)}
    var search by remember(list){mutableStateOf("")}
    val found=remember(entries,search){entries?.filter{search.isBlank()||it.name.contains(search.trim(),true)||it.detail.contains(search.trim(),true)}}
    AksaraGlassModal(onClose=onClose,preferredHeight=640.dp,imeAware=true){
        Column(Modifier.fillMaxSize().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(10.dp)){
            AksaraDialogHeader(uiLabel(list.en,list.ms),onBack=onClose)
            AksaraGlobalSearchField(search,{search=it},contentDescription=uiLabel("Search name or licence","Cari nama atau lesen"))
            if(found.isNullOrEmpty())AksaraText(if(found==null)uiLabel("Loading…","Memuatkan…") else uiLabel("Nothing found.","Tiada dijumpai."),Modifier.padding(horizontal=4.dp),size=11f,line=15f,color=AksaraUnifiedGlass.secondary)
            AksaraFixedLazyPages(Modifier.weight(1f).fillMaxWidth().testTag("open-source-list"),contentPadding=PaddingValues(horizontal=4.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                items(found.orEmpty()){entry->
                    Column(Modifier.fillMaxWidth()){
                        AksaraText(entry.name,size=13f,line=18f,weight=600)
                        if(entry.detail.isNotBlank())AksaraText(entry.detail,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                    }
                }
            }
        }
    }
}

@Composable private fun JournalCard(entry:JournalEntry)=JournalCard(entry.name,entry.status,entry.description,entry.credit,entry.action,entry.onOpen)

/** Editorial content is local and read-only; use the existing shared surface and control tokens. */
@Composable private fun JournalCard(
    name:String,status:String,description:String,credit:String,action:String,onOpen:()->Unit
){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=20.dp,border=androidx.compose.ui.graphics.Color.Transparent,readable=true){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            JournalHead(name,status)
            AksaraText(description,size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                AksaraText(credit,Modifier.weight(1f),size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                AksaraButton(action,onOpen,Modifier.width(104.dp),height=36.dp)
            }
        }
    }
}

/** Match ProviderRow's inline typography; keep the long reference name readable. */
@Composable private fun JournalHead(name:String,status:String)=
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraText(name,Modifier.weight(1f,fill=false).alignByBaseline(),size=15f,line=20f,weight=600)
        AksaraText(status,Modifier.alignByBaseline(),size=12f,line=17f,weight=AksaraTypeRole.STATUS.weight,
            color=uiTextColor(AksaraUnifiedGlass.primary).copy(alpha=.7f))
    }
