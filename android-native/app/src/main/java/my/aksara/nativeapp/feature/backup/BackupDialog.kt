package my.aksara.nativeapp.feature.backup

import android.app.Application
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*

/** The two buttons in Privacy. The chat owner is asked for only when one of them is used. */
@Composable internal fun BackupEntry(enabled:Boolean) {
    var making by rememberSaveable{mutableStateOf(false)}
    var chosen by rememberSaveable{mutableStateOf<Uri?>(null)}
    val app=LocalContext.current.applicationContext as Application
    // The process-wide owner that the chat screen itself uses. Another instance would restore behind its back.
    fun owner():BackupActions=ChatRuntimeOwner.model(app).backup
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){chosen=it}
    AksaraSettingsRow(uiLabel("Back up","Buat backup"),"archive",{if(enabled)making=true},uiLabel("One locked file. API keys and sign-ins are not included.","Satu fail berkunci. Kunci API dan log masuk tidak disertakan."))
    AksaraSettingsRow(uiLabel("Restore","Pulihkan"),"history",{if(enabled)runCatching{pick.launch(arrayOf("*/*"))}})
    if(making)BackupMakeDialog(owner()){making=false}
    chosen?.let{file->
        val activity=LocalActivity.current
        BackupRestoreDialog(owner(),file){changed->
            chosen=null
            // Theme, language, wallpaper and name are read when the screen is made.
            if(changed)activity?.recreate()
        }
    }
}

@Composable private fun partLabel(part:BackupPart)=when(part){
    BackupPart.CHAT->"Chat";BackupPart.MEMORY->uiLabel("Memory","Memori");BackupPart.WRITING->uiLabel("Writing","Tulisan")
    BackupPart.SETTINGS->uiLabel("Settings","Tetapan");BackupPart.VOICE_NOTES->"Voice Notes"
}

@Composable internal fun BackupMakeDialog(actions:BackupActions,onDismiss:()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var parts by remember{mutableStateOf(BackupPart.entries.toSet()-BackupPart.VOICE_NOTES)}
    var locking by remember{mutableStateOf(false)}
    var first by remember{mutableStateOf("")};var second by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)};var done by remember{mutableStateOf(false)};var failed by remember{mutableStateOf(false)}
    val inventory by produceState<BackupInventory?>(null){value=runCatching{actions.inventory()}.getOrNull()}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){target->
        if(target!=null&&!busy){
            busy=true;failed=false
            scope.launch{try{actions.write(target,parts,first);done=true;first="";second=""}catch(e:CancellationException){throw e}catch(_:Exception){failed=true}finally{busy=false}}
        }
    }
    BackupSurface(if(locking)uiLabel("Backup passphrase","Kata laluan backup") else "Backup",{if(!busy){if(locking&&!done)locking=false else onDismiss()}}){
        if(done){
            BackupText(uiLabel("Backup saved, then opened again to check it. Keep the file and its passphrase in separate places.","Backup disimpan, kemudian dibuka semula untuk disemak. Simpan fail dan kata laluannya di tempat berasingan."),strong=true)
            if((inventory?.unreadableDrafts?:0)>0&&BackupPart.WRITING in parts)BackupText(uiLabel("Drafts that could not be read and are not in the backup: ","Draf yang tidak dapat dibaca dan tiada dalam backup: ")+inventory?.unreadableDrafts)
            AksaraButton(uiLabel("Done","Selesai"),onDismiss,Modifier.fillMaxWidth(),height=46.dp)
        }else if(!locking){
            BackupText(uiLabel("One locked file. You choose where it is kept.","Satu fail berkunci. Anda pilih tempat simpannya."))
            val has=inventory
            BackupPart.entries.forEach{part->
                val detail=when(part){
                    BackupPart.CHAT->has?.let{"${it.chats} "+uiLabel("conversations, with names and pins","perbualan, dengan nama dan pin")}
                    BackupPart.MEMORY->has?.let{"${it.notes} "+uiLabel("notes","nota")}
                    BackupPart.WRITING->has?.let{"${it.drafts} "+uiLabel("Typewriter drafts","draf Typewriter")}
                    BackupPart.SETTINGS->uiLabel("Theme, language, wallpaper, profile, voice","Tema, bahasa, wallpaper, profil, suara")
                    BackupPart.VOICE_NOTES->has?.let{"${it.voiceNotes} · "+Formatter.formatShortFileSize(context,it.voiceBytes)}
                }.orEmpty()
                BackupChoice(partLabel(part),detail,part in parts){parts=if(part in parts)parts-part else parts+part}
            }
            BackupText(uiLabel("Not included: API keys, sign-ins, sharing consent, Cortex, downloaded books and models, and the data of Mochy, Browser, Warden, Editor and Studio.",
                "Tidak disertakan: kunci API, log masuk, persetujuan perkongsian, Cortex, buku dan model yang dimuat turun, serta data Mochy, Browser, Warden, Editor dan Studio."))
            AksaraButton(uiLabel("Continue","Teruskan"),{locking=true},Modifier.fillMaxWidth().testTag("backup-continue"),height=46.dp,enabled=parts.isNotEmpty()&&has!=null)
        }else{
            BackupText(uiLabel("Without this passphrase nobody can open the file. Use a long sentence that you will remember.","Tanpa kata laluan ini, tiada siapa boleh membuka fail itu. Guna ayat panjang yang mudah diingat."))
            PassphraseField(first,uiLabel("Passphrase","Kata laluan"),!busy,"backup-passphrase"){first=it}
            PassphraseField(second,uiLabel("The same passphrase again","Kata laluan yang sama sekali lagi"),!busy,"backup-passphrase-again"){second=it}
            val short=first.length<BackupKey.MIN_PASSPHRASE
            if(first.isNotEmpty()&&short)BackupText(uiLabel("At least ${BackupKey.MIN_PASSPHRASE} characters.","Sekurang-kurangnya ${BackupKey.MIN_PASSPHRASE} aksara."))
            else if(second.isNotEmpty()&&first!=second)BackupText(uiLabel("The two are not the same yet.","Kedua-duanya belum sama."))
            BackupText(uiLabel("If you forget it, this backup cannot be opened again. There is no other way in.","Jika terlupa, backup ini tidak boleh dibuka lagi. Tiada jalan lain."),strong=true)
            if(failed)BackupText(uiLabel("The backup was not saved. Your data is unchanged; try another place.","Backup tidak disimpan. Data anda tidak berubah; cuba tempat lain."),error=true)
            AksaraButton(if(busy)uiLabel("Saving and checking…","Menyimpan dan menyemak…") else uiLabel("Save the file","Simpan fail"),
                {runCatching{save.launch("aksara-"+java.time.LocalDate.now()+".aksara")}.onFailure{failed=true}},Modifier.fillMaxWidth().testTag("backup-save"),height=46.dp,enabled=!busy&&!short&&first==second)
        }
    }
}

