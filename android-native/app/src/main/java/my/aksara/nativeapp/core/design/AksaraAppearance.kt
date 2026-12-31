package my.aksara.nativeapp.core.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.*
import my.aksara.look.AksaraPalette
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Light is the initial/reset theme; "default" remains the stored ID for Liquid Glass. */
internal const val defaultAppearanceTheme="light"
internal fun resolvedAppearanceTheme(value:String?):String =
    value?.takeIf{it in setOf("default","light","dark")}?:defaultAppearanceTheme

/** Global monochrome appearance tokens shared by every Aksara workspace. */
internal object AksaraThemeState {
    var wallpaperLuminance by mutableStateOf(.76f)
    var textDensity by mutableStateOf(1f)
    var theme by mutableStateOf(defaultAppearanceTheme)
        private set
    val isLight:Boolean get()=theme=="light"
    val isDefault:Boolean get()=theme=="default"
    val darkGlassInk:Boolean get()=isDefault&&wallpaperLuminance>=.30f
    val background:Color get()=when(theme){"light"->AksaraVisualPolicy.lightBackground;"dark"->Color.Black;else->if(darkGlassInk)AksaraPalette.glassBrightFallback else AksaraPalette.glassDarkFallback}
    val surface:Color get()=if(isLight)AksaraVisualPolicy.lightSurface else background
    val secondarySurface:Color get()=if(isLight)AksaraVisualPolicy.lightSecondarySurface else if(isDefault)Color(0x0DFFFFFF) else AksaraPalette.darkSecondarySurface
    val selectedSurface:Color get()=if(isLight)AksaraVisualPolicy.lightSelectedSurface else foreground.copy(alpha=.15f)
    val foreground:Color get()=automaticAppearanceForeground(theme,wallpaperLuminance)
    val secondary:Color get()=when(theme){"default"->if(darkGlassInk)Color(0xFF28231C) else Color(0xFFD6DEE8);"light"->AksaraVisualPolicy.lightSecondary;"dark"->foreground;else->foreground}
    val muted:Color get()=when(theme){"default"->if(darkGlassInk)Color(0xFF514A43) else Color(0xFFAEB9C7);"light"->AksaraVisualPolicy.lightMuted;"dark"->foreground;else->foreground}
    val edge:Color get()=when(theme){"default"->Color.White.copy(alpha=.17f);"light"->Color.Black.copy(alpha=.14f);else->Color.White.copy(alpha=.18f)}
    fun set(value:String){theme=resolvedAppearanceTheme(value)}
}

/** Presentation-only state. No provider, prompt, runtime or conversation preferences. */
internal data class AksaraAppearance(
    val theme:String=defaultAppearanceTheme,
    val language:String="en",
    val iconHex:String="000000",
    val accentHex:String="000000",
    val wallpaper:String=defaultWallpaperId,
    val revision:Long=0L,
    val customIconInk:Boolean=false,
    val customFontInk:Boolean=false,
    /** Interaction sounds and in-app haptics; both default ON and are independent. */
    val soundEffects:Boolean=true,
    val hapticFeedback:Boolean=true,
)
/** Existing explicit swatches remain; legacy white default becomes theme-aware black on Ivory.
 * Old builds did not distinguish an explicitly selected white font from their white default. */
internal fun restoreAppearanceInk(hex:String,customInk:Boolean?,ivoryDefaults:Boolean):Pair<String,Boolean> =
    if(ivoryDefaults) hex to (customInk==true)
    else if(customInk==false || hex=="F4F7FB") "000000" to false else hex to true

/** One persisted interpretation for the host and all integrated process snapshots. */
internal fun storedAppearanceInk(prefs:android.content.SharedPreferences,key:String,flag:String):Pair<String,Boolean> =
    storedAppearanceInk(prefs.all,key,flag)
internal fun storedAppearanceInk(values:Map<String,*>,key:String,flag:String):Pair<String,Boolean> {
    if(!values.containsKey(key))return "000000" to false
    val stored=values[key] as? String
    val hex=if(values["color_tokens_v2"]==true) stored?.takeIf{appearanceColor(it)!=null} ?: "000000"
        else migratedAppearanceHex(stored)
    return restoreAppearanceInk(hex,values[flag] as? Boolean,values["ivory_ink_defaults_v1"]==true)
}
internal fun automaticAppearanceForeground(theme:String,wallpaperLuminance:Float):Color =
    when(theme){"light"->AksaraVisualPolicy.lightPrimary;"dark"->Color.White;else->if(wallpaperLuminance>=.30f)Color.Black else Color.White}
