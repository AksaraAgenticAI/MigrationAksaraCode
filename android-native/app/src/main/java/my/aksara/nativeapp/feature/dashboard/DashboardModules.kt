package my.aksara.nativeapp.feature.dashboard

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes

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
    const val READER_ACTIVITY="com.aryan.reader.MainActivity"
    const val FIREWALL_ACTIVITY="dev.warden.MainActivity"

    /**
     * In-app routes, opened through AksaraScreen's `open(route)`.
     */
    const val STUDIO_ROUTE="studio"
    const val WEATHER_ROUTE="weather"
    const val MAPS_ROUTE="maps"
    const val WRITING_ROUTE="writing"
    const val BROWSER_ROUTE="browser"
    const val LITERATURE_ROUTE="literary-notice"
    const val TODAY_ROUTE="today"

    val all=listOf(
        DashboardModule("music","Mochy","Music Player","music",activity=MUSIC_ACTIVITY),
        DashboardModule("streaming","Stream","Video Streaming","film",activity=STREAMING_ACTIVITY),
        DashboardModule("editor","Editor","Video Editor","video-editor",activity=EDITOR_ACTIVITY),
        DashboardModule("studio","Studio","Generative Media","image-generation",route=STUDIO_ROUTE),
        DashboardModule("today","Today","Prayer Times & Calendar","calendar",route=TODAY_ROUTE),
        DashboardModule("weather","Weather","Weather Forecast","weather",route=WEATHER_ROUTE),
        DashboardModule("maps","OpenHikes","Maps & Navigation","map-route",route=MAPS_ROUTE),
        DashboardModule("browser","Browser","Web Browsing","browser",route=BROWSER_ROUTE),
        DashboardModule("firewall","Warden","Network Protection","network-shield",activity=FIREWALL_ACTIVITY),
        DashboardModule("reader","Episteme Reader","Books & Documents","book",activity=READER_ACTIVITY),
        DashboardModule("writing","Platen","Typewriter & Drafts","typewriter",route=WRITING_ROUTE),
        DashboardModule("literature","Literature","Poetry & Classics","sastera",route=LITERATURE_ROUTE)
    )
}

/** One card. Exactly one of [activity] or [route] makes it available; [artwork] replaces the native icon. */
internal data class DashboardModule(
    val id:String,
    val primary:String,
    val secondary:String,
    val icon:String,
    val activity:String?=null,
    val route:String?=null,
    @param:DrawableRes val artwork:Int?=null
)

internal fun availableModules(modules:List<DashboardModule>,resolves:(String)->Boolean):List<DashboardModule> =
    modules.filter{module->module.route!=null||module.activity?.let(resolves)==true}

internal fun moduleIntent(context:Context,activity:String):Intent=Intent().setClassName(context,activity)
/** True only for an activity this very package declares and can start. */
internal fun moduleResolves(context:Context,activity:String):Boolean =
    runCatching{context.packageManager.resolveActivity(moduleIntent(context,activity),0)!=null}.getOrDefault(false)
/** Opens a card's module, wherever it is named: the Dashboard and the Dynamic Island. */
internal fun openModule(context:Context,module:DashboardModule,onRoute:(String)->Unit) {
    if(module.route!=null)return onRoute(module.route)
    val activity=module.activity?:return
    // The class resolved when it was offered; a failure here means the module refused to start.
    runCatching{context.startActivity(moduleIntent(context,activity))}
        .onFailure{android.util.Log.w("AksaraDashboard","Module did not start: ${module.id}",it)}
}
