package my.aksara.nativeapp.feature.dashboard

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.core.net.toUri
import my.aksara.look.AksaraHome
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.apps.AppWarmUp

/**
 * Every Dashboard card in display order: the only place that names the modules. Names are English in both languages.
 * Trademark policies forbid shipping a modified streaming client or video editor under its upstream name,
 * so those two carry AKSARA's own names. Rename a card here and nowhere else.
 */
internal object DashboardModules {
    /**
     * Launch Activity (fully qualified class name) of each integrated application module.
     * A card exists only while its class is declared in this package: there are no placeholder cards.
     */
    const val MUSIC_ACTIVITY="com.mochyy.mochymusic.MainActivity"
    const val STREAMING_ACTIVITY="org.schabi.newpipe.MainActivity"
    const val EDITOR_ACTIVITY="app.concat.editor.MainActivity"
    const val FIREWALL_ACTIVITY="dev.warden.MainActivity"
    const val BROWSER_ACTIVITY="acr.browser.lightning.DefaultBrowserActivity"

    /**
     * In-app routes, opened through AksaraScreen's `open(route)`.
     */
    const val STUDIO_ROUTE="studio"
    const val WRITING_ROUTE="writing"
    const val LITERATURE_ROUTE="library-shortcut"
    const val GUTENBERG_ROUTE="gutenberg"
    const val PHILOSOPHY_ROUTE="quote-library"
    const val TODAY_ROUTE="today"
    const val CRYPTO_ROUTE="crypto"

    const val VIDEO_ROUTE="video"
    const val OFFICE_ROUTE="office"
    const val LEARNING_ROUTE="learning"
    const val WORLD_ROUTE="world"
    /** These are full native workspaces, not categories with a nested app menu. */
    val nativeWorkspaceRoutes=setOf(VIDEO_ROUTE, OFFICE_ROUTE, LEARNING_ROUTE, WORLD_ROUTE)

    val all=listOf(
        DashboardModule("music","Mochy","Music Player","music",activity=MUSIC_ACTIVITY,artwork=R.drawable.dashboard_mochy,category="Music"),
        DashboardModule("streaming","Stream","Videos & Channels","film",activity=STREAMING_ACTIVITY,artwork=R.drawable.dashboard_stream),
        DashboardModule("editor","Editor","Video Projects","video-editor",activity=EDITOR_ACTIVITY,artwork=R.drawable.dashboard_editor),
        DashboardModule("studio","Studio","Generative Media","image-generation",route=STUDIO_ROUTE,artwork=R.drawable.dashboard_studio),
        DashboardModule("today","Today","Weather & Prayer","calendar",route=TODAY_ROUTE,artwork=R.drawable.dashboard_today),
        DashboardModule("crypto","Crypto","Bitcoin & News","crypto-market",route=CRYPTO_ROUTE,artwork=R.drawable.dashboard_crypto),
        DashboardModule("browser","Browser","Explore the Web","browser",activity=BROWSER_ACTIVITY,artwork=R.drawable.dashboard_browser),
        DashboardModule("firewall","Warden","Network Protection","network-shield",activity=FIREWALL_ACTIVITY,artwork=R.drawable.dashboard_warden),
        DashboardModule("gutenberg","Gutenberg","Classic Books","book",route=GUTENBERG_ROUTE,artwork=R.drawable.dashboard_gutenberg),
        DashboardModule("philosophy","Philosophy","Words of Wisdom","journal",route=PHILOSOPHY_ROUTE,artwork=R.drawable.dashboard_wisdom),
        DashboardModule("writing","Typewriter","Drafts & Pages","typewriter",route=WRITING_ROUTE,artwork=R.drawable.dashboard_typewriter),
        DashboardModule("literature","Literature","Puisi Gaya Bebas","sastera",route=LITERATURE_ROUTE,artwork=R.drawable.dashboard_literature),
        DashboardModule("video","Video","Timeline & Rendering","video",route=VIDEO_ROUTE),
        DashboardModule("office","Office","Documents & Tables","documents",route=OFFICE_ROUTE),
        DashboardModule("learning","Learning","Notes & Quizzes","brain",route=LEARNING_ROUTE),
        DashboardModule("world","World","Earthquakes","globe",route=WORLD_ROUTE)
    )
}

/** One card. Exactly one of [activity] or [route] makes it available; [artwork] is its logo, on the tile all of them share. */
internal data class DashboardModule(
    val id:String,
    val primary:String,
    val secondary:String,
    val icon:String,
    val activity:String?=null,
    val route:String?=null,
    @param:DrawableRes val artwork:Int?=null,
    val category:String=primary
)

internal fun availableModules(modules:List<DashboardModule>,resolves:(String)->Boolean):List<DashboardModule> =
    modules.filter{module->module.route!=null||module.activity?.let(resolves)==true}

internal fun dashboardModule(id:String?):DashboardModule? = id?.let{wanted->DashboardModules.all.firstOrNull{it.id==wanted}}

/** Aksara's own links and the terminal's sign-in pages open in the Browser card's app. */
internal fun openInBrowser(context:Context,url:String) {
    context.startActivity(moduleIntent(context,DashboardModules.BROWSER_ACTIVITY).setAction(Intent.ACTION_VIEW).setData(url.toUri()),AksaraHome.fade(context))
    AppWarmUp.opened(context,"browser")
}
/** An app that is already open comes to the front as it was left. */
internal fun moduleIntent(context:Context,activity:String):Intent=Intent().setClassName(context,activity).addFlags(AksaraHome.KEEP)
/** True only for an activity this very package declares and can start. */
internal fun moduleResolves(context:Context,activity:String):Boolean =
    runCatching{context.packageManager.resolveActivity(moduleIntent(context,activity),0)!=null}.getOrDefault(false)
/** Opens a card's module, wherever it is named: the Dashboard and the Dynamic Island. */
internal fun openModule(context:Context,module:DashboardModule,onRoute:(String)->Unit) {
    if(module.route!=null)return onRoute(module.route)
    val activity=module.activity?:return
    // The class resolved when it was offered; a failure here means the module refused to start.
    AppWarmUp.opened(context,module.id)
    runCatching{context.startActivity(moduleIntent(context,activity),AksaraHome.fade(context))}
        .onFailure{android.util.Log.w("AksaraDashboard","Module did not start: ${module.id}",it)}
}
