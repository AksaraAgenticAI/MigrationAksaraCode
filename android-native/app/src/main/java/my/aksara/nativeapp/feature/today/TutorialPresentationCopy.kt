package my.aksara.nativeapp.feature.today

internal fun tutorialToolLabel(id:String,original:String,english:Boolean):String=if(english)original else when(id){
    "builder"->"Pembina Arahan";"readiness"->"Kesediaan Runtime";"fix"->"Penyelesaian Masalah";"tests"->"Ujian Keupayaan";"changes"->"Perubahan Baharu";else->original
}
internal fun tutorialDetected(value:Boolean?,english:Boolean):String=when(value){
    true->if(english)"Detected / permitted" else "Dikesan / diizinkan"
    false->if(english)"Unavailable" else "Belum tersedia"
    null->if(english)"Unverified" else "Belum disahkan"
}
internal fun tutorialSignalLabel(raw:String,english:Boolean):String=if(!english)raw else when(raw){
    "Internet disahkan Android"->"Internet validated by Android"
    "Cortex Ubuntu dikesan"->"Cortex Ubuntu detected"
    "Kali dikesan"->"Kali detected"
    "FFmpeg dikesan"->"FFmpeg detected"
    "Python dikesan"->"Python detected"
    "Hermes dikesan"->"Hermes detected"
    "OpenCode dikesan"->"OpenCode detected"
    "Kebenaran lokasi"->"Location permission"
    "Kebenaran mikrofon"->"Microphone permission"
    "Notifikasi Android"->"Android notifications"
    "Memori dalam sesi"->"Session memory"
    "Studio cloud · semak provider/kuota"->"Studio cloud · check provider/quota"
    else->raw
}
internal fun tutorialFixCopy(fix:TutorialIntelligence.Fix,english:Boolean):Pair<String,String>{
    if(!english)return fix.title to fix.advice
    return when(fix.lesson){
        "routing"->"Provider / quota" to "Refresh Adaptive AI and check the provider. Avoid repeatedly running benchmarks."
        "providers"->"Authentication" to "Check backend or agent provider configuration; do not paste API keys into Chat."
        "runtime-status"->"Backend / Internet" to "Check the connection and gateway status. Retry only when appropriate."
        "packages"->"Linux / dependencies" to "Inspect the active Linux runtime and detected binaries before setup."
        "team"->"Agent" to "Inspect the agent slot, View Logs, installation and provider. Do not repeatedly repair a recurring ownership failure."
        "monitor"->"RAM / thermal / storage" to "Reduce resolution, duration or concurrent tasks; inspect device resources."
        "background-agent"->"Background / notifications" to "Check notification permission, OS limits and battery settings."
        "recovery"->"Queue / recovery" to "Check the ID and state; do not blindly repeat an external action."
        "artifacts"->"Files / export" to "Check the artifact index and available storage. Use Individual files on a bundle."
        else->fix.title to fix.advice
    }
}
internal fun tutorialCheckLesson(raw:String,english:Boolean):String {
    if(!english)return raw
    return TutorialRegistry.lessons.firstOrNull{it.title==raw}?.let{TutorialEnglish.lesson(it).title}?:raw
}
internal fun tutorialCheckDetail(raw:String,english:Boolean):String=if(!english)raw else when(raw){
    "Artifact lookup memerlukan ID sebenar"->"Artifact lookup requires the actual ID"
    "Template parser; ID sebenar diperlukan"->"Template parser; actual ID required"
    "Laluan chat/UI; uji dengan pengguna"->"Chat/UI route; user testing required"
    "Parser menolak contoh"->"Parser rejected the example"
    else->raw // Actual parser diagnostics remain intact.
}
internal fun tutorialChangelogCopy(version:String,raw:String,english:Boolean):String=if(!english)raw else when(version){
    "Unified Runtime V25"->"Queue, foreground Chat, checkpoints, notifications, individual files and provider benchmarks."
    "Autonomous Workspace V7–V15"->"Project DAG, native Office exports, research, agent teams and Studio pipeline."
    "Autonomous Master V6"->"Dynamic scenes, Python runtime and advanced media execution."
    "Tutorial V1–V10"->"Today cards, combined clock/weather, offline registry, search, examples and Chat drafts."
    "Tutorial V11–V20"->"Intent search, command builder, readiness, guided steps, troubleshooting, local knowledge and parser checks."
    "Tutorial V21"->"Separate clock/weather cards, dedicated tutorial glyphs, input validation, command-specific setup and continuous scrolling."
    else->raw
}
internal fun tutorialBuilderError(raw:String?,english:Boolean):String{
    if(!english)return raw?.takeUnless{it=="Failed requirement."}?:"Semak parameter yang dipilih."
    return when(raw){
        "Masukkan topik, objektif atau kod dahulu."->"Enter a topic, objective or code first."
        "Topik mesti tidak melebihi 2000 aksara dan bebas aksara NUL."->"The topic must be at most 2000 characters with no NUL characters."
        "Pilih durasi 1–300 saat, 720p/1080p, 24/30 FPS dan nisbah 16:9/9:16."->"Select 1–300 seconds, 720p/1080p, 24/30 FPS and 16:9/9:16."
        "Subjek video mesti satu baris."->"The video subject must be a single line."
        "Subjek mengandungi parameter bercanggah; masukkan subjek sahaja."->"The subject contains conflicting parameters; enter the subject only."
        null,"Failed requirement."->"Check the selected parameters."
        else->raw
    }
}
