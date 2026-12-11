package my.aksara.nativeapp.feature.chat

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.linux.LinuxMonitorSnapshot
import java.io.File

/** Typed metadata signals only. No cross-module mutable chat state or arbitrary task engine. */
internal object NativeEcosystemBridge {
    data class Activity(val chat:Int=0,val voice:Int=0,val research:Int=0)
    private val activity=MutableStateFlow(Activity())
    val events=activity.asStateFlow()
    fun chatCompleted(){activity.update{it.copy(chat=it.chat+1)}}
    fun voiceCompleted(count:Int){if(count>0){activity.update{it.copy(voice=it.voice+count)};NativeRuntimeBus.publish("voice","completed")}}
    fun researchCompleted(){activity.update{it.copy(research=it.research+1)};NativeRuntimeBus.publish("research","completed")}
    data class Proposal(val id:String,val command:String,val expires:Long)
    private val choices=mapOf("kernel" to "uname -a","disk" to "df -h","python" to "python3 --version","gcc" to "gcc --version","packages" to "dpkg-query -W")
    private val proposal=MutableStateFlow<Proposal?>(null)
    val pending=proposal.asStateFlow()
    @Synchronized fun prepare(id:String,now:Long=android.os.SystemClock.elapsedRealtime()):Proposal?{
        val command=choices[id]?:return null
        return Proposal(id,command,now+120000).also{proposal.value=it}
    }
    @Synchronized fun take(id:String,now:Long=android.os.SystemClock.elapsedRealtime()):String?{
        val value=proposal.value?:return null
        if(value.id!=id)return null
        proposal.value=null
        return value.command.takeIf{now<=value.expires}
    }
    @Synchronized fun clear(){proposal.value=null}
    fun reset(){clear();activity.value=Activity();NativeRuntimeBus.reset()}
    fun answer(context:Context,question:String):String?{
        my.aksara.nativeapp.feature.today.TutorialIntelligence.answer(question)?.let{return it}
        val q=question.trim().lowercase(java.util.Locale.ROOT)
        if(q.startsWith("diagnostik linux:")){
            val id=q.substringAfter(':').trim()
            val p=prepare(id)?:return "Pilihan diagnostik: kernel, disk, python, gcc, packages. Tiada arahan shell bebas diterima."
            return "Cadangan diagnostik disediakan: `"+p.command+"`. Buka Aksara Linux, salin cadangan dalam masa dua minit dan jalankan sendiri jika sesuai. Tiada arahan telah dilaksanakan."
        }
        if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW && q.trimEnd('?','!','.') in setOf("apa itu cortex engine","apa itu cortex","cortex engine","apa itu aksara linux","apa itu native elf loader")) return LinuxMigrationContext.runtimeInstruction(context)
        if(q.trimEnd('?','!','.') in setOf("apa itu aksara unified execution engine","aksara unified execution engine","unified execution engine","status unified execution engine")){
            return "Aksara Unified Execution Engine menggunakan pemilik tugasan, journal, artifact dan cancellation sedia ada. Native Android mempunyai laluan resize dan putaran imej 90/180/270 darjah berhad (putaran maksimum 2048 piksel setiap sisi) dan eksport teks lampiran yang telah diekstrak ke PDF, DOCX atau TXT tanpa inferens, serta mute trek video H.264 dan ekstrak trek AAC melalui remux Android berhad; Cortex Ubuntu dan cloud kekal laluan berasingan mengikut kemampuan serta izin. Automatic Code dan Main Chat berkongsi pemilihan agent sebelum execution, dengan sesi terikat pada backend asal. Engineering Runtime menguji initialize LSP clangd, gopls, rust-analyzer, TypeScript dan Pyright secara berhad serta respons permulaan GDB MI tanpa target atau attach; inspector menggunakan supervisor sedia ada dan mencuba diagnostik clangd pada dokumen C++ sintetik, bukan sumber pengguna. Ujian setara initialize dan diagnostik sintetik lulus pada hos Linux berasingan, bukan Android Cortex; pariti agent dan integrasi editor penuh belum disahkan. Checkpoint Cortex disimpan sebelum dispatch; kegagalan selepas dispatch tanpa hasil disahkan kekal Outcome Unknown, tanpa replay automatik. GitHub CLI hanya melaporkan akaun aktif unik; pemilihan ambigu kekal Unverified. Native Android juga menerima trim audio dari 5 hingga 10 saat (AAC MP4/M4A) pada sempadan sampel dalam tempoh sumber diketahui, tanpa re-encoding atau inference; output M4A bermula pada timestamp sifar. Main Chat Cortex OpenCode menggunakan private API bridge yang sama dengan Code; terminal mesti terikat job, session dan inbox admission. Main Chat finite berhenti jika permission interaktif diperlukan tanpa meluluskan tool secara automatik; approval interaktif kekal di Code. CLI bukan Cortex kekal dengan bukti step stop dan tool call. Hermes Main Chat menggunakan bridge stream JSON finite yang sama dengan Code, memerlukan padanan job/session/admission dan resit akhir exit 0. Tiada kelulusan automatik. Resit yang tidak disahkan kekal Outcome Unknown; queue dijeda secara durable dan tidak memainkan semula tugasan unknown. Main Chat dan Code berkongsi pemeriksaan identiti receipt. Code mengikat terminal OpenCode kepada job, session dan inbox admission; Hermes kepada session dan admission yang telah diikat. Event session asing atau terminal tidak sah tidak diterima. Main Chat dan Code menggunakan pembaca bukti terminal yang sama; Code memerlukan penutupan approval interaktif yang sepadan, Main Chat finite tidak meluluskan tool automatik. Event JSON rosak membatalkan bukti kejayaan. Chat dan Code berkongsi registry proses milik Aksara dengan skop cancellation berasingan; Code tanpa bukti terminal kekal Outcome Unknown kecuali penolakan sebelum mula dibuktikan. Native crop image: 0,0,512,512 memotong satu imej JPEG/PNG/WebP berdasarkan koordinat piksel sumber yang didekod (maksimum 2048 setiap sisi), tanpa resize atau inference. Workspace Symbols dan Workspace Diagnostics menggunakan snapshot fail C/C++, Python, Go dan JavaScript/TypeScript melalui clangd, Pyright, gopls atau TypeScript Language Server yang telah dipasang. Simbol memerlukan capability documentSymbol dan respons sepadan; diagnostik memerlukan URI dokumen sepadan. Permintaan edit atau command daripada server ditolak; server tiada atau respons tidak lengkap tidak dianggap disahkan. Logik crop lulus 6/6 pada hos tempatan, permintaan documentSymbol setara lulus pada hos Linux; Android dan pariti editor penuh belum disahkan. Warna semantik global membezakan bukti Online, Ready, Verified, Installed, Private dan Degraded; paparan status yang dimigrasi ikut bahasa UI, English default dan Malay pilihan, tanpa menukar identifier, nama produk atau bahasa chat. Audit patch sumber bukan bukti keseragaman semua skrin atau visual peranti. Queue agent luar yang telah bermula tanpa artifak disahkan kekal unknown walaupun ada checkpoint lain. Workspace Diagnostics menggunakan maksimum empat snapshot UTF-8 tempatan (64 KiB setiap fail) dengan language server sepadan, tanpa symlink atau konfigurasi build projek, bukan editor LSP penuh. Source Editor dalam preview artifak workspace membolehkan edit buffer UTF-8, semak diagnostik dan simbol tanpa menulis fail asal, salin buffer atau simpan revisi berasingan tanpa overwrite. Hover, label completion dan permintaan definisi berdasarkan kursor menggunakan inspector terhad yang sama; definisi setempat boleh memilih offset UTF-16 dalam buffer. Edit atau arahan daripada server ditolak, lokasi luaran tidak dibuka, cadangan tidak digunakan secara automatik. Project LSP ialah sesi ruang kerja dengan izin eksplisit, URI fail dan root projek sebenar, versi dokumen dan satu proses language server untuk maksimum 32 permintaan. Menyokong diagnostik, simbol, hover, label completion dan navigasi definisi fail sama atau merentas fail yang disahkan; diagnostik tanpa versi selepas edit tidak diterima sebagai bukti baharu. Save Copy tidak menulis ganti fail asal. Debug at Cursor menjalankan snapshot C/C++ milik supervisor selepas pengesahan, mengekalkan sesi GDB MI dengan breakpoint tepat, step over/into/out, continue, locals, stack dan stop. Kedua-duanya menggunakan controller dan supervisor workspace sedia ada, respons berurutan serta had sesi dan pembersihan. Clangd sebenar pada hos Linux dan GDB MI tiruan lulus ujian protokol terpilih; bukan bukti runtime Android, pariti agent penuh atau attach proses lain. Attach to Owned Run mengkompil dan memulakan buffer C/C++ selepas pengesahan, kemudian meminta GDB MI attach hanya kepada child hidup milik sendiri dengan parent, executable dan token mula Linux yang disahkan. PID daripada GDB dan bukti berhenti mesti sepadan, identiti disemak semula sebelum arahan berikut. Breakpoint tambahan di kursor disokong. Tiada attach PID arbitrari, peningkatan keistimewaan atau pintasan ptrace; sekatan peranti atau proses tamat awal dilapor Unverified. Regresi child sebenar dengan MI tiruan ditambah; bukan bukti ptrace sebenar. Laluan media berbayar eksplisit sedia ada mencatat Outcome Unknown sebelum satu POST berbayar; batal atau gagal selepas dispatch mengekalkan ketidakpastian tanpa replay, penerbitan artifak berjaya menutup checkpoint. Tiada provider atau hak langganan baharu. Arahan eksplisit /agent run premiumedit: MODEL SIZE QUALITY: prompt menerima tepat satu lampiran PNG/JPEG/WebP tempatan sehingga 3.6 MB, mengesahkan signature, menggunakan scheduler BYOK/Hybrid OpenAI sedia ada dan endpoint Images Edits multipart rasmi, serta berkongsi jurnal ketidakpastian satu POST dan penerbitan PNG disahkan. Tiada upload automatik, fallback atau retry. Source Editor turut menyediakan Save Original dengan pengesahan eksplisit melalui supervisor workspace: UTF-8 terhad, semakan konflik SHA-256, penolakan symlink atau hard link, penggantian atomik dalam direktori sama, pengekalan permission biasa dan resit sepadan. Penulis luar yang mengabaikan kunci workspace tidak mendapat jaminan compare-and-swap atomik. Regresi host ditambah; provider dan peranti belum disahkan. Untuk operasi video Gemini yang ID responsnya diterima dan disimpan, checkpoint private menyimpan resit dan fingerprint SHA-256 credential, bukan key mentah. /agent run recovervideo: LOCAL_TASK_UUID membuat satu GET baca sahaja dengan credential asal, mengesahkan identiti dan completion, mengimport video disahkan sebagai artifak baharu serta menandakan checkpoint asal recovered. Tiada POST, replay automatik atau pemulihan ID operasi yang tidak diterima. Kedua-dua laluan engineering berkongsi inventori SKILL.md workspace terhad tanpa dakwaan pemasangan, loading atau execution. Implementasi sumber; provider dan peranti belum disahkan. Debugger Target Test cuba bina executable sintetik milik Aksara dan memerlukan breakpoint, step, nilai pemboleh ubah target sebenar serta sambungan sehingga keluar normal dalam GDB; tanpa attach proses lain atau menjalankan executable pengguna. Bukti runtime Android belum disahkan. Ujian setara clangd lulus 4/4 pada hos Linux; GDB tiada pada hos itu dan Android Cortex belum disahkan. Ini implementasi kod, bukan bukti pariti runtime. OpenCode/Hermes belum disahkan setara dan tidak dibuang. Whisper Base Q5 kekal Evaluating; pipeline APK memasukkan JNI untuk penilaian, bukan bukti inference ARM64 atau kelulusan model. Tiada dakwaan pengaktifan penuh."
        }
        if(q=="status linux"){
            if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) return LinuxMigrationContext.runtimeInstruction(context)+" Semak Runtime dan Doctor untuk bacaan sebenar."
            val rows=LinuxMonitorSnapshot.sessions.value
            return "Sesi PTY dilaporkan: "+rows.size+"; berjalan: "+rows.count{it.running&&!it.ended}+". Ini snapshot aplikasi, bukan output arahan Linux."
        }
        if(q=="status peranti"){
            val s=AksaraRuntimeSampler.sample(context)
            return "RAM: "+s.memory+"\nStoran: "+s.storage+"\nHeap: "+s.heap+"\nBateri: "+s.battery+"\nThermal: "+s.thermal+"\nRangkaian: "+s.network+"\nSnapshot OS setempat; tiada data dihantar ke model."
        }
        if(q=="status workspace"){
            val root=File(context.filesDir,"linux-workspace")
            if(!root.isDirectory)return "Workspace Linux belum tersedia."
            val rows=WorkspaceExplorerPolicy.list(root,emptyList())
            return "Workspace: "+rows.count{it.directory}+" folder dan "+rows.count{!it.directory}+" fail pada aras utama yang disenaraikan. Tiada kandungan fail dibaca atau dihantar."
        }
        return null
    }
}
