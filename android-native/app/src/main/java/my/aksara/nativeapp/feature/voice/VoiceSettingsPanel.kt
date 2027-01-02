package my.aksara.nativeapp.feature.voice

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import my.aksara.engine.voice.VoiceState
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*

internal enum class VoicePanelPage { VOICE,DEVICE,DIAGNOSTICS }

/** The settings of a voice conversation rise from its bar. One page; only the devices and the measurements have their own. */
@Composable internal fun VoiceSettingsPanel(page:VoicePanelPage,onPage:(VoicePanelPage)->Unit,state:VoiceState,
    voice:String,onVoice:(String)->Unit,language:String,onLanguage:(String)->Unit,mode:String,onMode:(String)->Unit,
    onSpeaker:()->Unit,onVolume:(Float)->Unit,speed:Int,onSpeed:(Int)->Unit,captions:Boolean,onCaptions:(Boolean)->Unit,onRoute:(Int?)->Unit,modifier:Modifier=Modifier){
    val automatic=uiLabel("Automatic","Automatik")
    val devices=state.routes.mapIndexed{index,device->
        val name=device.name.take(45)
        (if(state.routes.count{it.name.take(45)==name}>1||name==automatic)name+" ("+(index+1)+")" else name) to device.id
    }
    val device=devices.firstOrNull{it.second==state.selectedRouteId}?.first?:automatic
    // A touch between two rows stays here; only one beside the settings closes them.
    AksaraGlassSurface(modifier.pointerInput(Unit){detectTapGestures{}}.semantics{testTag="voice-panel"},radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().then(if(aksaraMotionAllowed())Modifier.animateContentSize(spring(dampingRatio=.9f,stiffness=420f)) else Modifier)
            .verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=12.dp)){
            when(page){
                VoicePanelPage.VOICE->{
                    Box(Modifier.fillMaxWidth().heightIn(min=40.dp),contentAlignment=Alignment.Center){
                        AksaraText(uiLabel("Voice","Suara"),Modifier.semantics{heading()},size=19f,line=25f,weight=600,color=AksaraUnifiedGlass.primary,family=FluidityTypography.dialog)
                    }
                    val voices=VoicePreferences.voices
                    val voiceLabels=voices.indices.map{uiLabel("Voice ","Suara ")+(it+1)}
                    Group(uiLabel("Voice","Suara"),"voice-choice"){
                        AksaraGlobalSelector(voiceLabels,voiceLabels[voices.indexOf(VoicePreferences.voice(voice))]){onVoice(voices[voiceLabels.indexOf(it)])}
                    }
                    val languageLabels=VoiceSpokenLanguages.map{when(it){"en"->uiLabel("English","Inggeris");"zh"->"Mandarin";else->uiLabel("Malay","Melayu")}}
                    Group(uiLabel("Language","Bahasa"),"voice-language"){
                        AksaraGlobalSelector(languageLabels,languageLabels[VoiceSpokenLanguages.indexOf(restoreVoiceSpokenLanguage(language))]){onLanguage(VoiceSpokenLanguages[languageLabels.indexOf(it)])}
                    }
                    val modeLabels=listOf(uiLabel("Quick","Pantas"),uiLabel("Autonomous","Autonomi"),uiLabel("Deep","Mendalam"))
                    Group(uiLabel("Thinking Mode","Mod pemikiran"),"voice-mode"){
                        AksaraGlobalSelector(modeLabels,modeLabels[thinkingModeIds.indexOf(mode).takeIf{it>=0}?:1]){onMode(thinkingModeIds[modeLabels.indexOf(it)])}
                    }
                    Spacer(Modifier.height(4.dp))
                    SliderRow("speaker",uiLabel("Volume","Volum"),if(state.speaker)"${(state.volume*100).toInt()}%" else uiLabel("Off","Mati"),state.volume,
                        uiLabel("Aksara voice volume","Volum suara Aksara"),"voice-volume",onVolume,dim=!state.speaker,
                        iconLabel=if(state.speaker)uiLabel("Mute speaker","Senyapkan suara") else uiLabel("Unmute speaker","Buka suara"),onIcon=onSpeaker)
                    val slowest=VoicePreferences.speeds.first;val reach=VoicePreferences.speeds.last-slowest
                    SliderRow("gauge",uiLabel("Voice Speed","Kelajuan"),"${speed/100}.${(speed%100).toString().padStart(2,'0')}×",(speed-slowest)/reach.toFloat(),
                        uiLabel("Aksara voice speed","Kelajuan suara Aksara"),"voice-speed",{onSpeed(VoicePreferences.speed(slowest+(it*reach).roundToInt()))},steps=reach/5-1,tick=(100-slowest)/reach.toFloat())
                    Box(Modifier.semantics{testTag="voice-captions"}){AksaraSettingsSwitch(uiLabel("Captions","Sari kata"),captions,onCaptions,icon="captions")}
                    AksaraSettingsLine(uiLabel("Audio Device","Peranti Audio"),"headphones",null,
                        Modifier.aksaraBouncyClick{onPage(VoicePanelPage.DEVICE)}.semantics(mergeDescendants=true){role=Role.Button;testTag="voice-audio-device"}){
                        AksaraText(device,Modifier.widthIn(max=130.dp),size=13f,line=18f,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                VoicePanelPage.DEVICE->{
                    AksaraDialogHeader(uiLabel("Audio Device","Peranti Audio"),onBack={onPage(VoicePanelPage.VOICE)},closeModal=false)
                    Spacer(Modifier.height(4.dp))
                    (listOf(automatic to null)+devices).forEach{(name,id)->
                        val chosen=name==device
                        Box(Modifier.fillMaxWidth().height(46.dp).aksaraMotionClick(selected=chosen){onRoute(id)}.semantics{selected=chosen}){
                            if(chosen)AksaraSelectionLens(Modifier.matchParentSize(),23.dp,AksaraUnifiedGlass.primary.copy(alpha=.10f))
                            Row(Modifier.fillMaxSize().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                AksaraText(name,Modifier.weight(1f),size=15f,line=20f,weight=if(chosen)650 else 550,color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
                                if(chosen)AksaraIcon("confirm",Modifier.size(16.dp),AksaraUnifiedGlass.primary)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(46.dp).aksaraBouncyClick{onPage(VoicePanelPage.DIAGNOSTICS)}.semantics{role=Role.Button;testTag="voice-diagnostics"}.padding(horizontal=14.dp),contentAlignment=Alignment.CenterStart){
                        AksaraText(uiLabel("Audio Diagnostics","Diagnostik Audio"),size=15f,line=20f,weight=550,color=AksaraUnifiedGlass.primary)
                    }
                }
                VoicePanelPage.DIAGNOSTICS->{
                    AksaraDialogHeader(uiLabel("Audio Diagnostics","Diagnostik Audio"),onBack={onPage(VoicePanelPage.DEVICE)},closeModal=false)
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){VoiceDiagnostics(state)}
                }
            }
        }
    }
}

@Composable private fun Group(label:String,tag:String,choice:@Composable ()->Unit)=Column(Modifier.fillMaxWidth().padding(bottom=8.dp).semantics{testTag=tag}){
    AksaraText(label,Modifier.padding(start=6.dp,bottom=4.dp),size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
    choice()
}

/** A measure on one line, so that the settings stay low enough to see who speaks. [tick] marks the ordinary value. */
@Composable private fun SliderRow(icon:String,title:String,shown:String,value:Float,description:String,tag:String,onValue:(Float)->Unit,
    steps:Int=0,tick:Float?=null,dim:Boolean=false,iconLabel:String="",onIcon:(()->Unit)?=null){
    val latest by rememberUpdatedState(onValue)
    val ink=uiAccent();val rest=AksaraUnifiedGlass.primary.copy(alpha=.22f);val mark=AksaraUnifiedGlass.primary.copy(alpha=.4f)
    Row(Modifier.fillMaxWidth().height(48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
        Box(Modifier.width(22.dp).height(44.dp).then(if(onIcon!=null)Modifier.aksaraBouncyClick(onClick=onIcon).semantics{contentDescription=iconLabel} else Modifier),contentAlignment=Alignment.Center){
            AksaraIcon(icon,Modifier.size(21.dp),AksaraUnifiedGlass.primary.copy(alpha=if(dim).4f else 1f),navigationInk=true)
        }
        AksaraText(title,Modifier.widthIn(min=88.dp),size=15f,line=20f,weight=550,color=AksaraUnifiedGlass.primary,maxLines=1,softWrap=false)
        fun Float.along(width:Int,inset:Float)=((this-inset)/(width-2*inset).coerceAtLeast(1f)).coerceIn(0f,1f)
        Canvas(Modifier.weight(1f).height(44.dp).semantics{
            contentDescription=description;testTag=tag;stateDescription=shown
            progressBarRangeInfo=ProgressBarRangeInfo(value.coerceIn(0f,1f),0f..1f,steps);setProgress{latest(it.coerceIn(0f,1f));true}
        }.pointerInput(Unit){detectTapGestures{latest(it.x.along(size.width,8.dp.toPx()))}}
            .pointerInput(Unit){detectHorizontalDragGestures(onDragStart={latest(it.x.along(size.width,8.dp.toPx()))}){change,_->change.consume();latest(change.position.x.along(size.width,8.dp.toPx()))}}){
            val middle=size.height/2;val inset=8.dp.toPx().coerceAtMost(size.width/2);val end=size.width-inset;val thick=4.dp.toPx()
            val thumb=inset+(end-inset)*value.coerceIn(0f,1f)
            drawLine(rest,Offset(inset,middle),Offset(end,middle),thick,StrokeCap.Round)
            if(tick!=null){val at=inset+(end-inset)*tick;drawLine(mark,Offset(at,middle-6.dp.toPx()),Offset(at,middle+6.dp.toPx()),2.dp.toPx(),StrokeCap.Round)}
            drawLine(ink,Offset(inset,middle),Offset(thumb,middle),thick,StrokeCap.Round)
            drawCircle(ink,inset,Offset(thumb,middle))
        }
        AksaraText(shown,Modifier.width(42.dp),size=13f,line=18f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.End,maxLines=1,tabularNums=true)
    }
}

/** Measured on this phone during this conversation; no words of it. */
@Composable private fun VoiceDiagnostics(state:VoiceState){
    AksaraText(uiLabel("PCM MIC 16 kHz · output 48 kHz · frame ","PCM MIC 16 kHz · output 48 kHz · bingkai ")+state.captureFrameMs+"ms",
        size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText("AEC "+(if(state.echoCancellation)"ON" else uiLabel("Unavailable","Belum tersedia"))+
        " · Noise "+(if(state.noiseSuppression)"ON" else "OFF")+
        " · AGC "+(if(state.automaticGainControl)"ON" else "OFF")+
        uiLabel(" · MIC level "," · Aras MIC ")+(state.micLevel*100).toInt()+"%",
        size=10f,color=AksaraUnifiedGlass.secondary)
    val trace=state.trace;val turns=trace.turns
    AksaraText(uiLabel("Turns · this conversation","Giliran · perbualan ini"),size=12f,weight=600)
    AksaraText(uiLabel("Microphones / connections / recordings on this phone","Mikrofon / sambungan / rakaman pada telefon")+": "+trace.captures+" / "+trace.connections+" / "+trace.androidRecordings,size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Voice likelihood / room noise / device rate","Kemungkinan suara / bunyi bilik / kadar peranti")+": "+(trace.speechProbability*100).toInt()+"% / "+trace.noiseFloorDb.toInt()+" dBFS / "+(trace.deviceSampleRate?.let{"$it Hz"}?:uiLabel("Unavailable","Tiada ukuran")),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Heard / sent / asked","Didengar / dihantar / ditanya")+": "+turns.opened+" / "+turns.committed+" / "+turns.submitted,size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Not speech / doubtful text / late results","Bukan suara / teks diragui / keputusan lewat")+": "+turns.notSpeech+" / "+turns.doubtful+" / "+turns.stale,size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Interruptions / answers resumed / route changes","Pencelahan / jawapan disambung / tukar laluan")+": "+turns.held+" / "+turns.resumed+" / "+trace.routeChanges,size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Sound lost / longest wait","Bunyi hilang / tunggu paling lama")+": "+trace.soundLost+" / "+trace.longestReadGapMs+" ms",size=10f,color=AksaraUnifiedGlass.secondary)
    trace.transitions.takeLast(8).let{recent->
        val last=recent.lastOrNull()?.atMs?:0L
        recent.forEach{AksaraText("-"+(last-it.atMs)+" ms · "+it.from.wire+" → "+it.to.wire+" · "+it.why.take(60),size=10f,color=AksaraUnifiedGlass.secondary)}
    }
    val latency=state.latency
    val asr=state.asrMetrics
    val unavailable=uiLabel("Unavailable","Tiada ukuran")
    fun ms(value:Long?)=value?.let{"${it}ms"}?:unavailable
    fun count(value:Long?)=value?.toString()?:unavailable
    AksaraText(uiLabel("Voice latency · current turn","Latensi suara · giliran semasa"),size=12f,weight=600)
    AksaraText(uiLabel("ASR setup / gateway admission","Persediaan ASR / kemasukan gateway")+": "+ms(asr.setupMs)+" / "+ms(asr.admissionMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Speech stop → transcript / upstream final","Pertuturan berhenti → transkrip / akhir upstream")+": "+ms(latency.asrFinalMs)+" / "+ms(latency.gatewayAsrFinalMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Transcript → first text / model done","Transkrip → teks pertama / model siap")+": "+ms(latency.firstModelTextMs)+" / "+ms(latency.modelCompleteMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("GLM gateway admission / provider first / total","Kemasukan gateway GLM / teks provider / jumlah")+": "+ms(latency.gatewayGlmAdmissionMs)+" / "+ms(latency.gatewayGlmFirstTextMs)+" / "+ms(latency.gatewayGlmCompletionMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Transcript → TTS dispatch / TTS → first PCM","Transkrip → hantar TTS / TTS → PCM pertama")+": "+ms(latency.firstTtsRequestMs)+" / "+ms(latency.firstPcmMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("TTS gateway admission / upstream headers / PCM","Kemasukan gateway TTS / header upstream / PCM")+": "+ms(latency.gatewayAdmissionMs)+" / "+ms(latency.gatewayTtsHeaderMs)+" / "+ms(latency.gatewayFirstPcmMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Transcript → native write / playback head","Transkrip → tulis audio / kepala playback")+": "+ms(latency.firstNativeWriteMs)+" / "+ms(latency.firstPlaybackMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("Speech stop → native playback (not acoustic)","Pertuturan berhenti → playback native (bukan akustik)")+": "+ms(latency.endToPlaybackMs),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("ASR socket commits / finals / PCM frames","Commit ASR / final / bingkai PCM")+": "+count(asr.commitCount)+" / "+count(asr.finalCount)+" / "+count(asr.pcmFrameCount),size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("GLM provider dispatches / TTS requests","Penghantaran provider GLM / permintaan TTS")+": "+(latency.glmDispatchCount?.toString()?:uiLabel("Unavailable","Tiada ukuran"))+" / "+latency.ttsRequests,size=10f,color=AksaraUnifiedGlass.secondary)
    AksaraText(uiLabel("TTS input characters / last upstream completion / playback underruns","Aksara input TTS / akhir upstream / gangguan playback")+": "+latency.ttsRequestedCharacters+" / "+ms(latency.lastTtsUpstreamCompleteMs)+" / "+(latency.playbackUnderruns?.toString()?:uiLabel("Unavailable","Tiada ukuran")),size=10f,color=AksaraUnifiedGlass.secondary)
}
