package my.aksara.nativeapp.feature.chat

import android.content.SharedPreferences
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable internal fun SaraDayReminderSection(){
    val context=LocalContext.current.applicationContext
    val settings=remember(context){SaraDayReminders(context)}
    var revision by remember{mutableIntStateOf(0)}
    var failed by remember{mutableStateOf(false)}
    DisposableEffect(settings){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,_->revision++}
        settings.observe(listener)
        onDispose{settings.unobserve(listener)}
    }
    val enabled=remember(revision){SaraDayReminder.values().associateWith{settings.enabled(it)}}
    val calendarEnabled=remember(revision){SaraCalendarProjection.enabled(context)}
    val calendarPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        failed=!granted||!SaraCalendarProjection.setEnabled(context,true);revision++
    }
    var pending by remember{mutableStateOf<SaraDayReminder?>(null)}
    val notificationPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        pending?.let{settings.setNotify(it,granted)}
        pending=null
    }
    AksaraText(uiLabel("Reminders","Peringatan"),size=14f,weight=600)
    AksaraText(uiLabel("Only while Aksara is open and idle. Quiet hours: 11 PM–7 AM.","Hanya ketika Aksara terbuka dan tidak sibuk. Waktu senyap: 11 malam–7 pagi."),size=11f,line=16f)
    SaraDayReminder.values().forEach{kind->
        val label=when(kind){
            SaraDayReminder.HYDRATION->uiLabel("Water · every 2 hours","Air · setiap 2 jam")
            SaraDayReminder.BREAK->uiLabel("Break · every 50 min","Rehat · setiap 50 min")
            SaraDayReminder.WORK_STOP->uiLabel("Finish work · 6 PM","Tamat kerja · 6 petang")
            SaraDayReminder.CHECKIN->uiLabel("Check-in · 7 PM","Semakan diri · 7 malam")
            SaraDayReminder.BEDTIME->uiLabel("Wind down · 10 PM","Bersedia tidur · 10 malam")
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText(label,Modifier.weight(1f),size=12f)
            val on=enabled[kind]==true
            AksaraButton(if(on)uiLabel("On","Aktif")else uiLabel("Off","Tidak aktif"),{
                failed=!settings.setEnabled(kind,!on);revision++
            },height=34.dp,size=11f)
        }
        if(enabled[kind]==true){
            val notify=settings.notifyEnabled(kind)
            AksaraButton(if(notify)uiLabel("Turn off notification","Matikan pemberitahuan") else uiLabel("Also notify on Android","Maklumkan juga pada Android"),{
                if(!notify&&android.os.Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                    pending=kind
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }else settings.setNotify(kind,!notify)
            },Modifier.fillMaxWidth(),height=38.dp,size=11f,enabled=pending==null)
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(uiLabel("Calendar · 30 min before events","Kalendar · 30 min sebelum acara"),Modifier.weight(1f),size=12f)
        AksaraButton(if(calendarEnabled)uiLabel("On","Aktif")else uiLabel("Off","Tidak aktif"),{
            if(calendarEnabled){failed=!SaraCalendarProjection.setEnabled(context,false);revision++}
            else if(SaraCalendarProjection.permitted(context)){failed=!SaraCalendarProjection.setEnabled(context,true);revision++}
            else calendarPermission.launch(Manifest.permission.READ_CALENDAR)
        },height=34.dp,size=11f)
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        AksaraText(uiLabel("Quiet Hours","Waktu Senyap"),size=12f)
        AksaraText(uiLabel("11 PM–7 AM","11 malam–7 pagi"),size=12f,color=AksaraUnifiedGlass.secondary)
    }
    if(calendarEnabled)AksaraButton(uiLabel("View calendar","Lihat kalendar"),{failed=!SaraCalendarProjection.openSchedule(context)},Modifier.fillMaxWidth(),height=36.dp)
    if(failed)AksaraText(uiLabel("Could not save reminder settings.","Tetapan peringatan gagal disimpan."),size=11f,color=AksaraSemanticColour.error)
}
