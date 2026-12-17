package my.aksara.nativeapp.feature.chat

import android.content.Intent
import android.net.Uri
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

internal data class SaraTellGroup(val id:String,val en:String,val ms:String,val icon:String,val topics:List<String>)
internal val saraTellGroups=listOf(
    SaraTellGroup("about","About You","Tentang Awak","person-outline",listOf("about_me","my_preferences","something_else")),
    SaraTellGroup("life","Life & Experiences","Kehidupan & Pengalaman","sara-tell-life",listOf("my_experiences","important_moments")),
    SaraTellGroup("interests","Interests & Passions","Minat & Kegemaran","react",listOf("my_interests","my_favourite_things")),
    SaraTellGroup("goals","Goals & Aspirations","Matlamat & Aspirasi","sara-tell-goals",listOf("my_dreams"))
)

/** The existing shared modal host, not a second chat, memory store or task engine. */
@Composable internal fun SaraHomeDialog(chat:ChatState?,showMascot:Boolean,onClose:()->Unit,
    onTalk:()->Unit,onTasks:()->Unit,onSchedule:()->Unit,onActivity:()->Unit,
    onTopicTalk:(String)->Unit={onTalk()},onMemoryReview:(()->Unit)?=null,onGoalSave:((PersonalGoalDraft)->Unit)?=null,onGoalDelete:((String)->Unit)?=null,onDiscoverySave:(suspend(List<SaraDiscoveryAnswer>)->Boolean)?=null,preloadedContents:Map<String,org.json.JSONObject?> = emptyMap()) {
    val context=LocalContext.current.applicationContext
    val appearance=LocalAksaraAppearance.current
    val english=uiLabel("en","ms")=="en"
    val sara=appearance?.state?.experience==AksaraExperience.SARA
    var page by remember{mutableStateOf("home")}
    var topic by remember{mutableStateOf<String?>(null)}
    var tellGroup by remember{mutableStateOf<String?>(null)}
    val contents by produceState(preloadedContents,context,preloadedContents) {
        value=if(preloadedContents.isNotEmpty())preloadedContents else withContext(Dispatchers.IO){SaraContentCatalog.homeContents(context)}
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
    var requestedDayAdvice by remember(page){mutableStateOf<String?>(null)}
    val recoverableProgress by produceState(false,dayVisible){
        value=false
        if(!dayVisible)return@produceState
        while(true){
            value=withContext(Dispatchers.IO){runCatching{AutonomousWorkspace.hasRecoverableProgress(context)}.getOrDefault(false)}
            delay(60_000L)
        }
    }
    var homePulse by remember{mutableStateOf(true)}
    var switchTarget by remember{mutableStateOf<AksaraExperience?>(null)}
    LaunchedEffect(page){if(page=="home"){homePulse=true;delay(SaraMotionSpec.GREETING_SPRING_MS.toLong());homePulse=false}}
    CompositionLocalProvider(LocalAksaraColorCustomization provides false, androidx.compose.material3.LocalContentColor provides AksaraUnifiedGlass.primary){
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,refinedWallpaperOptics=page=="home") {
        val dismiss=LocalModalDismiss.current
        fun finish(action:()->Unit){if(dismiss!=null)dismiss(action)else action()}
        fun back(){if(switchTarget==null){if(page=="home")finish(onClose) else if(page=="story")page="tell_me" else if(page=="tell_me"&&tellGroup!=null){tellGroup=null;topic=null}else {page="home";topic=null;tellGroup=null}}}
        fun talk(target:AksaraExperience,draft:String?=null){
            if(switchTarget!=null)return
            switchTarget=target;homePulse=true
            // Claim shared modal dismissal synchronously so repeated taps or backdrop taps cannot replace the action.
            finish{appearance?.experience(target);if(target==AksaraExperience.SARA){draft?.let(onTopicTalk)?:onTalk()}else onClose()}
        }
        BackHandler(onBack=::back)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(page=="home")AksaraDialogHeader("",::back,closeModal=false,onSettings={page="settings"})
            if(page=="home"&&showMascot)SaraCharacterSlot(SaraCharacterSurface.HOME,if(homePulse||switchTarget!=null)SaraMotionState.GREETING else SaraMotionState.IDLE,engaged=true,modifier=Modifier.align(Alignment.CenterHorizontally),
                width=120.dp,height=108.dp,description="Sara")
            if(page=="settings"){
                AksaraDialogHeader("Sara Assistant",::back,closeModal=false)
                SaraAssistantSettingsContent(onOpenSara={page="home"})
            }else if(page=="support"){
                AksaraDialogHeader(uiLabel("You're not alone","Awak tidak keseorangan"),::back,closeModal=false)
                SaraSupportHelplines()
            }else if(fixed==null) {
                AksaraText(if(contents.isEmpty())uiLabel("Loading Sara…","Memuatkan Sara…")
                    else uiLabel("Sara's content is unavailable.","Kandungan Sara belum tersedia."),Modifier.fillMaxWidth())
            } else when(page) {
                "home"->{
                    AksaraText(fixedText("home.greeting"),Modifier.fillMaxWidth(),size=19f,weight=600,textAlign=TextAlign.Center)
                    val items=listOf("dear_you" to "heart","tell_me" to "message-circle-heart","your_day" to "coffee","persona" to "flower-2")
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
                        AksaraButton(uiLabel("Chat with me","Bual dengan saya"),{talk(AksaraExperience.SARA)},Modifier.fillMaxWidth().semantics{testTag="sara-experience-switch"},height=42.dp,enabled=switchTarget==null)
                        if(sara)AksaraButton(uiLabel("Back to Aksara","Kembali ke Aksara"),{
                            talk(AksaraExperience.AKSARA)
                        },Modifier.fillMaxWidth().semantics{testTag="sara-back-to-aksara"},height=36.dp,enabled=switchTarget==null)
                    }
                }
                "persona"->{
                    AksaraDialogHeader(uiLabel("Get to know Sara","Kenali Sara"),::back,closeModal=false)
                    AksaraText(fixedText("persona.intro"),Modifier.fillMaxWidth(),size=16f,weight=600,textAlign=TextAlign.Center)
                    AksaraText(fixedText("persona.body"),Modifier.fillMaxWidth(),size=14f,line=22f,textAlign=TextAlign.Center)
                    BasicText(fixedText("persona.closing"),Modifier.fillMaxWidth(),
                        style=aksaraResolvedTextStyle(13f,19f,500,saraIdentityInk(),textAlign=TextAlign.Center).copy(fontStyle=FontStyle.Italic))
                }
                "tell_me"->{
                    AksaraDialogHeader(uiLabel("Tell me about you","Ceritakan tentang diri awak"),::back,closeModal=false)
                    val tell=contents["05_tell_me"]
                    if(tellGroup==null){
                        saraTellGroups.chunked(2).forEach{pair->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                pair.forEach{group->
                                    val label=uiLabel(group.en,group.ms)
                                    AksaraGlassSurface(Modifier.weight(1f).height(86.dp).aksaraMotionClick{tellGroup=group.id;topic=null}
                                        .semantics{contentDescription=label;testTag="sara-group-"+group.id},radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                                        Column(Modifier.align(Alignment.Center).padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
                                            AksaraIcon(group.icon,Modifier.size(22.dp),AksaraUnifiedGlass.primary)
                                            AksaraText(label,size=12f,weight=550,textAlign=TextAlign.Center,maxLines=2)
                                        }
                                    }
                                }
                            }
                        }
                        val review=onMemoryReview
                        AksaraText(uiLabel("Your memories, your control.","Memori awak, kawalan awak."),
                            Modifier.fillMaxWidth().then(if(review!=null)Modifier.aksaraMotionClick(onClick=review) else Modifier)
                                .padding(vertical=8.dp).semantics{testTag="sara-tell-memory-control"},
                            size=11f,weight=500,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
                    }else{
                        val group=saraTellGroups.firstOrNull{it.id==tellGroup}
                        group?.let{AksaraText(uiLabel(it.en,it.ms),size=14f,weight=600)}
                        SaraContentCatalog.rows(tell,"topics").filter{it.optString("id") in group?.topics.orEmpty()}.forEach{item->
                            val id=item.optString("id")
                            AksaraButton(SaraContentCatalog.localized(item.optJSONObject("label"),english),{topic=id},
                                Modifier.fillMaxWidth().semantics{testTag="sara-topic-"+id},height=40.dp,size=11f)
                        }
                        topic?.let{id->
                            key(id){SaraDiscoverySection(tell,id,english,chat?.loaded==true&&chat.memoryEnabled&&!chat.busy,onDiscoverySave)}
                            val label=SaraContentCatalog.localized(SaraContentCatalog.rows(tell,"topics").firstOrNull{it.optString("id")==id}?.optJSONObject("label"),english)
                            AksaraButton(uiLabel("Chat with me","Bual dengan saya"),{
                                talk(AksaraExperience.SARA,label.takeIf{it.isNotBlank()}?.let{saraTopicDraft(it,english)})
                            },Modifier.fillMaxWidth(),enabled=appearance!=null&&switchTarget==null)
                        }
                        if(group?.id=="about"){
                            val story=contents["06_my_story"]
                            AksaraButton(SaraContentCatalog.memoryLabel(SaraContentCatalog.localized(story?.optJSONObject("title"),english)),{page="story"},
                                Modifier.fillMaxWidth().semantics{testTag="sara-my-story"},height=40.dp,enabled=story!=null)
                        }
                    }
                }
                "story"->{
                    val story=contents["06_my_story"]
                    AksaraDialogHeader(SaraContentCatalog.memoryLabel(SaraContentCatalog.localized(story?.optJSONObject("title"),english)),::back,closeModal=false)
                    // Match the canonical Memory Summary projection; never expose memory while disabled.
                    val sections=remember(chat?.loaded,chat?.memoryEnabled,chat?.memoryNotes,english){
                        if(chat?.loaded==true&&chat.memoryEnabled)memoryPresentationSections(chat.memoryNotes,english) else emptyList()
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
                    AksaraDialogHeader(uiLabel("A little care for today","Sedikit perhatian untuk hari ini"),::back,closeModal=false)
                    fun dayCopy(event:String):String {
                        val item=SaraContentCatalog.rows(contents["07_your_day"],"entries").firstOrNull{it.optString("id")==event}
                        return SaraContentCatalog.localized(item?.optJSONObject("surfaces")?.optJSONObject("your_day"),english)
                    }
                    AksaraText(uiLabel("For You","Untuk Awak"),size=14f,weight=600)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        AksaraButton(uiLabel("Rest","Rehat"),{requestedDayAdvice="sara.day.rest.suggestion"},Modifier.weight(1f),height=40.dp,size=10f)
                        AksaraButton(uiLabel("Inspiration","Inspirasi"),{requestedDayAdvice="sara.day.creativity.prompt"},Modifier.weight(1f),height=40.dp,size=10f)
                        AksaraButton(uiLabel("Support","Sokongan"),{requestedDayAdvice="sara.day.wellbeing.expressed_stress"},Modifier.weight(1f),height=40.dp,size=10f)
                    }
                    requestedDayAdvice?.let{dayCopy(it).takeIf{copy->copy.isNotBlank()}?.let{copy->AksaraText(copy,size=13f,line=20f)}}
                    if(requestedDayAdvice!=null)AksaraButton(uiLabel("Dismiss advice","Tutup nasihat"),{requestedDayAdvice=null},Modifier.fillMaxWidth(),height=36.dp)
                    SaraDayReminderSection()
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        SaraShortcut("file-text",uiLabel("Tasks","Tugasan"),onTasks,Modifier.weight(1f))
                        SaraShortcut("clock",uiLabel("Schedule","Jadual"),onSchedule,Modifier.weight(1f))
                        SaraShortcut("activity",uiLabel("Activity","Aktiviti"),onActivity,Modifier.weight(1f))
                    }
                    if(recoverableProgress)AksaraButton(uiLabel("Review saved work","Semak kerja tersimpan"),{
                        appearance?.experience(AksaraExperience.SARA);onTopicTalk("/agent projects")
                    },Modifier.fillMaxWidth(),height=36.dp)
                }
                "dear_you"->{
                    val letter=SaraContentCatalog.dearLetter(contents["08_dear_you"],time)
                    AksaraDialogHeader(uiLabel("A letter for you","Sepucuk surat untuk awak"),::back,closeModal=false)
                    if(letter!=null){
                        AksaraText(fixedText("dear_you.opening"),size=16f,weight=600)
                        BasicText(SaraContentCatalog.localized(letter.optJSONObject("body"),english),Modifier.fillMaxWidth(),
                            style=aksaraResolvedTextStyle(14f,23f,400,AksaraUnifiedGlass.primary).copy(fontStyle=FontStyle.Italic))
                        AksaraText(fixedText("dear_you.signature"),Modifier.fillMaxWidth(),size=13f,weight=550,color=saraIdentityInk(),textAlign=TextAlign.End)
                    }else AksaraText(uiLabel("A letter is unavailable right now.","Surat belum tersedia buat masa ini."))
                }
            }
            if(page=="home")AksaraText(uiLabel("Support & Helplines","Sokongan & Talian Bantuan"),
                Modifier.fillMaxWidth().heightIn(min=48.dp).aksaraMotionClick{page="support"}
                    .padding(vertical=14.dp).semantics{testTag="sara-support-entry"},
                size=12f,weight=500,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
        }
    }
    }
}

