package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
            val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            photo.openRead().use { BitmapFactory.decodeStream(it,null,bounds) }
            require(bounds.outWidth>0 && bounds.outHeight>0)
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>512)sample*=2
            photo.openRead().use { BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})?.asImageBitmap() }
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

@Composable internal fun LocalAccountSettings() {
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
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)) {
        AksaraSettingsCluster(readable=true) {
            Column(Modifier.fillMaxWidth().padding(vertical=18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                LocalAccountAvatar(Modifier.size(104.dp))
                AksaraText(account.name,size=22f,line=28f,weight=650)
            }
        }
        AksaraSettingsCluster {
            AksaraSettingsRow(uiLabel("Change Profile Picture","Ubah Gambar Profil"),"camera",{ if(!importing)picker.launch("image/*") })
            AksaraSettingsRow(uiLabel("Change Display Name","Ubah Nama Paparan"),"edit",{ draft=account.name;editing=true })
        }
        if(editing) AksaraSettingsCluster(readable=true) {
          Column(Modifier.padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            BasicTextField(draft,{draft=it.take(64)},Modifier.fillMaxWidth().padding(vertical=8.dp),
                singleLine=true,textStyle=AksaraTypography.style(16f,22f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(uiAccent()))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                AksaraButton(uiLabel("Cancel","Batal"),{editing=false},Modifier.weight(1f))
                AksaraButton(uiLabel("Save","Simpan"),{account.changeName(draft);editing=false},Modifier.weight(1f))
            }
          }
        }
        if(importing) AksaraText(uiLabel("Importing…","Mengimport…"),size=11f)
        if(failed) AksaraText(uiLabel("Unable to import photo","Gagal mengimport gambar"),size=11f)
    }
}

/** The first thing in Settings: whose Aksara this is. */
@Composable internal fun AksaraAccountCard(onClick:()->Unit) {
    val account=LocalAksaraAccount.current
    Row(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick).padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        LocalAccountAvatar(Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            AksaraText(account?.name?:"Developer",size=18f,line=24f,weight=650,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            AksaraText(uiLabel("Account","Akaun"),size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
        }
    }
}
