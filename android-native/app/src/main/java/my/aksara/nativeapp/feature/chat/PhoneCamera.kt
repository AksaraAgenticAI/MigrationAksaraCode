package my.aksara.nativeapp.feature.chat

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.AksaraPermissions
import my.aksara.nativeapp.core.design.backgroundUiLabel

private const val FOLDER="camera"

/**
 * One photo from the phone's own camera app. The picture lives in the app cache only until it is attached.
 * Android refuses to open the camera app for an application that declares CAMERA without holding it, and Warden's QR
 * scanner declares it, so the permission is asked for here.
 */
@Composable internal fun rememberPhoneCamera(onError:(String)->Unit,onPhoto:(Uri)->Unit):()->Unit {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    // Saved, because Android may end this process while the camera app is in front.
    var waiting by rememberSaveable{mutableStateOf<String?>(null)}
    val capture=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo=waiting?.let(Uri::parse)
        waiting=null
        if(photo!=null)if(taken)onPhoto(photo) else releaseCameraPhotos(context,listOf(photo))
    }
    return {
        scope.launch {
            if(!AksaraPermissions.request(context,AksaraPermission.CAMERA,explicit=true)) {
                onError(backgroundUiLabel(context,"Allow the camera to take a photo.","Benarkan kamera untuk ambil gambar."))
                return@launch
            }
            val photo=newCameraPhoto(context)
            waiting=photo.toString()
            try { capture.launch(photo) } catch(_:ActivityNotFoundException) {
                waiting=null
                onError(backgroundUiLabel(context,"No camera app is available.","Tiada aplikasi kamera pada telefon ini."))
            }
        }
    }
}

internal fun newCameraPhoto(context:Context):Uri {
    val folder=File(context.cacheDir,FOLDER).apply{mkdirs()}
    return FileProvider.getUriForFile(context,"${context.packageName}.autonomous.files",File(folder,"Photo-${UUID.randomUUID().toString().take(8)}.jpg"))
}

/** Deletes only photos taken here; anything picked from the gallery or a document app is left alone. */
internal fun releaseCameraPhotos(context:Context,uris:List<Uri>) {
    uris.filter { uri ->
        uri.scheme=="content"&&uri.authority=="${context.packageName}.autonomous.files"&&
            uri.pathSegments.size==2&&uri.pathSegments.first()==FOLDER
    }.distinct().forEach { uri -> runCatching{context.contentResolver.delete(uri,null,null)} }
}