/** Owner-selected Malaysian directory. Current official availability must be verified before release.
 * No hours or availability promises, no location lookup and no automatic calls. */
internal data class SaraHelpline(val id:String,val name:String,val msName:String,val number:String,val dial:String,
    val en:String,val ms:String,val emergency:Boolean=false)
internal val saraHelplines=listOf(
    SaraHelpline("befrienders","Befrienders Kuala Lumpur","Befrienders Kuala Lumpur","03-7627 2929","0376272929","Emotional support","Sokongan emosi"),
    SaraHelpline("kasih","Talian Kasih","Talian Kasih","15999","15999","Counselling & social assistance","Kaunseling & bantuan sosial"),
    SaraHelpline("heal","Talian HEAL","Talian HEAL","15555","15555","Mental health support","Sokongan kesihatan mental"),
    SaraHelpline("emergency","Emergency Services","Perkhidmatan Kecemasan","999","999","Immediate emergency assistance","Bantuan kecemasan segera",true)
)

@Composable private fun SaraSupportHelplines(){
    val context=LocalContext.current
    var dialerUnavailable by remember{mutableStateOf(false)}
    fun dial(helpline:SaraHelpline){
        dialerUnavailable=false
        try{
            context.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",helpline.dial,null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }catch(_:android.content.ActivityNotFoundException){dialerUnavailable=true}
        catch(_:SecurityException){dialerUnavailable=true}
    }
    AksaraText(uiLabel("I'm here for you.","Saya ada untuk awak."),Modifier.fillMaxWidth(),
        size=19f,weight=600,textAlign=TextAlign.Center)
    AksaraText(uiLabel("You don't have to go through everything alone.","Awak tidak perlu menghadapi semuanya seorang diri."),
        Modifier.fillMaxWidth(),size=12f,line=18f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
    listOf(saraHelplines.filterNot{it.emergency},saraHelplines.filter{it.emergency}).forEach{group->
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp)){
                group.forEachIndexed{index,helpline->
                    if(index>0)androidx.compose.material3.HorizontalDivider(color=AksaraUnifiedGlass.secondary.copy(alpha=.15f))
                    Row(Modifier.fillMaxWidth().heightIn(min=68.dp).aksaraMotionClick{dial(helpline)}
                        .padding(vertical=8.dp).semantics{testTag="sara-helpline-"+helpline.id},
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            AksaraText(uiLabel(helpline.name,helpline.msName),size=13f,weight=600)
                            AksaraText(uiLabel(helpline.en,helpline.ms),size=11f,color=AksaraUnifiedGlass.secondary)
                            AksaraText(helpline.number,size=13f,weight=550,color=if(helpline.emergency)AksaraSemanticColour.error else AksaraUnifiedGlass.primary)
                        }
                        CompositionLocalProvider(LocalAksaraColorCustomization provides true){
                            AksaraIcon("sara-support-phone",Modifier.size(20.dp),if(helpline.emergency)AksaraSemanticColour.error else AksaraUnifiedGlass.primary)
                        }
                    }
                }
            }
        }
    }
    if(dialerUnavailable)AksaraText(uiLabel("Phone app unavailable. You can dial the number manually.","Aplikasi telefon tidak tersedia. Awak boleh mendail nombor secara manual."),size=12f,color=AksaraUnifiedGlass.secondary)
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


