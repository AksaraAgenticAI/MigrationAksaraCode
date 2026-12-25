package my.aksara.nativeapp.core.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import my.aksara.look.AksaraLook
import my.aksara.nativeapp.R
import my.aksara.nativeapp.feature.chat.wallpaperResource

/**
 * The saved theme and wallpaper, for the integrated apps, which run in processes of their own. A live wallpaper is shown
 * as its artwork and a video as its first frame. Nothing is written here: the appearance has one owner, Aksara's main
 * process.
 */
internal fun integratedLook(context:Context):AksaraLook {
    // Another process changes this file. Without this mode Android keeps the values it read first.
    @Suppress("DEPRECATION")
    val prefs=context.getSharedPreferences("aksara_appearance_v1",Context.MODE_MULTI_PROCESS)
    val wallpaper=migratedWallpaperId(prefs.getString("wallpaper",null))?:fallbackWallpaperId
    val file=when(wallpaper){
        "custom"->File(context.filesDir,"aksara_wallpaper.jpg")
        "video"->File(context.filesDir,"aksara_wallpaper_video.jpg")
        else->null
    }?.takeIf{it.isFile}
    return AksaraLook(
        theme=when(prefs.getString("theme","default")){
            "light"->AksaraLook.Theme.LIGHT
            "dark"->AksaraLook.Theme.DARK
            else->AksaraLook.Theme.GLASS
        },
        wallpaperKey=if(file==null)wallpaper else "$wallpaper-${file.lastModified()}",
        font=R.font.inter_variable,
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
