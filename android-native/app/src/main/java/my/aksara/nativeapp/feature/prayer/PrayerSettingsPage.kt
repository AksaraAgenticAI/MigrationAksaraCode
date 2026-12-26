package my.aksara.nativeapp.feature.prayer

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.AksaraPermissions
import my.aksara.nativeapp.AksaraWidgetSnapshot
import my.aksara.nativeapp.WidgetPrayer
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.today.TodayRepository
import my.aksara.nativeapp.feature.today.todayLocation

private fun clock(time:String):String=runCatching{LocalTime.parse(time).let{"%d:%02d".format((it.hour+11)%12+1,it.minute)}}.getOrDefault(time)

/** Prayer times, how each one is announced, the azan and the way to the qibla. */
@Composable internal fun PrayerSettingsPage(onQibla:()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var choice by remember{mutableStateOf(PrayerAlarms.choice(context))}
    var timetable by remember{mutableStateOf(AksaraWidgetSnapshot.prayer(context))}
    var manual by remember{mutableStateOf(AksaraWidgetSnapshot.manualZone(context))}
    var now by remember{mutableStateOf(ZonedDateTime.now())}
    var loading by remember{mutableStateOf(false)}
    var zoneOpen by rememberSaveable{mutableStateOf(false)}
    var notice by remember{mutableStateOf("")}
    var recordings by remember{mutableIntStateOf(0)}
    LaunchedEffect(Unit){while(true){delay(60_000L-System.currentTimeMillis()%60_000L);now=ZonedDateTime.now()}}
    suspend fun load(){
        loading=true
        try{
            val repository=TodayRepository(context);val zone=AksaraWidgetSnapshot.manualZone(context)
            val feed=if(zone!=null)repository.prayerByZone(zone) else todayLocation(context)?.let{repository.prayer(it)}
            feed?.value?.let{AksaraWidgetSnapshot.publishPrayer(context,it)}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){ /* The stored timetable stays; the page says when there is none. */ }
        finally{timetable=AksaraWidgetSnapshot.prayer(context);loading=false}
    }
    LaunchedEffect(Unit){load()}
    fun save(next:PrayerChoice){choice=next;AksaraFeedback.play(context,AksaraSound.TOGGLE);PrayerAlarms.save(context,next)}
    fun ask()=AksaraPermissions.offerNotifications(context)
    val today=timetable?.at(now)

    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
        if(today==null)AksaraSettingsCluster(readable=true){
            AksaraSettingsLine(if(loading)uiLabel("Getting the timetable…","Mendapatkan jadual…") else uiLabel("No timetable yet","Belum ada jadual"),"prayer-times",
                uiLabel("Allow location, or type your JAKIM zone below.","Benarkan lokasi, atau taip zon JAKIM di bawah."))
            if(!loading)AksaraSettingsRow(uiLabel("Allow Location","Benarkan Lokasi"),"location",{scope.launch{if(AksaraPermissions.request(context,AksaraPermission.LOCATION,explicit=true))load()}})
        } else today.next?.let{next->
            AksaraSettingsCluster(readable=true){
                Column(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    AksaraText(next.name,size=15f,line=20f,weight=600)
                    AksaraText(clock(next.time),size=44f,line=50f,weight=700,tabularNums=true)
                    AksaraText(remaining(Duration.between(now,next.at).toMinutes()+1),size=14f,line=20f)
                    val before=today.today.map{LocalTime.parse(it)}.lastOrNull{next.at.toLocalDate().isAfter(now.withZoneSameInstant(WidgetPrayer.malaysia).toLocalDate())||it.isBefore(next.at.toLocalTime())}
                    if(before!=null){
                        val length=Math.floorMod(Duration.between(before,next.at.toLocalTime()).toMinutes(),1440L).coerceAtLeast(1)
                        val part=(1f-Duration.between(now,next.at).toMinutes().toFloat()/length).coerceIn(.02f,1f)
                        val ink=uiTextColor(AksaraUnifiedGlass.primary)
                        Box(Modifier.padding(top=8.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(ink.copy(alpha=.24f))){Box(Modifier.fillMaxWidth(part).fillMaxHeight().clip(CircleShape).background(ink))}
                    }
                }
            }
        }
        AksaraSettingsCluster(readable=true){
            AksaraSettingsSwitch(uiLabel("Prayer notifications","Notifikasi waktu solat"),choice.enabled,{on->if(on)ask();save(choice.copy(enabled=on))},icon="notification")
            WidgetPrayer.names.forEachIndexed{index,name->
                Row(Modifier.fillMaxWidth().heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    AksaraText(today?.today?.getOrNull(index)?.let(::clock)?:"–:–",Modifier.widthIn(min=48.dp),size=16f,line=21f,weight=650,tabularNums=true)
                    AksaraText(name,Modifier.weight(1f),size=15f,line=20f,weight=550)
                    if(choice.enabled)AksaraCompactControl(modeName(choice.modes[index])){
                        val ways=PrayerMode.entries.filter{it!=PrayerMode.AZAN||PrayerAlarms.azanFor(context,index)!=null}
                        save(choice.with(index,ways[(ways.indexOf(choice.modes[index])+1)%ways.size]))
                    }
                }
            }
            if(choice.enabled)AksaraSettingsSwitch(uiLabel("Early reminder","Ingatkan awal"),choice.early,{save(choice.copy(early=it))},icon="timer",note=uiLabel("$EARLY_MINUTES minutes before each prayer","$EARLY_MINUTES minit sebelum masuk waktu"))
        }
        AksaraSettingsCluster(readable=true){
            key(recordings){
                AzanRow(false){done->recordings++;if(done){notice="";save(choice.copy(modes=choice.modes.mapIndexed{i,mode->if(i>0&&mode==PrayerMode.SOUND)PrayerMode.AZAN else mode}))}else notice=AZAN_FAILED}
                AzanRow(true){done->recordings++;if(done){notice="";save(choice.with(0,PrayerMode.AZAN))}else notice=AZAN_FAILED}
            }
            AksaraSettingsRow(uiLabel("Test","Uji sekarang"),"play",{
                ask()
                val index=timetable?.at(ZonedDateTime.now())?.next?.index?:3
                val mode=choice.modes[index].takeUnless{it==PrayerMode.OFF}?:PrayerMode.SOUND
                PrayerAlarms.announce(context.applicationContext,index,false,mode,ZonedDateTime.now())
            },uiLabel("Shows and sounds just as at the next prayer","Rupa dan bunyi sama seperti waktu seterusnya"))
        }
        if(notice==AZAN_FAILED)AksaraText(uiLabel("This file cannot be used. Choose an audio file up to 40 MB.","Fail ini tidak boleh digunakan. Pilih fail audio sehingga 40 MB."),Modifier.padding(horizontal=16.dp),size=13f,line=19f)
        AksaraSettingsCluster(readable=true){
            AksaraSettingsRow(uiLabel("JAKIM Zone","Zon JAKIM"),"location",{zoneOpen=!zoneOpen},listOfNotNull(timetable?.zone,if(manual==null)uiLabel("Automatic","Automatik") else uiLabel("Chosen by you","Pilihan sendiri")).joinToString(" · "))
            if(zoneOpen)ZoneEditor(manual){zone->
                context.getSharedPreferences("aksara_today_prayer_zone",Context.MODE_PRIVATE).edit().apply{if(zone==null)remove("manual_zone") else putString("manual_zone",zone)}.apply()
                manual=zone;zoneOpen=false;scope.launch{load()}
            }
            AksaraSettingsRow(uiLabel("Qibla","Kiblat"),"browser",onQibla,uiLabel("Direction to the Kaaba","Arah ke Kaabah"))
        }
    }
}
private const val AZAN_FAILED="azan"