internal fun appearanceForegroundForTheme(theme:String,wallpaperLuminance:Float,explicit:Pair<String,Boolean>,minimum:Float):Color {
    val automatic=automaticAppearanceForeground(theme,wallpaperLuminance)
    val chosen=explicit.takeIf{it.second}?.first?.let(::appearanceColor)?:return automatic
    // Match the host's open glass role: preserve chosen hue; known flat surfaces correct for contrast.
    return when(theme){"light"->readableAppearanceInk(chosen,AksaraVisualPolicy.lightBackground,minimum)
        "dark"->readableAppearanceInk(chosen,Color.Black,minimum);else->chosen}
}

internal val LocalAksaraAppearance=staticCompositionLocalOf<AksaraAppearanceController?>{null}

/** One decoded imported photo per app composition, not per workspace destination. */
internal data class AksaraWallpaperPhoto(val bitmap:ImageBitmap?=null,val failed:Boolean=false,val revision:Long=-1L)
internal val LocalAksaraWallpaperPhoto=compositionLocalOf { AksaraWallpaperPhoto() }
@Composable internal fun rememberAksaraWallpaperPhoto(controller:AksaraAppearanceController):AksaraWallpaperPhoto {
    val revision=controller.state.revision
    val wallpaper=controller.state.wallpaper
    val density=androidx.compose.ui.platform.LocalDensity.current.density
    SideEffect { AksaraThemeState.textDensity=density }
    LaunchedEffect(controller,wallpaper,revision) {
        AksaraThemeState.wallpaperLuminance=withContext(Dispatchers.IO){controller.sampleWallpaperLuminance(wallpaper)}
    }
    val imported=wallpaper=="custom"
    val file=controller.photo
    val cached by produceState(AksaraWallpaperPhoto(),controller,revision,wallpaper) {
        if(!imported){value=AksaraWallpaperPhoto(revision=revision);return@produceState}
        val decoded=withContext(Dispatchers.IO) {
            runCatching {
                if(!file.isFile)null
                else {
                    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeFile(file.absolutePath,bounds)
                    require(bounds.outWidth>0 && bounds.outHeight>0)
                    var sample=1
                    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2400)sample*=2
                    val options=BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888}
                    BitmapFactory.decodeFile(file.absolutePath,options)?.asImageBitmap()
                }
            }.getOrNull()
        }
        value=AksaraWallpaperPhoto(decoded,decoded==null,revision)
    }
    // A first import must not use the stale "missing" result from the previous revision.
    return if(!imported || cached.revision!=revision && cached.bitmap==null) AksaraWallpaperPhoto() else cached
}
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
/** Packaged static wallpapers; supported Android system wallpapers are listed separately. */
internal const val rainWallpaperId="when_the_rain_remembers"
internal val builtInWallpaperIds=setOf("the_stillness_of_ivory",rainWallpaperId,"a_parliament_of_kittens","rose_in_the_mist")
/** Android system live wallpaper ids (not selectable in-app). */
internal val liveWallpaperIds=listOf("live:a_parliament_of_kittens","live:rose_in_the_mist")
/** What is shown when nothing else can be. */
internal const val fallbackWallpaperId="the_stillness_of_ivory"
/** The owner-supplied static artwork. */
internal const val defaultWallpaperId:String = fallbackWallpaperId
/** Wallpapers that are gone, static or live. */
private val retiredWallpapers=setOf(
    "ocean","the_art_of_returning","the_quiet_between_tides","veil_of_clouds","behind_the_rose_wall","moonlight_farewell","nostalgic_horizon",
    "the_apothecarys_rose","the_creation_of_cat","midnight_rain","deep_into_space","after_the_sunset","the_last_train_home"
)
/** Normalize saved live ids to their static artwork; retired ids use the fallback. */
internal fun migratedWallpaperId(id:String?):String? = id?.let { liveWallpaperBase(it).let { base -> if(base in retiredWallpapers || base=="video") fallbackWallpaperId else base } }
/** The packaged static artwork behind a live wallpaper; static ids map to themselves. */
internal fun liveWallpaperBase(id:String):String = id.removePrefix("live:")
/** Shared cache identity for the exact static artwork; only file metadata is read on refresh. */
internal fun wallpaperInkKey(id:String,photo:File):String =
    if(id=="custom") "$id-${photo.lastModified()}-${photo.length()}" else id
