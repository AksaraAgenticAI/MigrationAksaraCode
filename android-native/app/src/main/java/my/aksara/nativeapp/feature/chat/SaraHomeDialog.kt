package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import java.time.ZonedDateTime
import java.time.Duration
import my.aksara.nativeapp.core.storage.PersonalGoalDraft
import my.aksara.nativeapp.core.storage.PersonalGoals

/** The existing shared modal host, not a second chat, memory store or task engine. */
@Composable internal fun SaraHomeDialog(chat:ChatState?,showMascot:Boolean,onClose:()->Unit,
    onTalk:()->Unit,onTasks:()->Unit,onSchedule:()->Unit,onActivity:()->Unit,
    onTopicTalk:(String)->Unit={onTalk()},onMemoryReview:(()->Unit)?=null,onGoalSave:((PersonalGoalDraft)->Unit)?=null,onGoalDelete:((String)->Unit)?=null,onDiscoverySave:(suspend(String)->Boolean)?=null) {
    val context=LocalContext.current.applicationContext
    val appearance=LocalAksaraAppearance.current
    val english=uiLabel("en","ms")=="en"
    val sara=appearance?.state?.experience==AksaraExperience.SARA
    var page by remember{mutableStateOf("home")}
    var topic by remember{mutableStateOf<String?>(null)}
    val contents by produceState<Map<String,org.json.JSONObject?>>(emptyMap(),context) {
        value=withContext(Dispatchers.IO){
            listOf("02_fixed_identity","05_tell_me","06_my_story","07_your_day","08_dear_you")
                .associateWith{SaraContentCatalog.read(context,it)}
        }
    }
    val fixed=contents["02_fixed_identity"]
    fun fixedText(id:String)=SaraContentCatalog.entry(fixed,"sara.fixed."+id,english)
    val time by produceState(ZonedDateTime.now(),page) {
        if(page!="dear_you")return@produceState
        while(true) {
            val now=ZonedDateTime.now()
            value=now
            val boundary=when(now.hour){in 0..4->5;in 5..11->12;in 12..14->15;in 15..18->19;else->24}
            val next=if(boundary==24)now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                else now.toLocalDate().atTime(boundary,0).atZone(now.zone)
            delay(Duration.between(now,next).toMillis().coerceIn(1L,60_000L))
        }
    }
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val homeState by lifecycle.currentStateFlow.collectAsState()
    val dayVisible=page=="your_day"&&homeState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val dayReminders=remember(context){SaraDayReminders(context)}
    var requestedDayAdvice by remember(page){mutableStateOf<String?>(null)}
    var outdoorPlan by remember(page){mutableStateOf(false)}
    val recoverableProgress by produceState(false,dayVisible){
        value=false
        if(!dayVisible)return@produceState
        while(true){
            value=withContext(Dispatchers.IO){runCatching{AutonomousWorkspace.hasRecoverableProgress(context)}.getOrDefault(false)}
            delay(60_000L)
        }
    }
    val calendarEvents by produceState<List<SaraCalendarProjection.Candidate>>(emptyList(),dayVisible){
        value=emptyList()
        if(!dayVisible)return@produceState
        while(true){
            value=withContext(Dispatchers.IO){SaraCalendarProjection.read(context,ZonedDateTime.now())}
            delay(15_000L)
        }
    }
    val weather by produceState<AmbientSnapshot?>(null,dayVisible,english) {
        value=null
        if(!dayVisible)return@produceState
        while(true) {
            value=withContext(Dispatchers.IO){
                runCatching{AmbientContextReader.read(context,false,false,AmbientProfile(language=if(english)"en" else "ms"))}.getOrNull()
            }
            delay(60_000L)
        }
    }
    fun back() { if(page=="home")onClose() else if(page=="story")page="tell_me" else {page="home";topic=null} }
    fun talk() { appearance?.experience(AksaraExperience.SARA);onTalk() }
    BackHandler(onBack=::back)
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(fixed==null) {
                AksaraText(if(contents.isEmpty())uiLabel("Loading Sara…","Memuatkan Sara…")
                    else uiLabel("Sara's content is unavailable.","Kandungan Sara belum tersedia."),Modifier.fillMaxWidth())
            } else when(page) {
                "home"->{
                    if(showMascot)SaraCharacterSlot(SaraCharacterSurface.HOME,SaraMotionState.IDLE,engaged=true,modifier=Modifier.align(Alignment.CenterHorizontally),
                        width=120.dp,height=108.dp,description="Sara")
                    AksaraText(fixedText("home.greeting"),Modifier.fillMaxWidth(),size=19f,weight=600,textAlign=TextAlign.Center)
                    val items=listOf("persona" to "flower-2","tell_me" to "message-circle-heart","your_day" to "coffee","dear_you" to "heart")
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        items.forEach{(key,icon)->
                            val label=fixedText("column."+key)
                            AksaraGlassSurface(Modifier.weight(1f).height(66.dp).aksaraMotionClick(onClick={page=key})
                                .semantics{contentDescription=label;testTag="sara-home-"+key},radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                                Column(Modifier.align(Alignment.Center).padding(3.dp),horizontalAlignment=Alignment.CenterHorizontally,
                                    verticalArrangement=Arrangement.spacedBy(5.dp)){
                                    AksaraIcon(icon,Modifier.size(19.dp),saraIdentityInk())
                                    AksaraText(label,size=10f,line=13f,weight=550,textAlign=TextAlign.Center,maxLines=2)
                                }
                            }
                        }
                    }
                    if(appearance!=null){
                        AksaraButton(uiLabel("Chat with me","Bual dengan saya"),::talk,Modifier.fillMaxWidth().semantics{testTag="sara-experience-switch"},height=42.dp)
                        if(sara)AksaraButton(uiLabel("Back to Aksara","Kembali ke Aksara"),{
                            appearance.experience(AksaraExperience.AKSARA);onClose()
                        },Modifier.fillMaxWidth().semantics{testTag="sara-back-to-aksara"},height=36.dp)
                    }
                }
                "persona"->{
                    AksaraDialogHeader(fixedText("column.persona"),::back,closeModal=false)
                    AksaraText(fixedText("persona.intro"),Modifier.fillMaxWidth(),size=16f,weight=600,textAlign=TextAlign.Center)
                    AksaraText(fixedText("persona.body"),Modifier.fillMaxWidth(),size=14f,line=22f,textAlign=TextAlign.Center)
                    BasicText(fixedText("persona.closing"),Modifier.fillMaxWidth(),
                        style=aksaraResolvedTextStyle(13f,19f,500,saraIdentityInk(),textAlign=TextAlign.Center).copy(fontStyle=FontStyle.Italic))
                }
                "tell_me"->{
                    AksaraDialogHeader(fixedText("column.tell_me"),::back,closeModal=false)
                    AksaraText(fixedText("tell_me.intro"),size=16f,weight=600)
                    val tell=contents["05_tell_me"]
                    SaraContentCatalog.rows(tell,"topics").chunked(2).forEach{pair->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            pair.forEach{item->
                                val id=item.optString("id")
                                AksaraButton(SaraContentCatalog.localized(item.optJSONObject("label"),english),{topic=id},
                                    Modifier.weight(1f).semantics{testTag="sara-topic-"+id},height=44.dp,size=10f)
                            }
                            if(pair.size==1)Spacer(Modifier.weight(1f))
                        }
                    }
                    topic?.let{id->
                        key(id){SaraDiscoverySection(tell,id,english,chat?.loaded==true&&chat.memoryEnabled&&!chat.busy,onDiscoverySave)}
                        val label=SaraContentCatalog.localized(SaraContentCatalog.rows(tell,"topics").firstOrNull{it.optString("id")==id}?.optJSONObject("label"),english)
                        AksaraButton(uiLabel("Chat with me","Bual dengan saya"),{
                            appearance?.experience(AksaraExperience.SARA)
                            if(label.isNotBlank())onTopicTalk(saraTopicDraft(label,english)) else onTalk()
                        },Modifier.fillMaxWidth(),enabled=appearance!=null)
                    }
                    val story=contents["06_my_story"]
                    AksaraButton(SaraContentCatalog.localized(story?.optJSONObject("title"),english),{page="story"},
                        Modifier.fillMaxWidth().semantics{testTag="sara-my-story"},height=40.dp,enabled=story!=null)
                }
                "story"->{
                    val story=contents["06_my_story"]
                    AksaraDialogHeader(SaraContentCatalog.localized(story?.optJSONObject("title"),english),::back,closeModal=false)
                    // Match the canonical Memory Summary projection; never expose memory while disabled.
                    val sections=remember(chat?.loaded,chat?.memoryEnabled,chat?.memoryNotes){
                        if(chat?.loaded==true&&chat.memoryEnabled)AksaraMemoryProfile.sections(chat.memoryNotes) else emptyList()
                    }
                    if(chat?.loaded!=true||!chat.memoryEnabled)AksaraText(SaraContentCatalog.entry(story,"sara.story.unavailable",english,"states"))
                    else if(sections.isEmpty()&&chat.personalGoals.isEmpty())AksaraText(SaraContentCatalog.entry(story,"sara.story.empty",english,"states"))
                    else sections.forEach{section->
                        AksaraText(section.title,size=14f,weight=600)
                        section.entries.forEach{AksaraText(it,size=12f,line=18f)}
                    }
                    if(chat?.loaded==true&&chat.memoryEnabled&&chat.personalGoals.isNotEmpty()){
                        val heading=SaraContentCatalog.rows(story,"sections").firstOrNull{it.optString("id")=="sara.story.hopes"}
                        AksaraText(SaraContentCatalog.localized(heading?.optJSONObject("label"),english),size=14f,weight=600)
                        chat.personalGoals.forEach{goal->AksaraText(goal.title+" · "+goal.progress+"%",size=12f,line=18f)}
                    }
                    if(onMemoryReview!=null&&chat?.loaded==true&&chat.memoryEnabled)
                        AksaraButton(uiLabel("Manage Memory","Urus Memori"),onMemoryReview,Modifier.fillMaxWidth().semantics{testTag="sara-review-memory"},height=40.dp)
                    else AksaraText(uiLabel("Manage saved details in Memory Summary.","Urus butiran tersimpan dalam Ringkasan Memori."),size=11f,color=AksaraUnifiedGlass.secondary)
                }
                "your_day"->{
                    AksaraDialogHeader(fixedText("column.your_day"),::back,closeModal=false)
                    val snapshot=weather?.takeIf{dayVisible&&my.aksara.nativeapp.feature.today.hasTodayLocationPermission(context)}
                    snapshot?.weather?.let{AksaraText(it,size=14f,weight=550)}
                    val id=when {
                        snapshot?.rainNow==true->"sara.day.weather.rain_now"
                        (snapshot?.rainChance?:0)>=70->"sara.day.weather.rain_forecast"
                        else->null
                    }
                    fun dayCopy(event:String):String {
                        val item=SaraContentCatalog.rows(contents["07_your_day"],"entries").firstOrNull{it.optString("id")==event}
                        return SaraContentCatalog.localized(item?.optJSONObject("surfaces")?.optJSONObject("your_day"),english)
                    }
                    SaraWarningSection(::dayCopy)
                    val dayEvents=buildList{
                        if(outdoorPlan&&snapshot?.rainNow!=true&&(snapshot?.rainChance?:0)>=70)add("sara.day.umbrella.forecast_outing") else id?.let{add(it)}
                        if(dayVisible&&SaraCalendarProjection.enabled(context))calendarEvents.forEach{add(it.id)}
                        if(SaraDayReminderPolicy.heatForecast(snapshot?.heatForecast)){
                            add("sara.day.hot_weather.forecast")
                            if(dayReminders.enabled(SaraDayReminder.HYDRATION))add("sara.day.hydration.heat")
                        }
                        if(dayVisible)dayReminders.due(ZonedDateTime.now()).forEach{kind->add(kind.id)}
                        if(recoverableProgress)add("sara.day.continuity.checkpoint")
                        requestedDayAdvice?.let{add(it)}
                    }.distinct()
                    dayEvents.forEach{event->dayCopy(event).takeIf{it.isNotBlank()}?.let{AksaraText(it,size=13f,line=20f)}}
                    if((snapshot?.rainChance?:0)>=70)AksaraButton(
                        if(outdoorPlan)uiLabel("Clear outdoor plan","Kosongkan rancangan keluar") else uiLabel("I'm going outside","Saya nak keluar"),
                        {outdoorPlan=!outdoorPlan},Modifier.fillMaxWidth(),height=36.dp)
                    if(recoverableProgress)AksaraButton(uiLabel("Review saved work","Semak kerja tersimpan"),{
                        appearance?.experience(AksaraExperience.SARA);onTopicTalk("/agent projects")
                    },Modifier.fillMaxWidth(),height=36.dp)
                    AksaraText(uiLabel("What would help today?","Apa yang boleh membantu hari ini?"),size=13f,weight=550)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        AksaraButton(uiLabel("Rest advice","Nasihat rehat"),{requestedDayAdvice="sara.day.rest.suggestion"},Modifier.weight(1f),height=40.dp,size=10f)
                        AksaraButton(uiLabel("Creative prompt","Idea kreatif"),{requestedDayAdvice="sara.day.creativity.prompt"},Modifier.weight(1f),height=40.dp,size=10f)
                    }
                    AksaraButton(uiLabel("I feel stressed; support please","Saya tertekan; bantu saya"),{
                        requestedDayAdvice="sara.day.wellbeing.expressed_stress"
                    },Modifier.fillMaxWidth(),height=40.dp,size=11f)
                    if(requestedDayAdvice!=null)AksaraButton(uiLabel("Dismiss advice","Tutup nasihat"),{requestedDayAdvice=null},Modifier.fillMaxWidth(),height=36.dp)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        SaraShortcut("file-text",uiLabel("Tasks","Tugasan"),onTasks,Modifier.weight(1f))
                        SaraShortcut("clock",uiLabel("Schedule","Jadual"),onSchedule,Modifier.weight(1f))
                    }
                    SaraShortcut("activity",uiLabel("Activity","Aktiviti"),onActivity,Modifier.fillMaxWidth())
                    if(chat?.loaded==true&&chat.memoryEnabled){
                        val now=ZonedDateTime.now()
                        PersonalGoals.dayIds(chat.personalGoals,now.toLocalDate(),now.zone).forEach{goalEvent->
                            val item=SaraContentCatalog.rows(contents["07_your_day"],"entries").firstOrNull{it.optString("id")==goalEvent}
                            val advice=SaraContentCatalog.localized(item?.optJSONObject("surfaces")?.optJSONObject("your_day"),english)
                            if(advice.isNotBlank())AksaraText(advice,size=13f,line=20f)
                        }
                    }
                    SaraTaskSection(contents["07_your_day"],english)
                    if(onGoalSave!=null&&onGoalDelete!=null)SaraGoalSection(chat,onGoalSave,onGoalDelete)
                    SaraDayReminderSection()
                }
                "dear_you"->{
                    val letter=SaraContentCatalog.dearLetter(contents["08_dear_you"],time)
                    AksaraDialogHeader(fixedText("column.dear_you"),::back,closeModal=false)
                    if(letter!=null){
                        AksaraText(fixedText("dear_you.opening"),size=16f,weight=600)
                        BasicText(SaraContentCatalog.localized(letter.optJSONObject("body"),english),Modifier.fillMaxWidth(),
                            style=aksaraResolvedTextStyle(14f,23f,400,AksaraUnifiedGlass.primary).copy(fontStyle=FontStyle.Italic))
                        AksaraText(fixedText("dear_you.signature"),Modifier.fillMaxWidth(),size=13f,weight=550,color=saraIdentityInk(),textAlign=TextAlign.End)
                    }else AksaraText(uiLabel("A letter is unavailable right now.","Surat belum tersedia buat masa ini."))
                }
            }
        }
    }
}