@Composable private fun modeName(mode:PrayerMode)=when(mode){
    PrayerMode.AZAN->"Azan";PrayerMode.SOUND->uiLabel("Short sound","Bunyi pendek");PrayerMode.SILENT->uiLabel("Silent","Senyap");PrayerMode.OFF->uiLabel("Off","Mati")
}
@Composable private fun remaining(minutes:Long):String {
    val hours=minutes/60;val rest=minutes%60
    return if(uiLabel("en","ms")=="en")"In "+listOfNotNull("$hours h".takeIf{hours>0},"$rest min".takeIf{rest>0||hours==0L}).joinToString(" ")
        else "Lagi "+listOfNotNull("$hours jam".takeIf{hours>0},"$rest minit".takeIf{rest>0||hours==0L}).joinToString(" ")
}

/** Aksara ships no recording of its own; the person's own file is copied and stays on the phone. */
@Composable private fun AzanRow(subuh:Boolean,onDone:(Boolean)->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    val has=remember{PrayerAlarms.azan(context,subuh).isFile}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri:Uri?->
        if(uri!=null&&!busy){busy=true;scope.launch{val done=PrayerAlarms.importAzan(context,uri,subuh);busy=false;onDone(done)}}
    }
    AksaraSettingsRow(if(subuh)uiLabel("Azan for Subuh","Azan Subuh") else "Azan",if(subuh)"moon" else "volume",{if(!busy)picker.launch("audio/*")},when{
        busy->uiLabel("Importing…","Mengimport…")
        has->uiLabel("Your own recording. Tap to change it.","Rakaman sendiri. Tekan untuk tukar.")
        else->uiLabel("Choose an audio file from this phone","Pilih fail audio dari telefon ini")
    })
}

@Composable private fun ZoneEditor(manual:String?,onApply:(String?)->Unit) {
    var input by remember{mutableStateOf(manual.orEmpty())}
    val valid=input.matches(Regex("[A-Z]{3}0[1-9]"))
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    Column(Modifier.fillMaxWidth().padding(bottom=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraGlassSurface(Modifier.fillMaxWidth().height(46.dp),radius=22.dp){
            BasicTextField(input,{input=it.uppercase(Locale.US).take(5)},Modifier.fillMaxSize().padding(horizontal=16.dp,vertical=12.dp),singleLine=true,
                textStyle=AksaraTypography.style(15f,22f,color=ink),cursorBrush=SolidColor(ink),
                decorationBox={inner->Box{if(input.isBlank())AksaraText(uiLabel("Example: SGR01","Contoh: SGR01"),size=15f,line=22f,color=AksaraUnifiedGlass.secondary);inner()}})
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraButton(uiLabel("Automatic","Automatik"),{onApply(null)},Modifier.weight(1f),height=44.dp)
            AksaraButton(uiLabel("Use zone","Guna zon"),{onApply(input)},Modifier.weight(1f),height=44.dp,enabled=valid)
        }
    }
}
