package my.aksara.nativeapp.feature.chat

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import my.aksara.look.AksaraHome
import my.aksara.nativeapp.core.apps.AppWarmUp
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.ExploreReaders
import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.NativeActionSchema
import my.aksara.nativeapp.feature.dashboard.DashboardModule
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import my.aksara.nativeapp.feature.dashboard.dashboardModule
import my.aksara.nativeapp.feature.dashboard.moduleIntent
import my.aksara.nativeapp.feature.dashboard.moduleResolves
import my.aksara.nativeapp.feature.dashboard.openModule
import my.aksara.nativeapp.feature.writing.WritingDrafts

/**
 * The screen that can open an Explore app for a request. It exists only while Aksara is in front and unlocked, so nothing
 * comes up over another app later, and nothing is said to be open that could not be opened.
 */
internal object ExploreLaunch {
    private var screen:((DashboardModule,String)->Boolean)?=null
    /** Words that a page of Aksara's own takes over once, by route. */
    val words=mutableStateMapOf<String,String>()

    /** Serves requests until it is cancelled. Main thread. */
    suspend fun serve(open:(DashboardModule,String)->Boolean):Nothing {
        screen=open
        try{awaitCancellation()}finally{if(screen===open)screen=null}
    }
    suspend fun open(module:DashboardModule,words:String):Boolean=withContext(Dispatchers.Main.immediate){screen?.invoke(module,words)==true}

    /** Called by the screen itself. [onRoute] shows a page of Aksara's own. */
    fun start(context:Context,module:DashboardModule,given:String,onRoute:(String)->Unit):Boolean {
        val route=module.route
        if(route!=null){
            if(given.isNotEmpty())words[route]=given
            onRoute(route)
            return true
        }
        val intent=if(given.isEmpty())null else searchIntent(context,module,given)
        if(intent==null){openModule(context,module,onRoute);return true}
        return runCatching{context.startActivity(intent,AksaraHome.fade(context));AppWarmUp.opened(context,module.id)}.isSuccess
    }
    /** Each app's own entrance for a search or an address, the one its links and Android's assistant use. */
    private fun searchIntent(context:Context,module:DashboardModule,given:String):Intent?=when(module.id){
        "streaming"->moduleIntent(context,DashboardModules.STREAMING_ACTIVITY).putExtra("key_service_id",0)
            .putExtra("key_open_search",true).putExtra("key_search_string",given)
        "browser"->moduleIntent(context,DashboardModules.BROWSER_ACTIVITY).let{
            if("://" in given)it.setAction(Intent.ACTION_VIEW).setData(Uri.parse(given))
            else it.setAction(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY,given)
        }
        else->null
    }
}

/**
 * Opening an Explore app, and handing something new to one. Chat and Voice both go through here; the capability list says
 * what an app can do. Opening happens at once. A save is always shown first and made only after the owner approves it.
 */
internal object ExploreActions {
    private const val MODEL="native-explore-v1"
    private fun refused(text:String)=ChatEvent.Done(text,"aksara_local",emptyList(),model=MODEL,researchStatus="native_unavailable")
    private fun done(text:String,tool:String)=ChatEvent.Done(text,"aksara_local",emptyList(),model=MODEL,
        researchStatus="native_observation",toolsUsed=listOf(tool),evidenceLevel="native_observation")
    private fun target(context:Context,id:String)=dashboardModule(id)?.takeIf{it.route!=null||it.activity?.let{activity->moduleResolves(context,activity)}==true}
    /** Titles and search words are shown as plain words, never as Markdown. */
    private fun plain(text:String)=text.replace(Regex("""[\r\n*_`\[\]<>#]+""")," ").trim()

