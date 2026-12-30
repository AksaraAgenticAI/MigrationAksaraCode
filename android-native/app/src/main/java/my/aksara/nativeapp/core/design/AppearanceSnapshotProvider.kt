package my.aksara.nativeapp.core.design

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import androidx.compose.ui.graphics.toArgb
import java.io.File

/** Same-UID read-only view of the one main-process preference owner. This is not a second settings store. */
class AppearanceSnapshotProvider : ContentProvider() {
    override fun onCreate():Boolean = true
    override fun call(method:String,arg:String?,extras:Bundle?):Bundle? {
        check(Binder.getCallingUid()==Process.myUid()) {"Appearance snapshot is local to Aksara"}
        if(method!="snapshot")return null
        val owner=context?:return null
        my.aksara.nativeapp.feature.backup.RestoreRecovery.start(owner)
        my.aksara.nativeapp.feature.backup.RestoreRecovery.requireReady()
        return appearanceSnapshot(owner.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE),
            File(owner.filesDir,"aksara_wallpaper.jpg"))
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor? = null
    override fun getType(uri:Uri):String? = null
    override fun insert(uri:Uri,values:ContentValues?):Uri? = null
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int = 0
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int = 0
}

/** Only presentation data; no account, runtime or credential fields cross the process boundary. */
internal fun appearanceSnapshot(prefs:SharedPreferences,photo:File):Bundle {
    val values=prefs.all // one atomic SharedPreferences snapshot, not a mixed sequence of getters
    val theme=resolvedAppearanceTheme(values["theme"] as? String)
    val wallpaper=migratedWallpaperId(values["wallpaper"] as? String)?.takeIf{wallpaperSupported(it,photo)}?:defaultWallpaperId
    val luminance=cachedWallpaperLuminance(values,wallpaper,photo)
    val fontInk=storedAppearanceInk(values,"accent","custom_font_ink")
    val iconInk=storedAppearanceInk(values,"icon","custom_icon_ink")
    return Bundle().apply {
        putString("theme",theme);putString("wallpaper",wallpaper)
        putBoolean("darkGlassInk",luminance>=.30f)
        putBoolean("luminanceKnown",hasCachedWallpaperLuminance(values,wallpaper,photo))
        putInt("textArgb",appearanceForegroundForTheme(theme,luminance,fontInk,4.5f).toArgb())
        putInt("iconArgb",appearanceForegroundForTheme(theme,luminance,iconInk,3f).toArgb())
        putBoolean("customFontInk",fontInk.second);putBoolean("customIconInk",iconInk.second)
    }
}
