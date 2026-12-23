package my.aksara.nativeapp.feature.dashboard

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes

/**
 * Every Dashboard card in display order: the only place that names the modules.
 * Trademark policies forbid shipping a modified streaming client or video editor under its upstream name,
 * so those two carry AKSARA's own names. Rename a card here and nowhere else.
 */
internal object DashboardModules {
    /**
     * Launch Activity (fully qualified class name) of each integrated application module.
     * A card exists only while its class is declared in this package: there are no placeholder cards.
     */
    val MUSIC_ACTIVITY:String?=null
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

    val all=listOf(
        DashboardModule("music","Mochy","Music Player","Pemain Muzik","music",activity=MUSIC_ACTIVITY),
        DashboardModule("streaming","Tayang","Video Streaming","Penstriman Video","film",activity=STREAMING_ACTIVITY),
        DashboardModule("editor","Suntingan","Video Editor","Penyunting Video","video-editor",activity=EDITOR_ACTIVITY),
        DashboardModule("studio","Studio","Generative Media","Media Generatif","image-generation",route=STUDIO_ROUTE),
        DashboardModule("weather","Weather","Weather Forecast","Ramalan Cuaca","weather",primaryMs="Cuaca",route=WEATHER_ROUTE),
        DashboardModule("maps","OpenHikes","Maps & Navigation","Peta & Navigasi","map-route",route=MAPS_ROUTE),
        DashboardModule("reader","Episteme Reader","Books & Documents","Buku & Dokumen","book",activity=READER_ACTIVITY),
        DashboardModule("writing","Platen","Writing","Penulisan","typewriter",route=WRITING_ROUTE),
        DashboardModule("firewall","Warden","Network Protection","Perlindungan Rangkaian","network-shield",activity=FIREWALL_ACTIVITY)
    )
}

/** One card. Exactly one of [activity] or [route] makes it available; [artwork] replaces the native icon. */
internal data class DashboardModule(
    val id:String,
    val primary:String,
    val secondary:String,
    val secondaryMs:String,
    val icon:String,
    val primaryMs:String=primary,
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
