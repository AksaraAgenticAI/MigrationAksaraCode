package my.aksara.nativeapp.feature.voice
import android.app.Application
import android.os.*
import android.speech.SpeechRecognizer as SR
fun main(args:Array<String>){
 val baseline=args.contains("baseline")
 fun reset(){SR.reset();AndroidSpeechPcmInput.all.clear();Handler.tasks.clear();SystemClock.now=0}
 val delays=listOf(3_000L,5_000L,10_000L,30_000L)
 for(purpose in listOf("dictation","notes","translation"))for(pause in delays){
  reset();val a=AksaraSpeechInput(Application());val text=mutableListOf<String>()
  check(a.start(purpose,onResult=text::add))
  val (_,request,c)=SR.starts.single()
  c.onSegmentResults(Bundle("aku mula bercakap"));c.onEndOfSpeech()
  // Fake OEM closes its own-mic endpoint after three seconds but keeps a descriptor open.
  if(!request.descriptor()){
   Handler.advance(3_000L);c.onError(SR.ERROR_NO_MATCH);Handler.advance(1_000L)
   if(baseline){check(SR.starts.size>1);a.cancel();continue}
  }else Handler.advance(pause)
  check(SR.starts.size==1&&a.owner==purpose&&!a.preparingDictation)
  c.onSegmentResults(Bundle("mula bercakap lagi sekarang"))
  a.finish()
  check(AndroidSpeechPcmInput.all.single().ended&&SR.stopCalls==0)
  c.onEndOfSegmentedSession()
  check(text==listOf("aku mula bercakap lagi sekarang"))
  c.onResults(Bundle("late junk"));Handler.advance(100_000)
  check(text.size==1&&SR.starts.size==1&&a.owner==null&&!VoiceCaptureOwner.lease.active)
 }
 if(baseline){println("12/12 baseline fixtures reproduced a second start");return}
 reset();run{
  val a=AksaraSpeechInput(Application());val text=mutableListOf<String>()
  a.start("notes",onResult=text::add)
  val callback=SR.starts.single().third
  callback.onPartialResults(Bundle("abaikan teks"))
  a.cancel();callback.onEndOfSegmentedSession();callback.onError(SR.ERROR_SERVER_DISCONNECTED)
  AndroidSpeechPcmInput.all.single().failure(true);Handler.advance(100_000)
  check(text.isEmpty()&&!VoiceCaptureOwner.lease.active&&SR.starts.size==1)
 }
 reset();run{
  val a=AksaraSpeechInput(Application());val text=mutableListOf<String>()
  a.start("dictation",onResult=text::add)
  SR.starts.last().third.onSegmentResults(Bundle("simpan ayat pertama"))
  val stale=SR.starts.last().third
  repeat(3){
   SR.starts.last().third.onError(SR.ERROR_SERVER_DISCONNECTED)
   Handler.advance(1_000)
  }
  stale.onResults(Bundle("jangan bocor ke sesi lain"))
  check(SR.starts.size==3&&text==listOf("simpan ayat pertama")&&a.error!=null&&!VoiceCaptureOwner.lease.active)
 }
 reset();run{
  val a=AksaraSpeechInput(Application());val text=mutableListOf<String>()
  a.start("notes",onResult=text::add)
  SR.starts.last().third.onSegmentResults(Bundle("teks masih ada"))
  Handler.advance(3_000);SR.starts.last().third.onError(SR.ERROR_NO_MATCH)
  check(!SR.starts.last().second.descriptor())
  val same=SR.starts.first().first
  repeat(3){
   Handler.advance(3_000);SR.starts.last().third.onError(SR.ERROR_NO_MATCH);Handler.advance(1_000)
  }
  check(SR.starts.size==4&&SR.starts.all{it.first===same}&&a.owner==null&&a.error!=null&&text==listOf("teks masih ada"))
 }
 reset();run{
  val a=AksaraSpeechInput(Application());val text=mutableListOf<String>()
  a.start("translation",finishOnUtterance=true,onResult=text::add)
  check(!SR.starts.last().second.descriptor())
  SR.starts.last().third.onResults(Bundle("turn selesai"))
  check(a.owner==null&&text==listOf("turn selesai")&&SR.starts.size==1)
 }
 reset();run{
  val a=AksaraSpeechInput(Application());val text=mutableListOf<String>()
  a.start("dictation",onResult=text::add)
  val callback=SR.starts.single().third
  callback.onSegmentResults(Bundle("dengar sebelum senyap"))
  Handler.advance(90_000)
  check(SR.starts.size==1&&a.owner=="dictation")
  callback.onPartialResults(Bundle("sambung selepas senyap"))
  callback.onError(SR.ERROR_INSUFFICIENT_PERMISSIONS)
  Handler.advance(1_000)
  check(SR.starts.size==1&&text==listOf("dengar sebelum senyap sambung selepas senyap")&&a.error!=null)
 }
 reset();run{
  val a=AksaraSpeechInput(Application());val text=mutableListOf<String>()
  a.start("notes",onResult=text::add)
  val old=SR.starts.single().third
  old.onPartialResults(Bundle("simpan draf"))
  AndroidSpeechPcmInput.all.single().failure(true)
  Handler.advance(1_000)
  check(SR.starts.size==2&&!SR.starts.last().second.descriptor())
  old.onResults(Bundle("ABAIAKAN"));a.finish()
  SR.starts.last().third.onResults(Bundle("sambungan baru"))
  check(text==listOf("simpan draf sambungan baru")&&SR.stopCalls==1&&!VoiceCaptureOwner.lease.active)
 }
 println("18/18 callback scenarios PASS, including 12 pause/EOF trials")
}