@Composable internal fun BackupRestoreDialog(actions:BackupActions,file:Uri,onDismiss:(settingsChanged:Boolean)->Unit) {
    val scope=rememberCoroutineScope()
    var passphrase by remember{mutableStateOf("")}
    var backup by remember{mutableStateOf<OpenedBackup?>(null)}
    var replace by remember{mutableStateOf(false)};var confirm by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)};var problem by remember{mutableStateOf<BackupProblem?>(null)};var failed by remember{mutableStateOf(false)}
    var done by remember{mutableStateOf<Boolean?>(null)}
    DisposableEffect(Unit){onDispose{backup?.close()}}
    fun run(work:suspend()->Unit){
        if(busy)return
        busy=true;failed=false;problem=null
        scope.launch{try{work()}catch(e:CancellationException){throw e}catch(e:BackupException){problem=e.problem}catch(_:Exception){failed=true}finally{busy=false}}
    }
    BackupSurface(uiLabel("Restore a backup","Pulihkan backup"),{if(!busy)onDismiss(done!=null&&replace)}){
        val opened=backup
        when{
            done!=null->{
                BackupText(uiLabel("Restored.","Sudah dipulihkan."),strong=true)
                if(done==false)BackupText(uiLabel("The names and pins of conversations could not be restored; this phone's own list was kept.","Nama dan pin perbualan tidak dapat dipulihkan; senarai telefon ini dikekalkan."))
                BackupText(uiLabel("Sign in to your providers again; keys are never part of a backup.","Log masuk semula ke provider anda; kunci tidak pernah dimasukkan dalam backup."))
                AksaraButton(uiLabel("Done","Selesai"),{onDismiss(replace)},Modifier.fillMaxWidth(),height=46.dp)
            }
            opened==null->{
                BackupText(uiLabel("Type the passphrase of this backup. Nothing changes yet; you see what is inside first.","Taip kata laluan backup ini. Belum ada yang berubah; anda lihat isinya dahulu."))
                PassphraseField(passphrase,uiLabel("Passphrase","Kata laluan"),!busy,"restore-passphrase"){passphrase=it}
                problem?.let{BackupText(backupProblemText(it),error=true)}
                if(failed)BackupText(uiLabel("The file could not be read. Nothing was changed.","Fail tidak dapat dibaca. Tiada apa-apa yang berubah."),error=true)
                AksaraButton(if(busy)uiLabel("Reading and checking…","Membaca dan menyemak…") else uiLabel("Open","Buka"),{run{
                    val next=actions.open(file,passphrase);backup=next;passphrase="";replace=actions.isEmpty()
                }},Modifier.fillMaxWidth().testTag("restore-open"),height=46.dp,enabled=!busy&&passphrase.isNotEmpty())
            }
            else->{
                val content=opened.content
                BackupText(uiLabel("Made ","Dibuat ")+DateFormat.getDateTimeInstance(DateFormat.LONG,DateFormat.SHORT).format(Date(content.created)))
                BackupPart.entries.filter{it in content.parts}.forEach{part->
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        AksaraText(partLabel(part),Modifier.weight(1f),size=14f,line=20f)
                        AksaraText(when(part){BackupPart.CHAT->"${content.sessions.size}";BackupPart.MEMORY->"${content.notes}";BackupPart.WRITING->"${content.drafts.size}"
                            BackupPart.SETTINGS->uiLabel("Yes","Ada");BackupPart.VOICE_NOTES->"${content.voiceNotes}"},size=14f,line=20f,weight=600)
                    }
                }
                BackupChoice(uiLabel("Merge","Gabung"),uiLabel("Keeps everything on this phone, settings included, and adds what is missing.","Kekalkan semua dalam telefon ini, termasuk tetapan, dan tambah yang belum ada."),!replace){if(!busy){replace=false;confirm=false}}
                BackupChoice(uiLabel("Replace all","Ganti semua"),uiLabel("The parts listed above are replaced by those in the backup.","Bahagian di atas diganti dengan yang ada dalam backup."),replace){if(!busy){replace=true;confirm=false}}
                if(confirm)BackupText(uiLabel("What this phone has now in those parts will be gone. This cannot be undone.","Apa yang ada dalam telefon ini untuk bahagian itu akan hilang. Ini tidak boleh dibatalkan."),error=true)
                if(failed||problem!=null)BackupText(uiLabel("The backup was not restored. Close Aksara's other work and check the free storage, then try again.","Backup tidak dipulihkan. Tamatkan kerja lain dalam Aksara dan semak ruang storan, kemudian cuba lagi."),error=true)
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    AksaraButton(uiLabel("Cancel","Batal"),{onDismiss(false)},Modifier.weight(1f),height=46.dp,enabled=!busy)
                    AksaraButton(if(busy)uiLabel("Restoring…","Memulihkan…") else if(confirm)uiLabel("Replace","Ganti") else uiLabel("Restore","Pulihkan"),{
                        if(replace&&!confirm)scope.launch{if(runCatching{actions.isEmpty()}.getOrDefault(false))run{done=actions.restore(opened,true)} else confirm=true}
                        else run{done=actions.restore(opened,replace)}
                    },Modifier.weight(1f).testTag("restore-apply"),height=46.dp,enabled=!busy)
                }
            }
        }
    }
}

