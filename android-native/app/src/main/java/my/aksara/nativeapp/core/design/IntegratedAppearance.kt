package my.aksara.nativeapp.core.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import my.aksara.look.AksaraLook
import my.aksara.nativeapp.R
import my.aksara.nativeapp.feature.chat.wallpaperResource

/** Only static artwork is used. Read a presentation-only snapshot from the main process owner; no cross-process preference cache is authoritative. */
internal fun integratedLook(context:Context):AksaraLook {
    val photo=File(context.filesDir,"aksara_wallpaper.jpg")
    val snapshot=runCatching {
        context.contentResolver.call(android.net.Uri.parse("content://${context.packageName}.appearance"),"snapshot",null,null)
    }.getOrNull() ?: run {
        // Compatibility fallback only if the main process provider cannot be reached.
        @Suppress("DEPRECATION")
        appearanceSnapshot(context.getSharedPreferences("aksara_appearance_v1",Context.MODE_MULTI_PROCESS),photo)
    }
    val wallpaper=snapshot.getString("wallpaper")?.takeIf{wallpaperSupported(it,photo)}?:defaultWallpaperId
    val file=photo.takeIf{wallpaper=="custom"&&it.isFile}
    return AksaraLook(
        theme=when(snapshot.getString("theme")) {
            "light"->AksaraLook.Theme.LIGHT
            "default"->AksaraLook.Theme.GLASS
            else->AksaraLook.Theme.DARK
        },
        darkGlassInk=snapshot.getBoolean("darkGlassInk"),
        wallpaperLuminanceKnown=snapshot.getBoolean("luminanceKnown"),
        textArgb=snapshot.getInt("textArgb"),
        iconArgb=snapshot.getInt("iconArgb"),
        customTextInk=snapshot.getBoolean("customFontInk"),
        customIconInk=snapshot.getBoolean("customIconInk"),
        wallpaperKey=wallpaperInkKey(wallpaper,photo),
        font=R.font.inter_variable,
        headingFont=R.font.inter_variable,
        loadWallpaper={decodeWallpaper(context,wallpaper,file)},
    )
}
private fun decodeWallpaper(context:Context,wallpaper:String,file:File?):Bitmap? = runCatching {
    fun decode(options:BitmapFactory.Options)=if(file!=null)BitmapFactory.decodeFile(file.absolutePath,options)
        else BitmapFactory.decodeResource(context.resources,wallpaperResource(wallpaper),options)
    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true;inScaled=false}
    decode(bounds)
    var sample=1
    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2400)sample*=2
    decode(BitmapFactory.Options().apply{inSampleSize=sample;inScaled=false})
}.getOrNull()