internal fun hasCachedWallpaperLuminance(values:Map<String,*>,id:String,photo:File):Boolean =
    id==defaultWallpaperId || values["wallpaper_luminance_key"]==wallpaperInkKey(id,photo)
internal fun cachedWallpaperLuminance(prefs:android.content.SharedPreferences,id:String,photo:File):Float =
    cachedWallpaperLuminance(prefs.all,id,photo)
internal fun cachedWallpaperLuminance(values:Map<String,*>,id:String,photo:File):Float {
    val fallback=if(id==defaultWallpaperId) .76f else .12f
    return if(values["wallpaper_luminance_key"]==wallpaperInkKey(id,photo))
        (values["wallpaper_luminance"] as? Float)?.takeIf{it.isFinite()}?.coerceIn(0f,1f)?:fallback
        else fallback
}

/** Only static artwork or a locally available imported photo can be used in-app. */
internal fun wallpaperSupported(id:String,photo:File):Boolean = id in builtInWallpaperIds ||
    (id=="custom"&&photo.isFile)


internal class AksaraAppearanceController(context:Context) {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE)
    val photo=File(app.filesDir,"aksara_wallpaper.jpg")
    /** Sample a small grid once per wallpaper revision, never during a frame draw. */
    fun sampleWallpaperLuminance(id:String):Float {
        val key=wallpaperInkKey(id,photo)
        val sampled=runCatching {
        val resource=my.aksara.nativeapp.feature.chat.wallpaperResource(id)
        fun decode(options:BitmapFactory.Options):Bitmap?=if(id=="custom")BitmapFactory.decodeFile(photo.absolutePath,options)
            else BitmapFactory.decodeResource(app.resources,resource,options)
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true;inScaled=false}
        decode(bounds)
        require(bounds.outWidth>0&&bounds.outHeight>0)
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>128)sample*=2
        val image=decode(BitmapFactory.Options().apply{inSampleSize=sample;inScaled=false;inPreferredConfig=Bitmap.Config.ARGB_8888})
            ?:return@runCatching null
        try {
            my.aksara.look.staticWallpaperLuminance(image)
        }finally{image.recycle()}
        }.getOrNull()
        // This executes on the existing IO sampler, not on integrated module refresh.
        // Ignore a late result if the selection or imported photo changed during decoding.
        if(sampled!=null && migratedWallpaperId(prefs.getString("wallpaper",defaultWallpaperId))==id && wallpaperInkKey(id,photo)==key)
            prefs.edit().putString("wallpaper_luminance_key",key).putFloat("wallpaper_luminance",sampled).apply()
        return sampled?:cachedWallpaperLuminance(prefs,id,photo)
    }
    private val ivoryDefaults=prefs.getBoolean("ivory_ink_defaults_v1",false)
    private val iconPreference=storedAppearanceInk(prefs,"icon","custom_icon_ink")
    private val fontPreference=storedAppearanceInk(prefs,"accent","custom_font_ink")
    var state by mutableStateOf(AksaraAppearance(
        theme=resolvedAppearanceTheme(prefs.getString("theme",null)),
        language=prefs.getString("language","en").takeIf{it=="ms"}?:"en",
        iconHex=iconPreference.first,
        accentHex=fontPreference.first,
        wallpaper=migratedWallpaperId(prefs.getString("wallpaper",defaultWallpaperId))?.takeIf{wallpaperSupported(it,photo)}?:defaultWallpaperId,
        customIconInk=iconPreference.second,
        customFontInk=fontPreference.second,
        soundEffects=prefs.getBoolean("sound_effects",true),
        hapticFeedback=prefs.getBoolean("haptic_feedback",true),
    ))
        private set
    init {
        if(!ivoryDefaults) prefs.edit().putBoolean("ivory_ink_defaults_v1",true).putBoolean("color_tokens_v2",true)
            .putString("icon",state.iconHex).putBoolean("custom_icon_ink",state.customIconInk)
            .putString("accent",state.accentHex).putBoolean("custom_font_ink",state.customFontInk).apply()
        // Persist the resolved wallpaper when a retired wallpaper (its replacement) or a missing one (the default) is restored.
        // Existing supported selections and valid imported photos remain untouched.
        if(prefs.getString("wallpaper",null)!=state.wallpaper)
            prefs.edit().putString("wallpaper",state.wallpaper).apply()
        AksaraThemeState.wallpaperLuminance=cachedWallpaperLuminance(prefs,state.wallpaper,photo)
        AksaraThemeState.set(state.theme)
        AksaraFeedback.setSound(state.soundEffects);AksaraFeedback.hapticEnabled=state.hapticFeedback
    }
    private fun apply(value:AksaraAppearance) {
        prefs.edit().putBoolean("color_tokens_v2",true).putString("theme",value.theme).putString("language",value.language).putString("icon",value.iconHex)
            .putBoolean("custom_icon_ink",value.customIconInk).putBoolean("custom_font_ink",value.customFontInk).putString("accent",value.accentHex).putString("wallpaper",value.wallpaper)
            .putBoolean("sound_effects",value.soundEffects).putBoolean("haptic_feedback",value.hapticFeedback)
            .apply()
        if(value.wallpaper!=state.wallpaper || value.revision!=state.revision)
            AksaraThemeState.wallpaperLuminance=cachedWallpaperLuminance(prefs,value.wallpaper,photo)
        AksaraThemeState.set(value.theme)
        AksaraFeedback.setSound(value.soundEffects);AksaraFeedback.hapticEnabled=value.hapticFeedback
        state=value
    }
    fun soundEffects(enabled:Boolean){if(enabled!=state.soundEffects)apply(state.copy(soundEffects=enabled))}
    fun hapticFeedback(enabled:Boolean){if(enabled!=state.hapticFeedback)apply(state.copy(hapticFeedback=enabled))}
    fun theme(value:String){if(value in setOf("default","light","dark"))apply(state.copy(theme=value))}
    /** User-selected local presentation mode, independent of provider and session. */
    fun language(value:String){if(value in setOf("en","ms")){apply(state.copy(language=value));my.aksara.nativeapp.AksaraHomeWidget.refreshAll(app)}}
    fun colors(icon:String,accent:String,customIconInk:Boolean=state.customIconInk,customFontInk:Boolean=state.customFontInk):Boolean {
        if(appearanceColor(icon)==null||appearanceColor(accent)==null)return false
        apply(state.copy(iconHex=icon.trim().removePrefix("#").uppercase(java.util.Locale.ROOT),accentHex=accent.trim().removePrefix("#").uppercase(java.util.Locale.ROOT),customIconInk=customIconInk,customFontInk=customFontInk))
        return true
    }
    fun wallpaper(value:String) {
        if(wallpaperSupported(value,photo))apply(state.copy(wallpaper=value))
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
/** Non-Compose system surfaces use the same persisted app language, English by default. */
internal fun backgroundUiLabel(context:Context,english:String,malay:String):String =
    if(malayChosen(context.applicationContext))malay else english
private fun malayChosen(context:Context)=context.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE).getString("language","en")=="ms"

