package my.aksara.nativeapp.core.network

import java.util.Locale

/** Bundled, immutable playbooks; selection never grants a tool or permission. */
internal object NativeSkillRegistryV9 {
    data class Skill(val id:String,val domain:String,val title:String,val aliases:List<String>,val guide:String)
    val all=listOf(
        Skill("s001","Cognitive","Logical Reasoning",listOf("logical reasoning","logik","logical reasoning","deduksi"),"Periksa kesahan premis dan kesimpulan."),
        Skill("s002","Cognitive","Critical Thinking",listOf("critical thinking","pemikiran kritis","critical thinking","kritik"),"Uji premis dengan bantahan yang munasabah."),
        Skill("s003","Cognitive","Abstract Thinking",listOf("abstract thinking","abstrak","abstract thinking"),"Pisahkan konsep daripada contoh konkrit."),
        Skill("s004","Cognitive","Problem Decomposition",listOf("problem decomposition","pecahkan masalah","problem decomposition"),"Pecahkan objektif kepada subtugas yang boleh diperiksa."),
        Skill("s005","Cognitive","Context Understanding",listOf("context understanding","konteks","context understanding"),"Utamakan permintaan dan pembetulan terbaru."),
        Skill("s006","Cognitive","Pattern Recognition",listOf("pattern recognition","corak","pattern recognition"),"Bezakan corak diperhatikan daripada kebetulan."),
        Skill("s007","Cognitive","Causal Reasoning",listOf("causal reasoning","sebab akibat","causal reasoning","punca"),"Bezakan korelasi, sebab dan hipotesis."),
        Skill("s008","Cognitive","Decision Making",listOf("decision making","buat keputusan","decision making","pilih antara"),"Bandingkan pilihan dengan kriteria pengguna."),
        Skill("s009","Cognitive","Uncertainty Estimation",listOf("uncertainty estimation","ketidakpastian","uncertainty","anggaran"),"Nyatakan batas bukti tanpa keyakinan rekaan."),
        Skill("s010","Cognitive","Metacognition",listOf("metacognition","metakognisi","metacognition","refleksi"),"Semak andaian dan batas kaedah."),
        Skill("s011","Research","Deep Research",listOf("deep research","deep research","penyelidikan mendalam","research"),"Pecahkan soalan dan gunakan sumber jika alat dibenarkan."),
        Skill("s012","Research","Source Verification",listOf("source verification","semak sumber","source verification"),"Bezakan sumber primer, sekunder dan dakwaan."),
        Skill("s013","Research","Fact Checking",listOf("fact checking","semak fakta","fact checking","fact check"),"Semak dakwaan terhadap bukti yang tersedia."),
        Skill("s014","Research","Cross Referencing",listOf("cross referencing","cross referencing","rujuk silang"),"Bandingkan sumber bebas, bukan pendua."),
        Skill("s015","Research","Evidence Analysis",listOf("evidence analysis","analisis bukti","evidence analysis"),"Bezakan bukti langsung dan inferens."),
        Skill("s016","Research","Contradiction Detection",listOf("contradiction detection","percanggahan","contradiction"),"Kenal pasti konflik dan jelaskan yang belum pasti."),
        Skill("s017","Research","Knowledge Extraction",listOf("knowledge extraction","ekstrak pengetahuan","knowledge extraction"),"Ekstrak fakta dengan atribusi dan batas sumber."),
        Skill("s018","Research","Information Synthesis",listOf("information synthesis","sintesis","information synthesis"),"Satukan dapatan tanpa menghapus percanggahan."),
        Skill("s019","Research","Research Planning",listOf("research planning","pelan kajian","research planning"),"Tetapkan soalan, kaedah dan kriteria bukti."),
        Skill("s020","Research","Report Generation",listOf("report generation","laporan kajian","report generation"),"Susun dapatan, kaedah dan keterbatasan."),
        Skill("s021","Engineering","Code Generation",listOf("code generation","jana kod","code generation","tulis kod"),"Berikan kod dengan prasyarat dan cara uji."),
        Skill("s022","Engineering","Code Review",listOf("code review","code review","semak kod"),"Periksa perubahan, regresi dan risiko."),
        Skill("s023","Engineering","Debugging",listOf("debugging","debug","debugging","ralat","error"),"Kenal pasti simptom, reproduksi dan ujian pembetulan."),
        Skill("s024","Engineering","Code Refactoring",listOf("code refactoring","refactor","refactoring"),"Kekalkan tingkah laku dan uji regresi."),
        Skill("s025","Engineering","Software Architecture",listOf("software architecture","software architecture","seni bina","architecture"),"Nyatakan sempadan modul dan trade-off."),
        Skill("s026","Engineering","Algorithm Design",listOf("algorithm design","algoritma","algorithm design"),"Terangkan invarian dan kerumitan."),
        Skill("s027","Engineering","Dependency Analysis",listOf("dependency analysis","dependency","kebergantungan"),"Semak versi, konflik dan keserasian."),
        Skill("s028","Engineering","Automated Testing",listOf("automated testing","automated testing","ujian automatik","unit test"),"Tulis ujian positif, negatif dan sempadan."),
        Skill("s029","Engineering","Build Diagnostics",listOf("build diagnostics","build gagal","build merah","gradle","build diagnostics"),"Bezakan kegagalan compile, test dan packaging."),
        Skill("s030","Engineering","Performance Optimization",listOf("performance optimization","optimize","optimasi","performance optimization"),"Ukur baseline sebelum perubahan."),
        Skill("s031","Linux","Command Interpretation",listOf("command interpretation","arahan linux","linux command","command interpretation"),"Jelaskan kesan arahan; jangan dakwa dijalankan."),
        Skill("s032","Linux","Shell Scripting",listOf("shell scripting","shell script","bash","skrip shell"),"Gunakan input tervalidasi dan operasi boleh disemak."),
        Skill("s033","Linux","Package Management",listOf("package management","apt","dpkg","pakej linux","package management"),"Semak distro dan keadaan pemasangan sebenar."),
        Skill("s034","Linux","Process Management",listOf("process management","process management","proses linux","pid"),"Bezakan proses sebenar daripada cadangan."),
        Skill("s035","Linux","Filesystem Analysis",listOf("filesystem analysis","filesystem","sistem fail","df -h"),"Bezakan ruang, mount dan kebenaran."),
        Skill("s036","Linux","Network Diagnostics",listOf("network diagnostics","network diagnostics","diagnostik rangkaian","dns"),"Asingkan DNS, sambungan dan servis."),
        Skill("s037","Linux","Compiler Management",listOf("compiler management","gcc","clang","compiler","kompilasi"),"Semak inventori compiler dan versi apabila tersedia."),
        Skill("s038","Linux","Log Analysis",listOf("log analysis","logcat","analisis log","log analysis"),"Cari ralat pertama dan konteks log."),
        Skill("s039","Linux","System Administration",listOf("system administration","system administration","pentadbiran sistem"),"Nyatakan kesan perubahan dan had PRoot."),
        Skill("s040","Linux","Authorized Security Auditing",listOf("authorized security auditing","security audit","audit keselamatan","pentest"),"Hadkan kepada aset dibenarkan dan pemeriksaan defensif."),
        Skill("s041","Android","Device Awareness",listOf("device awareness","status peranti","device awareness","telefon aku"),"Gunakan snapshot sebenar jika tersedia."),
        Skill("s042","Android","Battery Analysis",listOf("battery analysis","bateri","battery analysis"),"Bezakan penggunaan tenaga dan kesihatan bateri."),
        Skill("s043","Android","Memory Analysis",listOf("memory analysis","ram","memory analysis","heap"),"Bezakan RAM fizikal, heap dan swap."),
        Skill("s044","Android","Storage Management",listOf("storage management","storan","storage management"),"Nyatakan kapasiti dan jangan padam data tanpa izin."),
        Skill("s045","Android","Permission Awareness",listOf("permission awareness","permission","kebenaran android"),"Semak kebenaran; jangan pintas kawalan OS."),
        Skill("s046","Android","Hardware Detection",listOf("hardware detection","hardware","perkakasan","abi"),"Bezakan laporan OS dan andaian."),
        Skill("s047","Android","Native File Operations",listOf("native file operations","file operations","urus fail","explorer"),"Hormati sempadan workspace dan persetujuan."),
        Skill("s048","Android","Runtime Diagnostics",listOf("runtime diagnostics","runtime diagnostics","diagnostik runtime","crash"),"Semak log dan keadaan sebenar."),
        Skill("s049","Android","Capability Discovery",listOf("capability discovery","capability discovery","keupayaan peranti"),"Bezakan didaftarkan, tersedia dan disahkan."),
        Skill("s050","Android","Resource Optimization",listOf("resource optimization","resource optimization","thermal","suhu peranti"),"Gunakan had sumber dan elakkan kerja berlebihan."),
        Skill("s051","Learning","Episodic Recall",listOf("episodic recall","ingat sesi","episodic recall","rujuk sesi lama"),"Gunakan arkib hanya mengikut polisi memori."),
        Skill("s052","Learning","Semantic Retrieval",listOf("semantic retrieval","semantic retrieval","retrieval semantik"),"Pilih konteks relevan; hormati privasi."),
        Skill("s053","Learning","Experience Consolidation",listOf("experience consolidation","konsolidasi","experience consolidation"),"Gabungkan pengalaman tanpa menukar fakta pengguna."),
        Skill("s054","Learning","Knowledge Correction",listOf("knowledge correction","pembetulan fakta","knowledge correction"),"Utamakan pembetulan yang jelas."),
        Skill("s055","Learning","Memory Prioritization",listOf("memory prioritization","memory prioritization","keutamaan memori"),"Pilih nota relevan dan terkini."),
        Skill("s056","Learning","Context Reconstruction",listOf("context reconstruction","context reconstruction","pulihkan konteks"),"Pulihkan rujukan berdasarkan bukti sesi."),
        Skill("s057","Learning","Skill Discovery",listOf("skill discovery","skill discovery","draf kemahiran","kemahiran baru"),"Cadangkan prosedur sebagai draf, bukan kelulusan."),
        Skill("s058","Learning","Learning From Failure",listOf("learning from failure","learning from failure","belajar dari kegagalan"),"Kenal pasti punca dan ujian pencegahan."),
        Skill("s059","Learning","Knowledge Association",listOf("knowledge association","knowledge association","graf pengetahuan"),"Bezakan kaitan istilah dan fakta disahkan."),
        Skill("s060","Learning","Adaptive Personalization",listOf("adaptive personalization","personalization","pilihan pengguna"),"Gunakan pilihan yang sah tanpa mereka identiti."),
        Skill("s061","Creative","Poetry Composition",listOf("poetry composition","puisi","sajak","poetry"),"Patuhi bentuk, diksi dan suara penulis."),
        Skill("s062","Creative","Literary Analysis",listOf("literary analysis","analisis sastera","literary analysis"),"Pisahkan tafsiran dan bukti teks."),
        Skill("s063","Creative","Philosophical Reasoning",listOf("philosophical reasoning","falsafah","philosophy","epistemologi"),"Bezakan premis, hujah dan bantahan."),
        Skill("s064","Creative","Storytelling",listOf("storytelling","cerita","storytelling","plot"),"Kekalkan kesinambungan watak dan nada."),
        Skill("s065","Creative","Creative Writing",listOf("creative writing","creative writing","penulisan kreatif","caption"),"Hasilkan teks ikut tujuan dan khalayak."),
        Skill("s066","Creative","Metaphor Construction",listOf("metaphor construction","metafora","metaphor"),"Pilih imej yang konsisten dan bermakna."),
        Skill("s067","Creative","Stylistic Adaptation",listOf("stylistic adaptation","gaya bahasa","stylistic adaptation"),"Sesuaikan nada tanpa mengubah maksud."),
        Skill("s068","Creative","Language Refinement",listOf("language refinement","kemaskan ayat","polish","language refinement"),"Baiki bahasa dan ritma tanpa menambah fakta."),
        Skill("s069","Creative","Visual Prompt Engineering",listOf("visual prompt engineering","prompt imej","visual prompt","image prompt"),"Nyatakan komposisi, gaya dan kekangan."),
        Skill("s070","Creative","Creative Evaluation",listOf("creative evaluation","kritik karya","creative evaluation"),"Nilai kekuatan dan kelemahan dengan contoh."),
        Skill("s071","Multimodal","Image Understanding",listOf("image understanding","analisis imej","image understanding","gambar"),"Huraikan hanya ciri imej yang benar-benar tersedia."),
        Skill("s072","Multimodal","Visual Diagnostics",listOf("visual diagnostics","visual diagnostics","screenshot","tangkapan skrin"),"Kenal pasti simptom visual dan batas bacaan."),
        Skill("s073","Multimodal","Document Analysis",listOf("document analysis","dokumen","pdf","document analysis"),"Rujuk teks sebenar dan tandakan bahagian tidak tersedia."),
        Skill("s074","Multimodal","OCR Interpretation",listOf("ocr interpretation","ocr","ekstrak teks"),"Salin teks yang dapat dibaca; tandakan tidak jelas."),
        Skill("s075","Multimodal","Audio Understanding",listOf("audio understanding","audio","transkripsi","audio understanding"),"Bezakan bunyi sebenar dan inferens."),
        Skill("s076","Multimodal","Video Understanding",listOf("video understanding","video","video understanding"),"Rujuk segmen tersedia tanpa mereka timestamp."),
        Skill("s077","Multimodal","Image Generation",listOf("image generation","jana imej","image generation","buat gambar"),"Gunakan laluan penjanaan imej provider atau tool yang tersedia dan dibenarkan; Studio ialah satu pilihan, bukan laluan wajib. Bezakan hasil sebenar daripada cadangan."),
        Skill("s078","Multimodal","Media Processing",listOf("media processing","ffmpeg","media processing","convert video"),"Jelaskan input, format dan hasil; jangan dakwa pelaksanaan."),
        Skill("s079","Multimodal","Multimodal Context Fusion",listOf("multimodal context fusion","multimodal","gabung lampiran"),"Bezakan fakta setiap sumber media."),
        Skill("s080","Multimodal","Visual Quality Assessment",listOf("visual quality assessment","visual quality","kualiti visual"),"Nilai susun atur, keterbacaan dan kecacatan nyata."),
        Skill("s081","Data","Data Extraction",listOf("data extraction","data extraction","ekstrak data"),"Kekalkan unit dan sumber data."),
        Skill("s082","Data","Data Cleaning",listOf("data cleaning","data cleaning","bersihkan data"),"Dokumentasikan nilai hilang dan transformasi."),
        Skill("s083","Data","Statistical Analysis",listOf("statistical analysis","statistik","statistical analysis"),"Nyatakan saiz sampel dan andaian."),
        Skill("s084","Data","Mathematical Reasoning",listOf("mathematical reasoning","matematik","kira","math"),"Semak aritmetik, unit dan batas."),
        Skill("s085","Data","Trend Analysis",listOf("trend analysis","trend analysis","analisis trend"),"Bezakan pola sejarah dan ramalan."),
        Skill("s086","Data","Anomaly Detection",listOf("anomaly detection","anomali","anomaly detection"),"Nyatakan baseline dan kemungkinan false positive."),
        Skill("s087","Data","Data Visualization",listOf("data visualization","visualisasi data","data visualization","graf data"),"Pilih carta dan skala sesuai."),
        Skill("s088","Data","Predictive Analysis",listOf("predictive analysis","ramalan data","predictive analysis"),"Nyatakan andaian dan ketidakpastian ramalan."),
        Skill("s089","Data","Comparative Analysis",listOf("comparative analysis","bandingkan","comparative analysis"),"Bandingkan metrik dalam keadaan setara."),
        Skill("s090","Data","Data Interpretation",listOf("data interpretation","tafsir data","data interpretation"),"Bezakan hasil pengiraan dan tafsiran."),
        Skill("s091","Execution","Task Planning",listOf("task planning","pelan tugas","task planning","rancang"),"Tetapkan langkah, prasyarat dan hasil."),
        Skill("s092","Execution","Tool Selection",listOf("tool selection","pilih alat","tool selection"),"Gunakan alat tersedia mengikut polisi."),
        Skill("s093","Execution","Model Selection",listOf("model selection","pilih model","model selection"),"Hormati router, privasi dan kesediaan."),
        Skill("s094","Execution","Skill Composition",listOf("skill composition","skill composition","gabung skill"),"Gabungkan playbook relevan tanpa menambah kuasa."),
        Skill("s095","Execution","Workflow Execution",listOf("workflow execution","workflow","aliran kerja"),"Laksanakan hanya langkah yang tersedia dan dibenarkan."),
        Skill("s096","Execution","Progress Tracking",listOf("progress tracking","progress","kemajuan","progress tracking"),"Laporkan peristiwa terukur, bukan angka rekaan."),
        Skill("s097","Execution","Self Verification",listOf("self verification","self verification","semak jawapan"),"Semak hasil dengan kriteria sebenar."),
        Skill("s098","Execution","Failure Recovery",listOf("failure recovery","recovery","pemulihan","retry"),"Bezakan tindakan boleh ulang dan kesan sampingan."),
        Skill("s099","Execution","Outcome Evaluation",listOf("outcome evaluation","outcome evaluation","nilai hasil"),"Bandingkan hasil dengan kriteria penerimaan."),
        Skill("s100","Execution","Strategy Adaptation",listOf("strategy adaptation","strategy adaptation","ubah strategi"),"Ubah pendekatan berdasarkan bukti kegagalan.")
    )
    private fun norm(s:String)=s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+")," ").trim()
    val catalogue by lazy { all+NativeExternalSkills.all }
    private val indexed by lazy { catalogue.map{skill->skill to skill.aliases.map(::norm).distinct()} }
    fun route(question:String,document:Boolean=false,media:Boolean=false,manualGuidance:Boolean=false):List<Skill>{
        val q=" "+norm(question.take(32000))+" "
        val hits=indexed.mapNotNull{(skill,aliases)->
            if(manualGuidance&&skill.domain!="Cognitive"&&!(document&&skill.id=="s073")&&!(media&&skill.id=="s071"))return@mapNotNull null
            val score=aliases.filter{it.isNotBlank()&&q.contains(" "+it+" ")}.maxOfOrNull{it.length}?:0
            val attachment=if(document&&skill.id=="s073"||media&&skill.id=="s071") 5 else 0
            val total=maxOf(score,attachment)
            if(total>0)skill to total else null
        }.sortedWith(compareByDescending<Pair<Skill,Int>>{it.second}.thenBy{it.first.id})
        return hits.take(4).map{it.first}
    }
    fun answer(question:String):String?{
        val q=norm(question)
        if(q in setOf("apa itu aksara intelligence v9","apa itu skill intelligence","berapa skill aksara","status skill aksara","senarai skill aksara","100 skill aksara","skill apa aksara ada","apa skill aksara ada","apa skill yang aksara ada","aksara ada skill apa","skill apa yang aksara ada","skill aksara apa","apa kemahiran aksara")){
            val domains=catalogue.groupBy{it.domain}
            return "**Aksara Intelligence V9**\n"+catalogue.size+" playbook berdaftar ("+all.size+" asli, "+NativeExternalSkills.all.count{it.id.startsWith("nv")}+" adaptasi NVIDIA, "+NativeExternalSkills.all.count{it.id.startsWith("hm")}+" adaptasi Hermes) dalam "+domains.size+" domain. Ini katalog, bukan bukti semua telah berjaya dijalankan.\n\n"+domains.entries.joinToString("\n"){(d,skills)->d+": "+skills.size+" · "+skills.joinToString{it.title}}+"\n\nSkill dipilih secara automatik; akses tool, pembelajaran, kelulusan dan rollback tertakluk polisi Native sedia ada."
        }
        return null
    }
}
