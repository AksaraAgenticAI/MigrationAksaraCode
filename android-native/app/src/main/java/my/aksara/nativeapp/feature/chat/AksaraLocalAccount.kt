package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import java.io.File

internal fun localDisplayName(value:String):String = value.trim().take(64).ifBlank { "Developer" }

internal val LocalAksaraAccount = staticCompositionLocalOf<AksaraLocalAccount?> { null }

/** Local presentation identity. Never added to the model request or archived message. */
internal class AksaraLocalAccount(context:Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("aksara_local_account_v1", Context.MODE_PRIVATE)
    private val photo = AtomicFile(File(app.filesDir,"aksara_local_avatar.jpg"))
    var name by mutableStateOf(localDisplayName(prefs.getString("display_name","Developer") ?: "Developer"))
        private set
    var avatar by mutableStateOf<ImageBitmap?>(null)
        private set
    private var pictureRevision=0
    suspend fun restorePicture() {
        val revision=pictureRevision
        val restored=withContext(Dispatchers.IO) { runCatching {
            photo.openRead().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull() }
        if(revision==pictureRevision) avatar=restored
    }
    fun changeName(value:String) {
        val clean = localDisplayName(value)
        prefs.edit().putString("display_name",clean).apply()
        name = clean
    }
    suspend fun changePicture(uri:Uri):Boolean {
        val updated = withContext(Dispatchers.IO) {
            runCatching {
                val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,bounds) }
                require(bounds.outWidth>0 && bounds.outHeight>0)
                var sample=1
                while(maxOf(bounds.outWidth,bounds.outHeight)/sample>512) sample*=2
                val decoded=app.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply { inSampleSize=sample })
                } ?: error("Invalid image")
                val side=minOf(decoded.width,decoded.height)
                val square=Bitmap.createBitmap(decoded,(decoded.width-side)/2,(decoded.height-side)/2,side,side)
                val scaled=Bitmap.createScaledBitmap(square,256,256,true)
                val stream=photo.startWrite()
                try {
                    check(scaled.compress(Bitmap.CompressFormat.JPEG,90,stream))
                    photo.finishWrite(stream)
                } catch(e:Exception) { photo.failWrite(stream); throw e }
                scaled.asImageBitmap()
            }.getOrNull()
        } ?: return false
        pictureRevision++
        avatar=updated
        return true
    }
}

@Composable internal fun LocalAccountAvatar(modifier:Modifier=Modifier) {
    val account=LocalAksaraAccount.current
    val bitmap=account?.avatar
    Box(modifier.clip(CircleShape),contentAlignment=Alignment.Center) {
        if(bitmap!=null) Image(bitmap,contentDescription=null,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else AksaraIcon("user",Modifier.fillMaxSize(.85f),AksaraUnifiedGlass.primary)
    }
}

@Composable internal fun LocalAccountSettings(onSaraAssistant:(()->Unit)?=null) {
    val account=LocalAksaraAccount.current ?: return
    val scope=rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(account.name) }
    var importing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null&&!importing) {
            importing=true
            scope.launch {
                try { failed=!account.changePicture(uri) } finally { importing=false }
            }
        }
    }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        LocalAccountAvatar(Modifier.size(72.dp))
        AksaraText(account.name,size=17f,weight=600)
        AksaraSettingsCluster {
            AksaraSettingsRow(uiLabel("Change Profile Picture","Ubah Gambar Profil"),"person-outline",{ if(!importing)picker.launch("image/*") })
            AksaraSettingsRow(uiLabel("Change Display Name","Ubah Nama Paparan"),"edit",{ draft=account.name;editing=true })
            onSaraAssistant?.let{open->AksaraSettingsRow("Sara Assistant","sara-assistant",open,navigationInk=true)}
        }
        if(editing) {
            BasicTextField(draft,{draft=it.take(64)},Modifier.fillMaxWidth().padding(8.dp),
                singleLine=true,textStyle=AksaraTypography.style(14f,20f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(uiAccent()))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                AksaraButton(uiLabel("Cancel","Batal"),{editing=false},Modifier.weight(1f))
                AksaraButton(uiLabel("Save","Simpan"),{account.changeName(draft);editing=false},Modifier.weight(1f))
            }
        }
        if(importing) AksaraText(uiLabel("Importing…","Mengimport…"),size=11f)
        if(failed) AksaraText(uiLabel("Unable to import photo","Gagal mengimport gambar"),size=11f)
    }
}

/** Shared account entry; the existing CompositionLocal is the only profile owner. */
@Composable internal fun AksaraAccountEntry(onClick:()->Unit) {
    val account=LocalAksaraAccount.current
    AksaraSettingsAlignedRow(uiLabel("Account","Akaun"),onClick,value=account?.name?:"Developer"){
        if(account?.avatar!=null) LocalAccountAvatar(Modifier.size(20.dp))
        else AksaraIcon("user",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
    }
}