/** The app's language for code that has no context of its own: messages raised below the interface. English until it is known. */
internal object AppLanguage { @Volatile private var app:Context?=null
    fun follow(context:Context){app=context}
    fun text(english:String,malay:String):String=if(app?.let(::malayChosen)==true)malay else english
}
internal fun appText(english:String,malay:String):String=AppLanguage.text(english,malay)

@Composable internal fun uiLabel(english:String,malay:String):String =
    if((LocalUiLanguage.current?:LocalAksaraAppearance.current?.state?.language)=="ms")malay else english
/** Aksara's language where its controller does not exist: in the process of an integrated app. */
internal val LocalUiLanguage=staticCompositionLocalOf<String?>{null}
/** Presentation-only translation: never feed localized text into routing or evidence checks. */
@Composable internal fun uiStatusLabel(raw:String):String {
    return localizedUiStatus(raw,uiLabel("en","ms")=="ms")
}
/** Pure presentation mapping, independent of provider IDs, operation state and system locale. */
internal fun localizedUiStatus(raw:String,malay:Boolean):String {
    if(!malay)return raw
    val parts=raw.split(" · ",limit=2)
    val key=parts[0].trim().trimEnd('…').lowercase(java.util.Locale.ROOT)
    val localized=when(key){
        "generating image"->"Menjana imej"
        "enhancing prompt"->"Memperkemas prompt"
        "generating audio"->"Menjana audio"
        "playing audio"->"Memainkan audio"
        "playing music"->"Memainkan muzik"
        "buffering music"->"Memuatkan muzik"
        "playing radio"->"Memainkan radio"
        "buffering radio"->"Memuatkan radio"
        "researching sources"->"Mengkaji sumber"
        "processing media"->"Memproses media"
        "configuring mcp"->"Mengkonfigurasi MCP"
        "playing response"->"Memainkan respons"
        "preparing audio..."->"Menyediakan audio..."
        "reading aloud"->"Membaca dengan suara"
        "i’ll read my next response aloud."->"Aku akan membaca respons seterusnya dengan suara."
        "listening"->"Mendengar"
        "recording or transcribing"->"Merakam atau mentranskripsi"
        "live translation"->"Terjemahan langsung"
        "verifying account"->"Mengesahkan akaun"
        "checking models"->"Menyemak model"
        "testing connection"->"Menguji sambungan"
        "disconnecting"->"Memutuskan sambungan"
        "installing runtime"->"Memasang runtime"
        "processing linux storage"->"Memproses storan Linux"
        "activating model"->"Mengaktifkan model"
        "deactivating model"->"Menyahaktifkan model"
        "removing model"->"Membuang model"
        "connecting voice chat"->"Menyambungkan sembang suara"
        "processing voice"->"Memproses suara"
        "updating the voice style…"->"Menyelaraskan gaya suara…"
        "microphone disconnected."->"Mikrofon terputus."
        "speaking"->"Bercakap"
        "refreshing"->"Memuat semula"
        "processing attachments"->"Memproses lampiran"
        "preparing upload"->"Menyediakan muat naik"
        "uploading attachment"->"Memuat naik lampiran"
        "processing uploaded file"->"Memproses fail dimuat naik"
        "reading attachment"->"Membaca lampiran"
        "processing pdf locally"->"Memproses PDF setempat"
        "loading skill"->"Memuatkan skill"
        "refreshing providers"->"Mengemas kini provider"
        "queued"->"Menunggu"
        "live execution"->"Pelaksanaan langsung"
        "partially ready"->"Separa sedia"
        "not checked"->"Belum disemak"
        "install interrupted"->"Pemasangan terganggu"
        "status unavailable"->"Status tidak tersedia"
        "local journey"->"Journey setempat"
        "resource governor"->"Pengawal sumber"
        "available storage"->"Storan tersedia"
        "163 entries readable"->"163 entri boleh dibaca"
        "unexpected entry count"->"Bilangan entri tidak dijangka"
        "read failed"->"Gagal membaca"
        "normal"->"Normal"
        "restricted"->"Terhad"
        "loaded"->"Dimuatkan"
        "loading"->"Memuatkan"
        "observed"->"Diperhatikan"
        "not observed"->"Belum diperhatikan"
        "not connected"->"Belum disambungkan"
        "signed out"->"Log keluar"
        "sign in again"->"Log masuk semula"
        "storage unavailable"->"Storan tidak tersedia"
        "operation timed out"->"Operasi tamat masa"
        "connection not verified"->"Sambungan belum disahkan"
        "enabled"->"Diaktifkan"
        "selected"->"Dipilih"
        "connection failed"->"Sambungan gagal"
        "mcp connection failed"->"Sambungan MCP gagal"
        "authorize in browser"->"Benarkan dalam pelayar"
        "complete authorization in browser"->"Lengkapkan kebenaran dalam pelayar"
        "keyless access denied. authorize or retry."->"Akses tanpa kunci ditolak. Benarkan atau cuba semula."
        "provider access denied (403). retry on an allowed connection."->"Akses provider ditolak (403). Cuba semula pada sambungan yang dibenarkan."
        "oauth discovery or authorization failed"->"Penemuan atau kebenaran OAuth gagal"
        "tool returned an error"->"Alat memulangkan ralat"
        "tool completed"->"Alat selesai"
        "tool call failed"->"Panggilan alat gagal"
        "server removed"->"Pelayan dibuang"
        "active"->"Aktif"
        "online"->"Dalam talian"
        "connected"->"Disambungkan"
        "verified"->"Disahkan"
        "completed"->"Selesai"
        "ready"->"Sedia"
        "standby"->"Siaga"
        "installed"->"Dipasang"
        "default"->"Lalai"
        "not installed"->"Belum dipasang"
        "setup required"->"Perlu persediaan"
        "setup"->"Persediaan"
        "resource restricted"->"Sumber terhad"
        "agent busy"->"Agent sibuk"
        "rate limited"->"Permintaan terhad"
        "cooldown"->"Tempoh bertenang"
        "timeout"->"Tamat masa"
        "partial"->"Separa"
        "partial / unverified"->"Separa / belum disahkan"
        "degraded"->"Terganggu"
        "outcome unknown"->"Hasil tidak diketahui"
        "interrupted"->"Terganggu"
        "waiting for network"->"Menunggu rangkaian"
        "downloading model"->"Memuat turun model"
        "verifying model"->"Mengesahkan model"
        "preparing language model"->"Menyediakan model bahasa"
        "on-device language model unavailable"->"Model bahasa pada peranti tidak tersedia"
        "on-device speech recognition is unavailable on this device"->"Pengecaman suara pada peranti tidak tersedia"
        "no speech recognized"->"Tiada pertuturan dikenal pasti"
        "speech model download pending"->"Menunggu muat turun model pertuturan"
        "speech model requested. retry when android finishes."->"Model pertuturan diminta. Cuba semula apabila Android selesai."
        "speech recognition not ready"->"Pengecaman suara belum sedia"
        "speech recognizer unavailable"->"Pengecam suara tidak tersedia"
        "system recognition unavailable"->"Pengecaman sistem tidak tersedia"
        "system language unavailable"->"Bahasa sistem tidak tersedia"
        "microphone permission required"->"Izin mikrofon diperlukan"
        "microphone permission denied"->"Izin mikrofon ditolak"
        "microphone is in use"->"Mikrofon sedang digunakan"
        "speech recognizer busy"->"Pengecam suara sibuk"
        "speech service disconnected. retry or choose system recognition."->"Perkhidmatan suara terputus. Cuba semula atau pilih pengecaman sistem."
        "could not finish recognition"->"Tidak dapat menamatkan pengecaman"
        "translation timed out"->"Terjemahan tamat masa"
        "translation unavailable. check your connection and retry."->"Terjemahan tidak tersedia. Semak sambungan dan cuba semula."
        "language model unavailable"->"Model bahasa tidak tersedia"
        "model download timed out"->"Muat turun model tamat masa"
        "model download failed"->"Muat turun model gagal"
        "transcription timed out"->"Transkripsi tamat masa"
        "transcription unavailable; audio retained"->"Transkripsi tidak tersedia; audio dikekalkan"
        "offline transcription unavailable; audio retained"->"Transkripsi luar talian tidak tersedia; audio dikekalkan"
        "cloud transcription unavailable or file exceeds 3.6 mb"->"Transkripsi awan tidak tersedia atau fail melebihi 3.6 MB"
        "could not save note"->"Nota tidak dapat disimpan"
        "awaiting consent"->"Menunggu persetujuan"
        "downloading"->"Memuat turun"
        "playing"->"Dimainkan"
        "paused"->"Dijeda"
        "download complete"->"Muat turun selesai"
        "export complete"->"Eksport selesai"
        "installation permission needed"->"Kebenaran pemasangan diperlukan"
        "confirm the installation"->"Sahkan pemasangan"
        "exporting"->"Mengeksport"
        "protection on"->"Perlindungan aktif"
        "exporting document"->"Mengeksport dokumen"
        "verifying"->"Mengesahkan"
        "running"->"Sedang berjalan"
        "installing"->"Memasang"
        "checking"->"Menyemak"
        "cancelling"->"Membatalkan"
        "removing"->"Membuang"
        "failed"->"Gagal"
        "error"->"Ralat"
        "offline"->"Luar talian"
        "auth error"->"Ralat pengesahan"
        "private"->"Peribadi"
        "configured"->"Dikonfigurasi"
        "available / not enabled"->"Tersedia / tidak diaktifkan"
        "unsupported"->"Tidak disokong"
        "unavailable"->"Tidak tersedia"
        "unverified"->"Belum disahkan"
        "approval required"->"Perlu kelulusan"
        "on demand"->"Atas permintaan"
        "validating"->"Mengesahkan"
        "unknown"->"Tidak diketahui"
        "not run"->"Belum dijalankan"
        "skipped"->"Dilangkau"
        "pending"->"Menunggu"
        "incoming"->"Akan datang"
        "cancelled"->"Dibatalkan"
        "inactive"->"Tidak aktif"
        "saved"->"Disimpan"
        "transcribing"->"Mentranskripsi"
        "transcribing offline"->"Mentranskripsi luar talian"
        "transcribing with groq"->"Mentranskripsi dengan Groq"
        "transcribed offline"->"Ditranskripsi luar talian"
        "transcribed by groq"->"Ditranskripsi oleh Groq"
        "misconfigured"->"Konfigurasi tidak sah"
        "backend unreachable"->"Pelayan tidak dapat dicapai"
        "completed before stop"->"Selesai sebelum dihenti"
        "failed before stop"->"Gagal sebelum dihenti"
        "approval required"->"Kelulusan diperlukan"
        "permission / approval required"->"Kebenaran / kelulusan diperlukan"
        "approval / policy block"->"Disekat oleh kelulusan / polisi"
        "provider authentication failed"->"Pengesahan provider gagal"
        "model / provider configuration"->"Konfigurasi model / provider"
        "provider billing / credits"->"Bil / kredit provider"
        "native runtime / dependency failure"->"Kegagalan runtime native / kebergantungan"
        "the bluetooth route is not confirmed for input and output."->"Laluan Bluetooth belum dapat disahkan pada input dan output."
        "bluetooth is selected, but the sound still comes from another device."->"Bluetooth dipilih tetapi suara sebenar masih keluar melalui peranti lain."
        "the sound uses bluetooth, but the microphone in use is not the bluetooth one."->"Suara melalui Bluetooth, tetapi mikrofon sebenar bukan mikrofon Bluetooth."
        "bluetooth media is in use without a confirmed two-way call route."->"Bluetooth media digunakan tanpa laluan panggilan dua hala yang disahkan."
        "the bluetooth output is confirmed; the microphone in use is not."->"Output Bluetooth disahkan; mikrofon sebenar belum disahkan."
        "the sound comes out over bluetooth, but the microphone is on another device."->"Audio keluar melalui Bluetooth, tetapi mikrofon masih pada peranti lain."
        "android refused the accessory's microphone. check the microphone in use below."->"Android menolak mikrofon aksesori. Semak MIC sebenar di bawah."
        "timeout or output limit"->"Tamat masa atau had output"
        "unsupported or incomplete stream"->"Strim tidak disokong atau tidak lengkap"
        "no engine event / startup timeout"->"Tiada peristiwa engine / tamat masa permulaan"
        else->when{
            key.endsWith(" online")->parts[0].substringBeforeLast(' ')+" dalam talian"
            key.endsWith(" ready")->parts[0].substringBeforeLast(' ')+" sedia"
            else->parts[0]
        }
    }
    return if(parts.size==2)localized+" · "+parts[1] else localized+if(parts[0].endsWith("…"))"…" else ""
}