/** Both Account and Sara Home use the same presentation preference and controls. */
@Composable internal fun SaraAssistantSettingsContent(onOpenSara:(()->Unit)?){
    val appearance=LocalAksaraAppearance.current ?: return
    val modes=SaraMascotVisibility.entries
    val labels=listOf(uiLabel("Visible","Kelihatan"),uiLabel("Minimized","Dikecilkan"),uiLabel("Hidden","Tersembunyi"))
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
        SaraCharacterSlot(SaraCharacterSurface.HOME,SaraMotionState.IDLE,engaged=true,width=85.dp,height=76.dp,
            modifier=Modifier.align(Alignment.CenterHorizontally),description="Sara")
        AksaraText("I'm here for you.",Modifier.fillMaxWidth(),size=16f,weight=600,textAlign=TextAlign.Center)
        AksaraText(uiLabel("Mascot Visibility","Keterlihatan Maskot"),size=13f,weight=600)
        AksaraModeSegments(labels,labels[modes.indexOf(appearance.state.saraMascotVisibility)],true){label->
            appearance.saraMascotVisibility(modes[labels.indexOf(label)])
        }
        AksaraText(uiLabel("Controls Sara's appearance in Chat and Code. All other features remain active.","Mengawal paparan Sara dalam Chat dan Code. Semua fungsi lain kekal aktif."),size=11f,color=AksaraUnifiedGlass.secondary)
        AksaraButton(uiLabel("Open Sara","Buka Sara"),{onOpenSara?.invoke()},Modifier.fillMaxWidth(),height=38.dp,enabled=onOpenSara!=null)
    }
}
