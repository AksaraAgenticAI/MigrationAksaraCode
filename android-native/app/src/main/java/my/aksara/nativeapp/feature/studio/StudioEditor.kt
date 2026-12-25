package my.aksara.nativeapp.feature.studio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.look.AksaraHome
import my.aksara.nativeapp.core.apps.AppWarmUp
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import my.aksara.nativeapp.feature.dashboard.moduleIntent
import my.aksara.nativeapp.feature.dashboard.moduleResolves

/**
 * What Studio made, opened in Editor in a new project of its own. Editor copies the file into its own storage, so
 * deleting it in Studio later does not break the project. Nothing leaves Aksara.
 */
internal object StudioEditor {
    private const val DAY_MS=86_400_000L
    fun available(context:Context)=moduleResolves(context,DashboardModules.EDITOR_ACTIVITY)

    fun open(context:Context,file:File,mime:String) {
        val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",file)
        AppWarmUp.opened(context,"editor")
        context.startActivity(moduleIntent(context,DashboardModules.EDITOR_ACTIVITY).setAction(Intent.ACTION_EDIT)
            .setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),AksaraHome.fade(context))
    }
    suspend fun open(context:Context,image:Bitmap) {
        val file=withContext(Dispatchers.IO) {
            val folder=File(context.cacheDir,"studio-editor").apply{mkdirs()}
            // Editor has taken its copy of these long ago.
            folder.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>DAY_MS}?.forEach{it.delete()}
            File(folder,"studio-${UUID.randomUUID()}.png").also{file->
                val written=file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
                if(!written){file.delete();throw IOException("Image encoding failed.")}
            }
        }
        open(context,file,"image/png")
    }
}