/** Explicitly protected content (literary surfaces) keeps its own identity. */
internal val LocalAksaraColorCustomization=staticCompositionLocalOf{true}
private fun ordinaryAppearanceInk(color:Color):Boolean = color in listOf(
    AksaraColors.text,AksaraColors.foregroundInk,AksaraColors.muted,
    AksaraUnifiedGlass.primary,AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraUnifiedGlass.highlightInk
)

/** Preserve hue when possible, while keeping foreground ink readable on the active theme. */
internal fun readableAppearanceInk(selected:Color,surface:Color,minimum:Float=4.5f):Color {
    if(AksaraVisualPolicy.contrastRatio(selected,surface)>=minimum)return selected
    val target=if(AksaraVisualPolicy.contrastRatio(Color.Black,surface)>=AksaraVisualPolicy.contrastRatio(Color.White,surface))Color.Black else Color.White
    for(step in 1..20){
        val candidate=androidx.compose.ui.graphics.lerp(selected,target,step/20f)
        if(AksaraVisualPolicy.contrastRatio(candidate,surface)>=minimum)return candidate
    }
    return target
}
/**
 * A colour the person chose. In Liquid Glass the scene behind it is the wallpaper, never the theme's nominal dark
 * background, so the exact swatch is drawn: black stays black. Only a known surface or a flat theme may adjust it.
 */
