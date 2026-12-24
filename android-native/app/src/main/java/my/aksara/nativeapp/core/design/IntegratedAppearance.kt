package my.aksara.nativeapp.core.design

import acr.browser.lightning.aksara.BrowserLook
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import my.aksara.nativeapp.R
import my.aksara.nativeapp.feature.chat.wallpaperResource
import net.newpipe.app.aksara.StreamLook

/**
 * The saved theme and wallpaper, for the browser and Stream, which run in processes of their own. A live wallpaper is
 * shown as its artwork and a video as its first frame. Nothing is written here: the appearance has one owner, Aksara's
 * main process.
 */
private class SavedAppearance(val theme:String?,val wallpaperKey:String,val loadWallpaper:()->Bitmap?)
private fun savedAppearance(context:Context):SavedAppearance {
    // Another process changes this file. Without this mode Android keeps the values it read first.
    @Suppress("DEPRECATION")
    val prefs=context.getSharedPreferences("aksara_appearance_v1",Context.MODE_MULTI_PROCESS)
    val wallpaper=migratedWallpaperId(prefs.getString("wallpaper",null))?:"the_art_of_returning"
    val file=when(wallpaper){
        "custom"->File(context.filesDir,"aksara_wallpaper.jpg")
        "video"->File(context.filesDir,"aksara_wallpaper_video.jpg")
        else->null
    }?.takeIf{it.isFile}
    return SavedAppearance(prefs.getString("theme","default"),
        if(file==null)wallpaper else "$wallpaper-${file.lastModified()}"){decodeWallpaper(context,wallpaper,file)}
}
internal fun browserLook(context:Context)=savedAppearance(context).let{saved->
    BrowserLook(
        theme=when(saved.theme){
            "light"->BrowserLook.Theme.LIGHT
            "dark"->BrowserLook.Theme.DARK
            else->BrowserLook.Theme.GLASS
        },
        wallpaperKey=saved.wallpaperKey,
        font=R.font.inter_variable,
        loadWallpaper=saved.loadWallpaper,
    )
}
internal fun streamLook(context:Context)=savedAppearance(context).let{saved->
    StreamLook(
        theme=when(saved.theme){
            "light"->StreamLook.Theme.LIGHT
            "dark"->StreamLook.Theme.DARK
            else->StreamLook.Theme.GLASS
        },
        wallpaperKey=saved.wallpaperKey,
        font=R.font.inter_variable,
        loadWallpaper=saved.loadWallpaper,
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
