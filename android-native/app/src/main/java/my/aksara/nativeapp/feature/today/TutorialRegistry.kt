package my.aksara.nativeapp.feature.today

/** Offline, source-owned documentation. Commands are examples, never auto-executed. */
internal object TutorialRegistry {
    const val VERSION="V23"
    const val TITLE="Aksara AI Tutorial"
    const val SUBTITLE="Master the Intelligence"
    enum class Need { NATIVE, INTERNET, KALI, FFMPEG, PYTHON, HERMES, OPENCODE, LOCATION, MIC, NOTIFICATIONS, MEMORY, STUDIO }
    enum class Route { GUIDE, CHAT, AGENT, STATUS, CONTROL, TEMPLATE }
    data class Example(val text:String,val route:Route=Route.AGENT)
    data class Lesson(val id:String,val title:String,val purpose:String,val steps:String,val engine:String,
        val requirements:Set<Need> = emptySet(),val examples:List<Example> = emptyList(),val trouble:String="",val keywords:String="")
    data class Category(val id:String,val title:String,val icon:String,val lessons:List<Lesson>)
    private fun e(text:String,route:Route=Route.AGENT)=Example(text,route)
    private fun l(id:String,title:String,purpose:String,steps:String,engine:String,
        needs:Set<Need> = emptySet(),examples:List<Example> = emptyList(),trouble:String="",keywords:String="")=
        Lesson(id,title,purpose,steps,engine,needs,examples,trouble,keywords)
    private val cloud=setOf(Need.INTERNET)
    private val native=setOf(Need.NATIVE)
    private val agent=native+Need.INTERNET
    private val kali=native+Need.KALI
    private val media=kali+Need.FFMPEG
    private val legacyCategories=listOf(
        Category("start","Getting Started","start",listOf(
            l("navigation","Navigasi Aksara","Tiga ruang utama tanpa menu berlebihan.","Tekan ikon menu di kiri header Chat untuk Dashboard. Gunakan tab Chat | Code untuk bertukar ruang kerja. Buka Tutorial Library daripada Dashboard.","Native UI",trouble="Jika dialog terbuka, tutup sebelum swipe.",keywords="home dashboard gesture"),
            l("first-chat","Mula berbual","Tanya dalam bahasa santai atau teknikal.","Tulis soalan dan tekan Send. Chat memilih laluan mengikut tugasan.","Adaptive AI",cloud,listOf(e("Terangkan relativiti dalam bahasa santai",Route.CHAT)),"Semak sambungan dan status provider."),
            l("quick","Akses pantas","Gunakan kapsul, Portal, carian dan Settings.","Buka ikon pada header atau chatbox. Gunakan widget Android untuk akses dari home screen.","Native navigation",keywords="portal hub settings widget")
        )),
        Category("chat","Bilik Antara","chat",listOf(
            l("stream","Chat & Streaming","Respons dipaparkan secara berperingkat.","Taip arahan biasa. Henti membatalkan respons; Cuba semula pada hasil yang belum lengkap.","Chat runtime",cloud,trouble="Semak status provider jika respons tergantung."),
            l("attachments","Lampiran","Bawa teks dokumen, gambar atau fail yang disokong ke chat.","Tekan ikon lampiran, pilih fail, semak pilihan. Upload besar memerlukan kelulusan berasingan. Buang lampiran sebelum arahan agent yang tidak menyokongnya.","Attachment reader & gateway",cloud,trouble="Native project menyokong teks dokumen diekstrak; binary/media belum dipindah automatik ke agent."),
            l("history","Sejarah, Edit & Cabang","Guna semula mesej tanpa memadam sejarah lain.","Tekan Guna semula, Edit, Cabang, Jana semula atau Butiran pada mesej yang layak. Sejarah boleh dicari dan dieksport.","Session store"),
            l("live-execution","Live Execution","Lihat langkah sebenar dan feedback.","Semasa tugasan, lihat tool yang berjalan. Butiran respons menunjukkan provider/model jika tersedia. Feedback boleh diberi pada jejak yang menyokongnya.","Native trace",native)
        )),
        Category("adaptive","Adaptive AI","adaptive",listOf(
            l("routing","Routing & Fallback","Laluan inferens dipilih mengikut keupayaan, konteks dan keadaan sebenar; penjanaan imej dan Aksara Local mempunyai peranan berasingan.","Buka AI Models pada chatbox. Adaptive memilih laluan mengikut kemampuan, keadaan dan kebenaran; BYOK dan Hybrid menghormati konfigurasi pengguna. Status sambungan bukan bukti setiap model mampu menjawab.","Gateway & Adaptive Orbit",cloud,listOf(e("status adaptive ai",Route.CHAT)),"Online/Ready bukan jaminan semua model mampu menjawab; Degraded bermaksud sebahagian laluan bermasalah."),
            l("providers","Provider Inventory","Senarai model dan provider aktif dirujuk daripada AI Models. Ketersediaan bergantung pada konfigurasi, kesihatan, kemampuan dan kuota sebenar.","Tekan provider untuk melihat maklumat konfigurasi yang dilaporkan. Masukkan kunci peribadi melalui BYOK, bukan dalam mesej Chat.","Provider registry",cloud),
            l("benchmark","Provider Benchmark","Uji readiness, latency dan kontrak respons.","Pasang Kali Linux, Hermes dan OpenCode melalui Agentic AI dahulu (polisi setup Aksara). Benchmark menggunakan gateway dan kuota; hasil dipaparkan terus dalam Chat.","Gateway benchmark",agent+Need.KALI+Need.HERMES+Need.OPENCODE,listOf(e("/agent benchmark providers"),e("/agent metrics",Route.STATUS)),"Bukan skor IQ; gateway lama atau provider tidak tersedia boleh menyebabkan hasil separa.")
        )),
        Category("thinking","Thinking Engine","thinking",listOf(
            l("modes","Thinking Mode","Strategi pemprosesan mengikut permintaan.","Tekan Thinking Mode untuk pilih mod dan baca jejak. Bajet token dan effort ialah sasaran yang adaptif.","Native reasoning",native,trouble="Mod tidak menjamin jawapan sempurna atau semua provider mempunyai reasoning yang sama."),
            l("reasoning","Adaptive reasoning","Bezakan strategi, effort, provider dan outcome.","Buka butiran Thinking selepas respons. Lihat metadata yang benar-benar dilaporkan, bukan chain-of-thought dalaman.","Native trace",native)
        )),
        Category("voice","Voice Chat","voice",listOf(
            l("live","Gemini Live Voice","Perbualan suara dua hala.","Tekan Voice Chat, benarkan mikrofon dan mulakan sesi. Pilih gaya bahasa dan volume; End Session untuk tamat.","Gemini Live",cloud+Need.MIC,trouble="Semak akses Gemini Live dan kebenaran mikrofon."),
            l("audio-route","Bluetooth & audio routing","Pilih input/output sebenar.","Buka pilihan laluan suara, pilih Automatik atau peranti. Semak label MIC dan SUARA selepas Android merutekan audio.","Android audio",setOf(Need.MIC),trouble="Sambungkan semula Bluetooth jika output masih pada speaker."),
            l("voice-correction","Kapsyen & pembetulan","Betulkan teks yang didengar apabila pilihan tersedia.","Tekan Betulkan, semak teks dan hantar pembetulan sebagai giliran baharu. Audio asal tidak diubah.","Voice session",cloud+Need.MIC)
        )),
        Category("autonomous","Autonomous Core","autonomous",listOf(
            l("unified-agent","Unified /agent","Gunakan satu arahan untuk pemerhatian native, dokumen, projek kod, media dan hasil kerja.","Nyatakan tindakan dan hasil yang kau mahu. Untuk projek bebas gunakan /agent run project: jika arahan biasa tidak sepadan dengan laluan yang tersedia. Semak /agent capabilities dan /agent skills dahulu.","Autonomous + Native Tools",agent,listOf(e("/agent buat PDF tentang relativiti"),e("/agent run project: bina dashboard HTML CSS JavaScript dan uji"),e("/agent capabilities",Route.STATUS)),"Capability bergantung pada runtime, provider, permission dan format yang disokong. Jangan anggap hasil telah dijalankan tanpa bukti."),
            l("create","Penjanaan artifak","Hasilkan dokumen atau fail melalui arahan eksplisit.","Mulakan dengan /agent dan nyatakan hasil, topik serta format.","Artifact engine",agent,listOf(e("/agent buat PDF tentang relativiti"),e("/agent docx: Panduan sistem solar"),e("/agent report: Ringkasan projek Aksara"),e("/agent text: Senarai langkah belajar Python")),"Gunakan format sebenar; jangan gunakan prefix /autonomous lama."),
            l("native-transform","Native Attachment Execution","Ubah imej, ekstrak audio atau eksport teks secara tempatan tanpa inference.","Lampirkan satu JPEG/PNG/WebP untuk resize atau putaran; satu MP4/M4A dengan trek AAC untuk audio M4A, atau H.264 untuk mute video. Eksport PDF/DOCX/TXT memerlukan teks lampiran yang sudah diekstrak.","Android Native",native,listOf(e("/agent resize image: 1024 px"),e("/agent rotate image by 90 degrees"),e("/agent crop image: 0,0,512,512"),e("/agent mute video"),e("/agent extract audio as m4a"),e("/agent trim audio from 5 to 10 seconds"),e("/agent export attached text as pdf")),"Media maksimum 3.6 MB dan 10 minit; trim audio pada sempadan sampel AAC dalam tempoh sebenar, bukan pemotongan tepat aras waveform. Remux sahaja, bukan transcode. Putaran dan crop maksimum 2048 piksel setiap sisi; crop x,y,width,height mesti dalam imej asal. Pengesahan runtime masih diperlukan."),
            l("tutorial-knowledge","Tanya Aksara tentang fungsi","Baca registry tutorial terus daripada chat tanpa menjalankan tugasan.","Taip tutorial: nama fungsi. Jawapan menggunakan panduan offline yang sama dengan UI.","Tutorial Registry",native,listOf(e("tutorial: video",Route.CHAT),e("tutorial: queue",Route.CHAT))),
            l("auto","Semantic Artifact Planner","Pilih format apabila pengguna meminta fail secara umum.","Nyatakan apa yang perlu disampaikan. Planner tidak diberi kuasa menjalankan shell bebas.","Adaptive AI",agent,listOf(e("/agent auto: hasilkan fail panduan belajar fizik"))),
            l("code-source","Kod sumber Python","Menjana fail Python tanpa menjalankan kod.","Minta fail skrip, kemudian semak kandungannya sebelum pelaksanaan.","Source export",agent,listOf(e("/agent buat skrip Python tentang kalkulator")),"Penjanaan kod bukan bukti kod telah diuji. Jika mahu cipta dan jalankan ujian, nyatakan kedua-dua tindakan dalam /agent atau gunakan run project.")
        )),
        Category("agentic","Agentic AI","agentic",listOf(
            l("hermes","Hermes Agent","Analisis dan perancangan melalui agent terpasang.","Buka Agentic AI dan Launch Hermes untuk setup provider. Arahan run memberi kelulusan eksplisit.","Hermes",agent+Need.KALI+Need.HERMES,listOf(e("/agent run hermes: analisis teori relativiti")),"Semak konfigurasi Hermes di Kali jika gagal."),
            l("opencode","OpenCode","Agent coding melalui Kali.","Launch OpenCode untuk setup. Gunakan projek build untuk kerja berbilang fail dan ujian; arahan biasa boleh hanya memberi hasil teks.","OpenCode",agent+Need.KALI+Need.OPENCODE,listOf(e("/agent run opencode: cadangkan skrip Python"),e("/agent run project: bina kalkulator HTML CSS JavaScript dan uji"))),
            l("autoagent","Agent automatik","Pilih agent terpasang mengikut tugasan.","Nyatakan arahan run autoagent. Pilihan alternatif hanya dibuat sebelum kerja bermula.","Agent router",agent+Need.KALI,listOf(e("/agent run autoagent: buat skrip Python tentang kalkulator")),"Sekurang-kurangnya Hermes atau OpenCode mesti tersedia."),
            l("team","Team Mode","Hermes merancang dan menyemak, OpenCode membina dan boleh membaiki.","Gunakan run team untuk projek yang memerlukan kedua-dua agent. Semak README, manifest dan keputusan ujian sebenar.","Hermes + OpenCode",agent+Need.KALI+Need.HERMES+Need.OPENCODE,listOf(e("/agent run team: bina kalkulator Python dan uji")),"Review agent bukan bukti bebas; kedua-dua provider agent perlu dikonfigurasi.")
        )),
        Category("workspace","Project Workspace","workspace",listOf(
            l("dag","Projek native & dependency","Gabung beberapa hasil dalam satu projek.","Nyatakan semua deliverable dan susunan. DAG menyimpan langkah dan checksum; projek boleh mempunyai sehingga 32 langkah.","Autonomous Workspace",agent,listOf(e("/agent buat PDF dan PPTX tentang neuron"),e("/agent project: analisis konsep relativiti dan hasilkan PDF serta PPTX"))),
            l("build-project","Projek Linux bebas","Bina aplikasi, simulasi atau media melalui agent.","Run project menggunakan tool terpasang. Agent meletakkan hasil di deliverables; bundle mengandungi fail dan manifest.","Agent project builder",agent+Need.KALI,listOf(e("/agent run project: bina laman web interaktif bertema Aksara AI")),"Semak README dan fail; tiada jaminan semua dependency terpasang."),
            l("resume-project","Checkpoint & Resume","Sambung projek native tanpa mengulang artifak yang masih sah.","Lihat ID projek, kemudian gantikan placeholder dengan UUID sebenar.","Project journal",native,listOf(e("/agent projects",Route.STATUS),e("/agent projectresume: ID_PROJEK",Route.TEMPLATE)),"Projek agent bebas tidak semestinya boleh disambung seperti DAG native. Untuk video native gunakan ID checkpoint video, bukan ID projek."),
            l("queue","Priority Queue","Susun tugasan berbilang baris; ! untuk tinggi, ~ untuk rendah.","Satu arahan setiap baris. Queue menyimpan resit hasil dan keadaan. Tambah tugas semasa queue aktif.","Queue scheduler",native,listOf(e("/agent queue:\n! buat PDF tentang neuron\nbuat PPTX tentang neuron\n~ buat CSV tentang inventori"),e("/agent queue add: buat PDF tentang sistem solar",Route.CONTROL),e("/agent queue status",Route.STATUS),e("/agent queue resume: ID_QUEUE",Route.TEMPLATE)),"Had 64 tugasan per queue; tugas yang terganggu tidak semestinya boleh dimainkan semula.")
        )),
        Category("background","Background Runtime","background",listOf(
            l("background-chat","Chat di background","Teruskan respons ketika berpindah aplikasi apabila OS membenarkan.","Mulakan chat; benarkan notifikasi Android. Tekan Home, buka semula aplikasi melalui notifikasi.","Chat foreground service",setOf(Need.NOTIFICATIONS),trouble="Force Stop, sekatan bateri dan OS boleh menghentikan proses; tidak semua panel hidup selepas ditutup."),
            l("background-agent","Autonomous di background","Tugasan agent mempunyai foreground service dan progress.","Mulakan /agent; perhatikan status bar. Ketik notifikasi untuk kembali. Semak hasil selepas selesai.","Autonomous foreground service",native+Need.NOTIFICATIONS,listOf(e("/agent status",Route.STATUS)),"Notifikasi perlu diizinkan; Android mengehadkan masa foreground service."),
            l("controls","Pause, Continue & Stop","Kawal queue yang sedang berjalan.","Pause menunggu tugas aktif selesai; Continue menyambung queue. Stop membatalkan tugasan aktif.","Runtime controls",native,listOf(e("/agent pause",Route.CONTROL),e("/agent continue",Route.CONTROL),e("/agent stop",Route.CONTROL)),"Pause bukan pembekuan segera proses Linux."),
            l("recovery","Recovery selepas gangguan","Cari checkpoint dan sambung jika tersedia.","Buka notifikasi recovery atau lihat projek/queue. Kerja luar yang telah bermula tidak diulang secara membuta tuli.","Recovery worker",native,listOf(e("/agent status",Route.STATUS),e("/agent queue status",Route.STATUS)))
        )),
        Category("studio","Studio Antara","studio",listOf(
            l("generate-image","FLUX & Cloud Image","Jana imej dari prompt, pilih model dan nisbah yang disokong.","Buka Studio Antara; pilih model, prompt dan Jana Imej. Guna idea/template atau Perkemas jika perlu.","Studio V3",cloud+Need.STUDIO,listOf(e("Buat gambar galaksi dengan warna emas dan biru",Route.CHAT),e("/agent image: Galaksi emas dan biru")),"Kuota/model cloud boleh berubah; nisbah dan seed bergantung model."),
            l("variation","Galeri & Variasi","Buka, eksport, guna semula prompt dan ulang imej.","Pilih rekod Studio; Variasi tersedia pada model yang menyokongnya. Padam sejarah hanya selepas mengesahkan.","Studio history",cloud+Need.STUDIO),
            l("horde","AI Horde & Inpainting","Jana atau edit melalui worker sukarelawan.","Pilih AI Horde, mode image-to-image atau inpainting, imej dan mask. Putih diubah, hitam dikekalkan.","AI Horde",cloud+Need.STUDIO,trouble="Imej dihantar ke sukarelawan; jangan guna imej sensitif. Saiz 512×512."),
            l("studio-video","Studio → Video","Imej Studio boleh menjadi dependency latar video native.","Minta projek imej dan video menggunakan imej itu sebagai latar; kedua-dua hasil perlu disahkan.","Studio + Canvas + FFmpeg",media+Need.INTERNET+Need.STUDIO,listOf(e("/agent project: hasilkan imej galaksi dan video animasi neuron 10 saat menggunakan imej itu sebagai latar")),"Bergantung pada gateway Studio, planner dan renderer.")
        )),
        Category("audio","Studio Audio","audio",listOf(
            l("tts","Text-to-Speech","Jana audio pertuturan atau muzik melalui provider yang dikonfigurasi.","Buka Studio Audio atau gunakan arahan media berparameter dalam Chat. Permintaan provider berbayar memerlukan kelulusan pengguna.","Gemini / Groq TTS / BYOK media",cloud,listOf(e("/agent run premiumspeech: openai/gpt-audio-1.5 alloy wav: Selamat datang ke Aksara"),e("/agent run premiummusic: openrouter/google/lyria-3-clip-preview default mp3: Melodi piano santai")))
        )),
        Category("media","Media & Animation","media",listOf(
            l("animation","Dynamic Animation","Jana animasi sebenar: neuron, suria, gelombang, partikel, bandul, projektil dan kubus 3D.","Nyatakan subjek dan tempoh. Renderer senyap; 1–300 saat, 24/30 FPS, 720p/1080p, 16:9/9:16.","Canvas + Kali FFmpeg",media,listOf(e("/agent buat video animasi neuron 10 saat"),e("/agent buat video sistem suria 15 saat 9:16"),e("/agent buat video kubus 3D 10 saat"),e("/agent buat video carta bar: A=10, B=20"),e("/agent resume: ID_VIDEO",Route.TEMPLATE)),"Mulakan 720p 10 saat; 1080p/30 FPS memerlukan lebih banyak sumber daripada 720p/24 FPS."),
            l("custom-animation","Custom Scene","Animasi bentuk, teks, anak panah dan keyframe.","Terangkan visual, label dan gerakan. Renderer menerima scene berstruktur, bukan video fotorealistik bebas.","Scene planner",media+Need.INTERNET,listOf(e("/agent buat video diagram aliran air dengan label 10 saat"))),
            l("advanced-media","Media bebas","Audio, narasi, 3D kompleks atau video menggunakan tool agent.","Gunakan run media dan nyatakan hasil MP4. Agent menghasilkan output, kemudian importer mengesahkan video.","Agent + Kali",agent+Need.KALI,listOf(e("/agent run media: buat animasi 3D neuron 10 saat dengan audio sintetik")),"Tool audio/3D dan provider agent mesti tersedia."),
            l("media-panel","Media Engine lokal","Ekstrak WAV atau klip MP4 daripada fail sedia ada.","Buka Media Engine di Portal, pilih media dan tempoh 1–300 saat, kemudian eksport hasil.","FFmpeg local",media,trouble="Had panel 256 MiB; klip stream-copy bergantung codec.")
        )),
        Category("linux","Kali Linux","linux",listOf(
            l("terminal","Terminal & pemasangan","Jalankan arahan Linux sendiri.","Swipe ke Kali. Jika belum dipasang, ikut prompt setup dan tunggu pemasangan. Gunakan tab terminal serta workspace.","Kali PRoot",setOf(Need.KALI),trouble="PRoot bukan root Android atau security sandbox; jaga fail dan kebenaran."),
            l("python","Python Runtime","Jalankan kod literal yang kau masukkan sendiri.","Gunakan /agent run python: untuk pelaksanaan eksplisit. Hasil stdout disimpan sebagai fail teks.","Kali Python",kali+Need.PYTHON,listOf(e("/agent run python: print(sum(range(101)))")),"Semak kod dan output sebelum guna. Kod dijana tidak dijalankan automatik."),
            l("packages","Pakej & setup","Pasang dependency yang tersenarai.","Semak skills; arahan setup memasang pakej yang dipilih melalui APT. Hermes/OpenCode melalui Launch sendiri.","APT / skill catalog",kali+Need.INTERNET,listOf(e("/agent skills",Route.STATUS),e("/agent run setup: numpy matplotlib"),e("senarai semua pakej linux",Route.CHAT)),"Perlu Internet, storan dan sumber peranti; jangan ulang setup secara membuta tuli."),
            l("linux-probe","Diagnostik Linux","Cadangan pemeriksaan kernel, disk, Python, GCC, pakej.","Taip diagnostik linux: kernel, disk, python, gcc atau packages. Salin cadangan dan jalankan sendiri dalam dua minit jika sesuai.","Native Bridge",native,listOf(e("diagnostik linux: kernel",Route.CHAT),e("status linux",Route.CHAT)),"Cadangan bukan bukti arahan telah dijalankan.")
        )),
        Category("research","Deep Research","research",listOf(
            l("research-panel","Kajian pelbagai sudut","Kumpul fakta, bukti primer, percanggahan dan sintesis.","Buka Deep Research dalam Settings; masukkan topik, Mula kajian, semak sumber dan Eksport MD. Pilih checkpoint/notifikasi jika perlu.","Deep Research Engine",cloud,trouble="Menutup panel boleh menghentikan kerja; sumber dilaporkan backend, bukan pengesahan setiap dakwaan."),
            l("research-project","Research sebagai projek","Gabung bukti dengan dokumen atau presentation.","Minta kajian dan deliverable melalui /agent. Semak status partial jika bukti tidak cukup.","Workspace research",agent,listOf(e("/agent project: kaji relativiti dan hasilkan PDF serta PPTX")),"Jangan anggap semua rujukan tepat tanpa semakan.")
        )),
        Category("data","Data & Artifacts","data",listOf(
            l("tables","CSV & Excel","Jana jadual dengan nilai berjenis.","Nyatakan kolum dan data. XLSX native ialah spreadsheet asas, bukan engine formula kompleks.","Native serializer",agent,listOf(e("/agent csv: Jadual A=10, B=20"),e("/agent xlsx: Inventori contoh dengan nama dan kuantiti")),"Data contoh perlu dilabel; semak hasil dalam aplikasi Office."),
            l("slides","PowerPoint","Jana presentation boleh diedit.","Nyatakan topik dan bilangan slaid. Eksport native ialah slaid teks asas.","Native PPTX",agent,listOf(e("/agent buat PPTX tentang neuron"))),
            l("structured","JSON & HTML","Jana data JSON atau laporan HTML statik.","Gunakan format eksplisit. Untuk aplikasi web interaktif gunakan projek agent.","Native serializer",agent,listOf(e("/agent json: objek dengan nama Aksara dan versi 25"),e("/agent html: laporan ringkas sistem solar"))),
            l("artifacts","Open, Save & Share","Akses hasil individu tanpa mengeluarkan keseluruhan ZIP.","Gunakan Fail individu pada kad bundle; pilih fail dan simpan. Artifak native boleh diakses semula menggunakan ID.","Artifact index",native,listOf(e("/agent artifacts",Route.STATUS),e("/agent artifact: ID_ARTIFAK",Route.TEMPLATE)),"Manifest menyemak struktur dan checksum, bukan correctness semantik.")
        )),
        Category("intelligence","Aksara Intelligence","intelligence",listOf(
            l("learning","Learning & Reflection","Perhatikan metrik dan maklum balas untuk memahami tingkah laku engine.","Buka Aksara Intelligence/Settings dan periksa runtime trace. Learning bergantung pada tetapan memori; bukan latihan semula model.","Continuous learning & telemetry",native),
            l("knowledge","Project Knowledge","Lihat metadata hasil projek yang tersedia.","Gunakan knowledge untuk melihat indeks projek; bukan jaminan semua isi fail telah difahami.","Workspace knowledge",native,listOf(e("/agent knowledge",Route.STATUS))),
            l("skills","Skill Engine","Kenal pasti tool dan dependency yang dikesan.","Semak skill registry atau /agent skills. Binari detected belum bermakna execution-tested.","Runtime catalog",native,listOf(e("/agent skills",Route.STATUS),e("/agent capabilities",Route.STATUS)))
        )),
        Category("privacy","Memory & Privacy","privacy",listOf(
            l("memory","Memory & sesi lama","Recall setempat dan rujukan eksplisit.","Semak tetapan memori sebelum guna. Ingat sesi lama mencari secara setempat; rujuk sesi lama boleh menghantar konteks terpilih ke Gemini.","Episodic memory",setOf(Need.MEMORY),listOf(e("ingat sesi lama: topik",Route.CHAT),e("rujuk sesi lama: soalan",Route.CHAT)),"Jangan guna rujukan cloud untuk data sulit tanpa memahami laluan."),
            l("public","/umum","Soalan umum tanpa sejarah peribadi.","Taip /umum diikuti soalan umum, tanpa lampiran atau data peribadi.","Isolated context",cloud,listOf(e("/umum Apakah teori relativiti?",Route.CHAT))),
            l("data-control","Eksport & padam data","Urus arkib sesi dan privasi setempat.","Settings → Privacy/Data Control: eksport arkib sebelum pemadaman. Import melalui fungsi sesi. Semak skop dialog sebelum sahkan.","Local storage",trouble="Pemadaman tempatan bukan jaminan memadam rekod provider cloud atau fail eksport.")
        )),
        Category("diagnostics","Explorer & Diagnostics","diagnostics",listOf(
            l("monitor","System Monitor","Snapshot RAM, storan, heap, bateri dan thermal.","Buka System Monitor atau taip status peranti. Diagnostik Autonomous melaporkan runtime dan proses yang dikesan.","Android sampler",native,listOf(e("status peranti",Route.CHAT),e("/agent diagnostics",Route.STATUS))),
            l("explorer","Workspace Explorer","Semak senarai folder dan fail Linux.","Buka Explorer di Settings; status workspace hanya snapshot, bukan membaca semua kandungan.","File bridge",native,listOf(e("status workspace",Route.CHAT),e("senaraikan fail workspace",Route.CHAT))),
            l("runtime-status","Runtime & Native Bridge","Lihat capability dan prestasi yang dilaporkan.","Gunakan arahan status, metrics dan native bridge; refresh provider jika perlu.","Runtime telemetry",native,listOf(e("/agent status",Route.STATUS),e("/agent metrics",Route.STATUS),e("/agent capabilities",Route.STATUS),e("status native bridge",Route.CHAT)),"Tiada sampel bermaksud belum diukur, bukan semestinya offline.")
        )),
        Category("today","Dashboard & Widgets","today",listOf(
            l("clock-weather","Masa, kalendar & cuaca","Dua kad bersebelahan untuk masa dan cuaca.","Tekan kad jam untuk kalendar dan kad cuaca untuk ramalan. Tarik bawah untuk refresh.","Today dashboard",setOf(Need.LOCATION),trouble="Jam berfungsi tanpa izin lokasi. Cuaca memerlukan lokasi dan Internet."),
            l("prayer","Waktu Solat & Hijrah","Waktu solat, zon, Hijrah, kiraan dan tazkirah.","Buka kad waktu solat untuk countdown, progress, zon manual atau automatik dan tazkirah. Jadual daripada JAKIM.","Today / e-Solat",cloud),
            l("market","Pasaran Kripto & GitHub","Harga, trend dan aktiviti pembangunan.","Tekan kad untuk butiran; semak freshness dan label cache. Penapis Syariah bergantung sumber yang dilaporkan.","Today feeds",cloud,trouble="Harga bukan nasihat pelaburan."),
            l("widgets","Android Widgets","Today, Clock, Weather, Prayer dan Quick Access.","Tekan lama home screen Android, pilih Widgets, cari Aksara dan tambah widget yang diperlukan.","AppWidget",trouble="Refresh lokasi/cuaca bergantung izin, cache dan OS.")
        )),
        Category("literary","Sastera","literary",listOf(
            l("library","Novel & Perpustakaan","Baca karya dan novel Antara Cahaya dan Gelap.","Buka Portal atau Perpustakaan; gunakan navigasi Sebelum/Seterusnya dalam novel. Tiada ubah suai pada UI asal.","Literary workspace")
        ))
    )
    private fun cortexText(value:String):String = value
        .replace("Agentic AI → Launch Hermes","Cortex → Hermes Agent → Launch")
        .replace("Agentic AI → Launch OpenCode","Cortex → OpenCode → Launch")
        .replace("Buka Agentic AI dan Launch Hermes","Buka slot Hermes Agent dan tekan Launch")
        .replace("Launch OpenCode untuk setup","Buka slot OpenCode dan tekan Launch")
        .replace("Kali Linux ARM64","Ubuntu 26.04 ARM64")
        .replace("Kali Linux","Aksara Linux Cortex")
        .replace("Kali","Cortex")
        .replace("PRoot","Native ELF Loader")
    val categories get()=if(!my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) legacyCategories else legacyCategories.map { category ->
        category.copy(title=cortexText(category.title),lessons=category.lessons.map { lesson ->
            val base=lesson.copy(title=cortexText(lesson.title),purpose=cortexText(lesson.purpose),steps=cortexText(lesson.steps),engine=cortexText(lesson.engine),trouble=cortexText(lesson.trouble))
            when(lesson.id){
                "opencode"->base.copy(purpose="OpenCode native agent: bina, ubah fail dan jalankan ujian dalam workspace.",steps="Buka Cortex → OpenCode, pasang agent dan hantar objektif. Build ialah default; pilih Plan untuk perancangan sahaja. Model percuma boleh berfungsi tanpa API key.",engine="OpenCode · Native Agent Terminal",trouble="Semak Tool Results dan fail sebenar dalam Storage; model yang tersedia boleh berubah.")
                "hermes"->base.copy(purpose="Hermes Autonomous Agent melalui native core.",steps="Buka Cortex → Hermes Agent → Install / Repair Agent. Konfigurasi provider dalam Settings selepas runtime disahkan.",engine="Hermes · Native Agent Terminal",trouble="Semak View Logs. Native core tidak memerlukan Web UI biasa; ownership atau dependency yang gagal masih perlu dibaiki.")
                "advanced-media"->base.copy(steps="Gunakan /agent run media: untuk media bebas. Permintaan video manusia juga menggunakan laluan media agent; hasil MP4 mesti disahkan.",engine="Cortex Agent · Media",trouble="Video generatif memerlukan model dan tool yang sesuai; jangan anggap FFmpeg atau agent sahaja boleh menjana manusia realistik.")
                "animation"->base.copy(engine="Canvas + Ubuntu FFmpeg")
                "artifacts"->base.copy(steps="Gunakan Open (preview kod, teks, imej dan PDF), Play (video), Save atau Share pada kad hasil Main Chat. Dalam Cortex, dialog Task Artifacts dan Storage menawarkan preview atau Run skrip melalui PTY berasingan.",trouble="Semak fail dan bukti ujian; laporan model bukan bukti execution bebas.")
                else->base
            }
        })
    }
    val lessons get()=categories.flatMap{it.lessons}
    data class Hit(val category:Category,val lesson:Lesson)
    fun categoriesForLanguage(english:Boolean):List<Category> = if(english)categories.map(TutorialEnglish::category) else categories
    fun search(query:String,english:Boolean=false):List<Hit> = TutorialIntelligence.search(query,english)
}