@Composable private fun BackupSurface(title:String,onBack:()->Unit,content:@Composable ColumnScope.()->Unit) {
    AksaraNativeGlassDialog(onBack){
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(10.dp)){
                AksaraDialogHeader(title,onBack)
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
            }
        }
    }
}
@Composable internal fun backupProblemText(problem:BackupProblem)=when(problem){
    BackupProblem.NOT_A_BACKUP->uiLabel("This is not an Aksara backup.","Ini bukan backup Aksara.")
    BackupProblem.WRONG_PASSPHRASE->uiLabel("The passphrase is wrong, or the file is damaged. Nothing was changed.","Kata laluan salah, atau fail ini rosak. Tiada apa-apa yang berubah.")
    BackupProblem.DAMAGED->uiLabel("The file is damaged or incomplete. Nothing was changed.","Fail ini rosak atau tidak lengkap. Tiada apa-apa yang berubah.")
    BackupProblem.NEWER_VERSION->uiLabel("This backup is from a newer Aksara. Update the app first.","Backup ini daripada Aksara yang lebih baharu. Kemas kini aplikasi dahulu.")
}
@Composable internal fun BackupText(text:String,strong:Boolean=false,error:Boolean=false)=AksaraText(text,Modifier.semantics{if(error||strong)liveRegion=LiveRegionMode.Polite},
    size=13f,line=19f,color=if(error)AksaraSemanticColour.error else if(strong)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)

@Composable private fun BackupChoice(title:String,detail:String,selected:Boolean,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).aksaraGlobalSelectionRow(selected,true,onClick).padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            AksaraText(title,size=14f,line=20f,weight=600)
            if(detail.isNotEmpty())AksaraText(detail,size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
        }
        if(selected)AksaraIcon("confirm",Modifier.size(18.dp),AksaraUnifiedGlass.primary)
    }
}
@Composable internal fun PassphraseField(value:String,label:String,enabled:Boolean,tag:String,onValue:(String)->Unit) {
    ProtectSensitiveCapture(value.isNotEmpty())
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=50.dp),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        BasicTextField(value,{onValue(it.take(500))},Modifier.fillMaxWidth().padding(14.dp).testTag(tag).semantics{contentDescription=label},enabled=enabled,singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),visualTransformation=PasswordVisualTransformation(),
            textStyle=AksaraTypography.style(15f,22f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(AksaraUnifiedGlass.primary),
            decorationBox={inner->Box{if(value.isEmpty())AksaraText(label,size=15f,line=22f,color=AksaraUnifiedGlass.muted);inner()}})
    }
}