    /** [written]: what the owner wrote in this chat. Only an address that stands there is opened. */
    suspend fun open(context:Context,action:NativeActionDirective,written:List<String>,t:(String,String)->String):ChatEvent.Done {
        val id=action.args.optString("module")
        if(id !in ExploreReaders.opens)return refused(t("This app cannot be opened from a chat.","Aplikasi ini tidak boleh dibuka dari chat."))
        val module=target(context,id)?:return refused(t("This app is not in this version of Aksara.","Aplikasi ini tiada dalam versi Aksara ini."))
        val words=NativeActionSchema.openingWords(id,action.prompt.trim())
        if("://" in words&&!PublicSearchAction.written(words,written))
            return refused(t("Only a link written in this chat can be opened. Nothing was opened.","Hanya pautan yang ditulis dalam chat ini boleh dibuka. Tiada apa yang dibuka."))
        if(!ExploreLaunch.open(module,words))return refused(t("${module.primary} was not opened, because Aksara is not in front. Ask again from Aksara.",
            "${module.primary} tidak dibuka kerana Aksara tidak berada di depan. Minta semula dari dalam Aksara."))
        return done(when{
            words.isEmpty()->t("Opened ${module.primary}.","${module.primary} dibuka.")
            "://" in words->t("Opened the link in ${module.primary}.","Pautan dibuka dalam ${module.primary}.")
            else->t("Opened ${module.primary} with a search for “${plain(words)}”.","${module.primary} dibuka dengan carian “${plain(words)}”.")
        },"explore.open")
    }

    /** [previous]: the answer before this one, handed over word for word when the model names no text of its own. */
    suspend fun save(context:Context,action:NativeActionDirective,previous:String,t:(String,String)->String,
        approve:suspend (McpChatTools.Approval)->Boolean):ChatEvent.Done {
        val id=action.args.optString("module")
        val kind=ExploreReaders.capabilities[id]?.save.orEmpty()
        if(kind.isEmpty())return refused(t("This app cannot take anything from a chat.","Aplikasi ini tidak boleh menerima apa-apa dari chat."))
        val module=target(context,id)?:return refused(t("This app is not in this version of Aksara.","Aplikasi ini tiada dalam versi Aksara ini."))
        val title=action.args.optString("title")
        val text=if(kind=="project")"" else action.prompt.ifBlank{my.aksara.nativeapp.core.network.NativeActionFrame.stripControl(previous)}.trim()
        if(kind!="project"&&text.isEmpty())return refused(t("There is no text to save. Nothing was saved.","Tiada teks untuk disimpan. Tiada apa yang disimpan."))
        if(kind=="prompt"&&text.length !in 4..ExploreReaders.MAX_STUDIO)
            return refused(t("A Studio prompt has 4 to ${ExploreReaders.MAX_STUDIO} characters. Nothing was changed.","Prompt Studio mesti 4 hingga ${ExploreReaders.MAX_STUDIO} aksara. Tiada apa yang diubah."))
        val approved=approve(McpChatTools.Approval(UUID.randomUUID().toString(),module.primary,title,when(kind){
            "draft"->t("New draft","Draf baharu")
            "poem"->t("New poem of your own","Puisi baharu milik anda")
            "project"->t("New empty video project","Projek video kosong baharu")
            else->t("Replaces the prompt written in Studio. No image is made yet.","Menggantikan prompt yang ditulis dalam Studio. Imej belum dijana.")
        },text,save=true))
        if(!approved)return refused(t("Not approved. Nothing was saved.","Tidak diluluskan. Tiada apa yang disimpan."))
        val made=try{when(kind){
            "draft","poem"->{WritingDrafts.add(context.applicationContext,title,text,poem=kind=="poem");true}
            "project"->withContext(Dispatchers.IO){
                context.contentResolver.call(Uri.parse("content://"+context.packageName+".explore."+id),"create",title,null)?.getBoolean("made")==true
            }
            else->ExploreLaunch.open(module,text)
        }}catch(e:CancellationException){throw e}catch(_:Exception){false}
        if(!made)return refused(if(kind=="project")t("${module.primary} did not make the project. A project with this name may already be there.","${module.primary} tidak membuat projek itu. Mungkin projek dengan nama ini sudah ada.")
            else t("${module.primary} could not take it. Nothing was saved.","${module.primary} tidak dapat menerimanya. Tiada apa yang disimpan."))
        val name=plain(title).let{if(it.isEmpty())"" else " “$it”"}
        return done(when(kind){
            "draft"->t("Saved to ${module.primary} as a new draft$name.","Disimpan dalam ${module.primary} sebagai draf baharu$name.")
            "poem"->t("Saved to ${module.primary} as a new poem$name.","Disimpan dalam ${module.primary} sebagai puisi baharu$name.")
            "project"->t("Made the empty project$name in ${module.primary}.","Projek kosong$name dibuat dalam ${module.primary}.")
            else->t("The prompt is ready in ${module.primary}. Press Generate there when you want the image.","Prompt sudah sedia dalam ${module.primary}. Tekan Generate di sana bila anda mahu imejnya.")
        },"explore.save")
    }
}
