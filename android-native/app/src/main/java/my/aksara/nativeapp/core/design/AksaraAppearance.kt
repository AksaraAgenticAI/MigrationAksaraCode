package my.aksara.nativeapp.core.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Presentation-only state. No provider, prompt, runtime or conversation preferences. */
internal data class AksaraAppearance(
    val language:String="en",
    val iconHex:String="F4F7FB",
    val accentHex:String="F4F7FB",
    val wallpaper:String="ocean",
    val revision:Long=0L
)
internal val LocalAksaraAppearance=staticCompositionLocalOf<AksaraAppearanceController?>{null}
internal fun appearanceColor(hex:String):Color? {
    val clean=hex.trim().removePrefix("#").uppercase(java.util.Locale.ROOT)
    if(!clean.matches(Regex("[0-9A-F]{6}")))return null
    val color=Color((0xFF000000L or clean.toLong(16)).toInt())
    // Keep text/icons legible against the shared dark glass base.
    return color.takeIf{clean=="000000" || it.luminance()>=.32f}
}
internal fun migratedAppearanceHex(raw:String?):String {
    val hex=raw?.trim()?.removePrefix("#")?.uppercase(java.util.Locale.ROOT)
    return hex?.takeIf{it !in setOf("D6B56E","E6C58B") && appearanceColor(it)!=null} ?: "F4F7FB"
}
internal class AksaraAppearanceController(context:Context) {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE)
    val photo=File(app.filesDir,"aksara_wallpaper.jpg")
    var state by mutableStateOf(AksaraAppearance(
        language=prefs.getString("language","en").takeIf{it=="ms"}?:"en",
        iconHex=migratedAppearanceHex(prefs.getString("icon",null)),
        accentHex=migratedAppearanceHex(prefs.getString("accent",null)),
        wallpaper=prefs.getString("wallpaper","ocean")?.takeIf{it=="ocean" || (it=="custom"&&photo.isFile)}?:"ocean"
    ))
        private set
    private fun apply(value:AksaraAppearance) {
        prefs.edit().putString("language",value.language).putString("icon",value.iconHex)
            .putString("accent",value.accentHex).putString("wallpaper",value.wallpaper).apply()
        state=value
    }
    fun language(value:String){if(value in setOf("en","ms"))apply(state.copy(language=value))}
    fun colors(icon:String,accent:String):Boolean {
        if(appearanceColor(icon)==null||appearanceColor(accent)==null)return false
        apply(state.copy(iconHex=icon.trim().removePrefix("#").uppercase(java.util.Locale.ROOT),accentHex=accent.trim().removePrefix("#").uppercase(java.util.Locale.ROOT)))
        return true
    }
    fun wallpaper(value:String) {
        if(value=="ocean"||(value=="custom"&&photo.isFile))apply(state.copy(wallpaper=value))
    }
    fun reset(){apply(AksaraAppearance(revision=state.revision+1))}
    suspend fun importPhoto(uri:Uri):Boolean {
        val saved=withContext(Dispatchers.IO) {
            runCatching {
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                app.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bounds)}
                require(bounds.outWidth>0&&bounds.outHeight>0)
                var sample=1
                while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2400)sample*=2
                val options=BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888}
                val bitmap=app.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,options)}?:error("Invalid image")
                val atomic=AtomicFile(photo)
                val stream=atomic.startWrite()
                try {check(bitmap.compress(Bitmap.CompressFormat.JPEG,88,stream));atomic.finishWrite(stream)}
                catch(e:Exception){atomic.failWrite(stream);throw e}
                finally{bitmap.recycle()}
                true
            }.getOrDefault(false)
        }
        if(saved)apply(state.copy(wallpaper="custom",revision=state.revision+1))
        return saved
    }
}
@Composable internal fun uiLabel(english:String,malay:String):String =
    if(LocalAksaraAppearance.current?.state?.language=="ms")malay else english
@Composable internal fun uiAccent():Color =
    if(LocalAksaraMotionLocked.current)AksaraColors.gold else LocalAksaraAppearance.current?.state?.accentHex?.let(::appearanceColor)?:AksaraUnifiedGlass.accent
@Composable internal fun uiIconAccent():Color =
    if(LocalAksaraMotionLocked.current)AksaraColors.gold else LocalAksaraAppearance.current?.state?.iconHex?.let(::appearanceColor)?:AksaraUnifiedGlass.accent


/** Preserve neutral defaults and status/brand colors, but honor an explicit icon choice. */
@Composable internal fun uiCustomIcon(default:Color):Color {
    val hex=LocalAksaraAppearance.current?.state?.iconHex
    return if(!LocalAksaraMotionLocked.current && hex!=null) appearanceColor(hex)?:default else default
}

/** Optical shaders are deferred during the initial frames of a workspace transition. */
internal val LocalWorkspaceOpticsReady=staticCompositionLocalOf { true }