private fun chosenInk(selected:Color,surface:Color?,minimum:Float):Color =
    if(surface==null&&AksaraThemeState.isDefault)selected else readableAppearanceInk(selected,surface?:AksaraThemeState.background,minimum)
@Composable internal fun uiAccent():Color {
    // Decorative chrome is independent of the font swatch.
    return AksaraThemeState.foreground
}
@Composable internal fun uiIconAccent():Color {
    if(LocalAksaraMotionLocked.current||!LocalAksaraColorCustomization.current)return AksaraThemeState.foreground
    val appearance=LocalAksaraAppearance.current?.state
    // Explicit swatches stay explicit; automatic ink follows the wallpaper/theme.
    val selected=appearance?.takeIf{it.customIconInk}?.iconHex?.let{appearanceColor(it)}
    return selected?.let{chosenInk(it,LocalAksaraSurfaceColor.current,3f)}?:AksaraThemeState.foreground
}

/** Preserve brand/status colors while keeping ordinary icons on the selected ink. */
@Composable internal fun uiCustomIcon(default:Color):Color {
    if(!ordinaryAppearanceInk(default)||LocalAksaraMotionLocked.current||!LocalAksaraColorCustomization.current)return default
    return uiIconAccent()
}

/** Source role colors stay distinct for typography and icon routing; ordinary rendered text follows the wallpaper until a font swatch is chosen. */
internal fun liquidGlassOrdinaryTextInk(ink:Color):Color =
    if(AksaraThemeState.isDefault && ordinaryAppearanceInk(ink)) AksaraThemeState.foreground else ink