/** One explicit foreground read. Never retain the fix or alert text across visits. */
@Composable private fun SaraWarningSection(dayCopy:(String)->String){
    val context=LocalContext.current.applicationContext
    var request by remember{mutableIntStateOf(0)}
    var loading by remember{mutableStateOf(false)}
    var warnings by remember{mutableStateOf<List<my.aksara.nativeapp.feature.today.OfficialWeatherWarning>>(emptyList())}
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_PAUSE){request=0;warnings=emptyList();loading=false}
        }
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer)}
    }
    LaunchedEffect(request){
        if(request==0)return@LaunchedEffect
        warnings=emptyList()
        loading=true
        try{
            val results=kotlinx.coroutines.withTimeoutOrNull(25_000L){
                my.aksara.nativeapp.feature.today.TodayRepository(context).officialWarnings(context)
            }.orEmpty()
            val checked=android.os.SystemClock.elapsedRealtime()
            loading=false
            while(android.os.SystemClock.elapsedRealtime()-checked in 0L..120_000L&&
                my.aksara.nativeapp.feature.today.hasTodayLocationPermission(context)){
                warnings=results.filter{java.time.Instant.now()<it.until}
                if(warnings.isEmpty())break
                delay(1000L)
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){ /* No speculative safety status on network or location failure. */ }
        finally{warnings=emptyList();loading=false}
    }
    AksaraText(uiLabel("US warnings only. A check shares your approximate location with the National Weather Service once. Coverage is limited.",
        "Amaran AS sahaja. Semakan berkongsi anggaran lokasi awak sekali dengan National Weather Service. Liputan terhad."),size=12f,line=17f)
    AksaraButton(uiLabel("Check US warnings","Semak amaran AS"),{request++},Modifier.fillMaxWidth(),height=40.dp,enabled=!loading)
    if(request>0&&!loading&&warnings.isEmpty())AksaraText(uiLabel("No current warning verified here. Check local authorities.",
        "Tiada amaran semasa disahkan di sini. Semak dengan pihak berkuasa tempatan."),size=12f,line=17f)
    warnings.forEach{warning->
        val id=if(warning.flood)"sara.day.severe_weather.flood" else "sara.day.severe_weather.active_alert"
        AksaraText(dayCopy(id),size=14f,line=20f,weight=600)
        AksaraText(warning.instructions,size=13f,line=20f)
    }
}