/** Resolve only ordinary text roles. Keep semantic and intentionally colored ink intact. */
internal fun resolveAppearanceTextColor(default:Color,hex:String?,surface:Color?=null):Color {
    if(!ordinaryAppearanceInk(default))return default
    val selected=hex?.let(::appearanceColor)
    if(selected!=null)return chosenInk(selected,surface,4.5f)
    // Liquid Glass uses one high-contrast automatic foreground for ordinary roles.
    if(AksaraThemeState.isDefault)return liquidGlassOrdinaryTextInk(default)
    if(AksaraThemeState.isLight)return default
    return when(default) {
        AksaraUnifiedGlass.primary,AksaraColors.text,AksaraColors.foregroundInk,AksaraUnifiedGlass.highlightInk -> AksaraThemeState.foreground
        else -> AksaraThemeState.secondary
    }
}
@Composable internal fun uiTextColor(default:Color):Color {
    val surface=LocalAksaraSurfaceColor.current
    val hex=LocalAksaraAppearance.current?.state?.takeIf{it.customFontInk}?.accentHex
    val target=if(LocalAksaraMotionLocked.current)default else
        resolveAppearanceTextColor(default,if(LocalAksaraColorCustomization.current)hex else null,surface).let { ink ->
            if(AksaraThemeState.isLight)AksaraVisualPolicy.readableNeutralInk(ink,surface?:AksaraThemeState.background) else ink
        }
    return target
}
@Composable internal fun uiExternalStatusTextColor(default:Color):Color =
    resolveAppearanceTextColor(default,LocalAksaraAppearance.current?.state?.takeIf{it.customFontInk}?.accentHex,LocalAksaraSurfaceColor.current)

/** Optical shaders are deferred during the initial frames of a workspace transition. */
internal val LocalWorkspaceOpticsReady=staticCompositionLocalOf { true }
