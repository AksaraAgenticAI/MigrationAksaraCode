package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import kotlin.math.sqrt

/**
 * Everyday subjects, each with questions a person asks about it in Malay and English. E5-Small gives any two short texts
 * nearly the same score, so a note is not compared with a word like "music" but with such questions, after what all
 * questions have in common is taken away. Measured with the real model in ci/verify_e5_onnx_runtime.py.
 */
internal class MemoryMeaning(private val runtime:TextEmbeddingRuntime,
    /** Example vectors of an earlier process, so that they are made once per model. */
    private val stored:(String)->FloatArray?={null},private val store:(String,FloatArray)->Unit={_,_->}) {
    data class Subject(val id:String,val english:String,val malay:String,val examples:List<String>)

    private val vectors=arrayOfNulls<FloatArray>(QUESTIONS.size)
    private var next=0
    private lateinit var centre:FloatArray
    private lateinit var near:List<List<FloatArray>>
    private lateinit var middle:List<FloatArray>
    private lateinit var ideas:List<FloatArray>
    private lateinit var others:List<FloatArray>
    private lateinit var ideaCentre:FloatArray
    private lateinit var otherCentre:FloatArray
    val ready get()=next==QUESTIONS.size

    /** Reads the example questions, a few at a time while [allowWork] says there is time. True when all are read. */
    fun prepare(allowWork:()->Boolean={true}):Boolean {
        while(next<QUESTIONS.size){
            if(!allowWork())return false
            val question=QUESTIONS[next]
            vectors[next]=(stored(question)?:runtime.embed(question,EmbeddingPurpose.QUERY).also{store(question,it)}).let(::unit);next++
            if(ready)settle()
        }
        return true
    }
    private fun settle(){
        val all=vectors.map{checkNotNull(it)}
        // Ideas are compared in the same space, but do not decide where its middle is.
        centre=mean(all.take(SUBJECTS.sumOf{it.examples.size}))
        var at=0
        near=SUBJECTS.map{subject->subject.examples.map{unit(less(all[at++],centre))}}
        middle=near.map{unit(mean(it))}
        ideas=IDEAS.map{unit(less(all[at++],centre))};ideaCentre=unit(mean(ideas))
        others=OTHERS.map{unit(less(all[at++],centre))};otherCentre=unit(mean(others))
    }

    /** The meaning of [text] itself, without what every question shares. */
    fun of(text:String)=of(runtime.embed(text.take(DreamingKnowledge.EMBEDDED_CHARS),EmbeddingPurpose.QUERY))
    /** The same for a question whose E5 query vector was already made. */
    fun of(query:FloatArray):FloatArray {
        check(ready)
        return unit(less(unit(query),centre))
    }
    /** A note as it is found again: the words it came from count as much as the note with those words. */
    fun of(text:String,asked:String):FloatArray {
        val from=asked.trim().take(DreamingKnowledge.EMBEDDED_CHARS/2)
        if(from.isEmpty())return of(text)
        val whole=of(from+"\n"+text);val question=of(from)
        return unit(FloatArray(whole.size){whole[it]+question[it]})
    }
    /** The owner is telling an idea of their own, not asking for something and not telling what is already so. */
    fun isIdea(text:String):Boolean {
        check(ready)
        val meaning=of(text)
        fun like(rows:List<FloatArray>,centre:FloatArray)=(rows.map{dot(it,meaning)}.sortedDescending().take(3).average().toFloat()+dot(centre,meaning))/2f
        return like(ideas,ideaCentre)-like(others,otherCentre)>=IDEA_LEAD
    }
    /** The subject something is plainly about, or null: an uncertain one is left without. */
    fun subject(meaning:FloatArray):Subject? {
        check(ready)
        val scores=SUBJECTS.indices.map{index->
            val closest=near[index].map{dot(it,meaning)}.sortedDescending().take(3).average().toFloat()
            (dot(middle[index],meaning)+closest)/2f
        }
        val best=scores.indices.maxBy{scores[it]}
        val second=scores.filterIndexed{index,_->index!=best}.max()
        return SUBJECTS[best].takeIf{it.english.isNotEmpty()&&scores[best]>=SUBJECT_SCORE&&scores[best]-second>=SUBJECT_LEAD}
    }

    companion object {
        const val SUBJECT_SCORE=.20f
        const val SUBJECT_LEAD=.05f
        /** How near a note is to a question before it goes with it. */
        const val ANSWERS=.34f
        const val IDEA_LEAD=.10f

        /** Pairs of [rows] that are close: each among the three nearest of the other, and not plainly about different
         * subjects. What all notes share, such as a language or a way of writing, is taken away when there are enough of
         * them to tell it. Without this, short sentences are near to all others that are written alike. */
        fun close(rows:List<Pair<String,FloatArray>>,subjects:Map<String,String>,step:()->Unit={}):List<Triple<String,String,Float>> {
            if(rows.size<2)return emptyList()
            val many=rows.size>=MANY
            val shared=if(many)mean(rows.map{it.second}) else null
            val vectors=rows.map{(_,vector)->if(shared==null)vector else unit(less(vector,shared))}
            val floor=if(many)CLOSE_OF_MANY else CLOSE
            val nearest=Array(rows.size){IntArray(NEIGHBOURS){-1}};val scores=Array(rows.size){FloatArray(NEIGHBOURS){floor}}
            fun offer(at:Int,other:Int,score:Float){
                if(score<scores[at].last()||score==scores[at].last()&&nearest[at].last()>=0)return
                var place=NEIGHBOURS-1
                while(place>0&&score>scores[at][place-1]){scores[at][place]=scores[at][place-1];nearest[at][place]=nearest[at][place-1];place--}
                scores[at][place]=score;nearest[at][place]=other
            }
            for(at in vectors.indices){step();for(other in 0 until at){
                val score=dot(vectors[at],vectors[other])
                if(score>=floor){offer(at,other,score);offer(other,at,score)}
            }}
            return rows.indices.flatMap{at->nearest[at].withIndex().filter{(_,other)->other in 0 until at&&at in nearest[other]}.mapNotNull{(place,other)->
                val one=subjects[rows[at].first];val two=subjects[rows[other].first]
                if(one!=null&&two!=null&&one!=two)null else Triple(rows[at].first,rows[other].first,scores[at][place])
            }}
        }

        private const val MANY=20
        private const val CLOSE=.45f
        private const val CLOSE_OF_MANY=.35f
        private const val NEIGHBOURS=3

        private fun less(a:FloatArray,b:FloatArray)=FloatArray(a.size){a[it]-b[it]}
        private fun mean(rows:List<FloatArray>)=FloatArray(rows[0].size){at->var sum=0f;for(row in rows)sum+=row[at];sum/rows.size}
        internal fun dot(a:FloatArray,b:FloatArray):Float {var sum=0f;for(at in a.indices)sum+=a[at]*b[at];return sum}
        private fun unit(a:FloatArray):FloatArray {val size=sqrt(dot(a,a));return if(size<1e-9f)a else FloatArray(a.size){a[it]/size}}

        /** Id, English name and Malay name, then the questions. The last has no name: what is only talk belongs nowhere. */
        private val TABLE=arrayOf(
        "music|Music|Muzik",
            "macam mana nak belajar piano|lirik lagu ni maksudnya apa|cadangkan lagu untuk waktu hujan|how do I tune my ukulele|suara aku pecah bila menyanyi nota tinggi|what makes jazz different from blues|penyanyi kegemaran aku|cara baca not muzik",
        "cooking|Cooking|Masakan",
            "resipi ayam masak merah|kenapa kek aku bantat|berapa lama nak rebus telur|how do I make bread without yeast|cara perap daging supaya lembut|apa boleh ganti mentega dalam biskut|nak masak apa malam ni|my soup is too salty",
        "sleep|Sleep|Tidur",
            "aku tak boleh tidur|selalu terjaga pukul tiga pagi|how many hours of sleep do I need|mimpi buruk setiap malam|cara betulkan waktu tidur|kenapa mengantuk waktu siang|is napping bad|bantal yang sesuai untuk tidur mengiring",
        "programming|Programming|Pengaturcaraan",
            "kenapa kod aku keluar null pointer|apa beza list dengan array dalam python|how do I fix a merge conflict in git|tulis function untuk susun nombor|API aku pulangkan 404|explain recursion in javascript|cara tulis unit test|build gradle gagal",
        "gardening|Gardening|Kebun",
            "daun pokok aku jadi kuning|bila nak tanam cili|how often should I water basil|semut makan pokok bunga aku|tanah apa sesuai untuk kaktus|cara semai benih bayam|my roses have black spots|pokok lidah buaya dalam pasu",
        "philosophy|Philosophy|Falsafah",
            "apa maksud hidup|siapa Socrates|is free will real|falsafah Nietzsche tentang kuasa|apa itu absurdisme|what did Aristotle mean by virtue|hujah Kant tentang moral|hidup sederhana menurut Epicurus",
        "travel|Travel|Perjalanan",
            "itinerary tiga hari di Langkawi|nak apply visa Jepun macam mana|best time to visit Bali|bagasi kabin berapa kilo|homestay murah di Cameron|what to pack for a cold country|naik bas ke Kuantan berapa jam|pulau mana cantik untuk bercuti",
        "health|Health|Kesihatan",
            "sakit kepala dah dua hari|ubat apa untuk selesema|what causes high cholesterol|gejala kencing manis|ruam merah di lengan aku|is this mole dangerous|perut aku memulas lepas makan|bila perlu jumpa doktor",
        "fitness|Fitness|Kecergasan",
            "jadual gim untuk pemula|cara betul buat squat|how do I run my first 5k|nak kuatkan otot belakang|berapa kali seminggu patut angkat berat|my knees hurt after jogging|cara pulih lepas latihan|senaman tanpa alat di rumah",
        "money|Money|Kewangan",
            "macam mana nak buat bajet bulanan|patut beli saham atau emas|how does compound interest work|cara habiskan hutang kad kredit|berapa kena simpan untuk pencen|cukai pendapatan aku berapa|is now a good time to buy bitcoin|insurans mana berbaloi",
        "work|Work|Kerja",
            "macam mana nak minta naik gaji|bos aku marah tanpa sebab|help me write my resume|soalan temu duga kerja|tulis surat berhenti kerja|rakan sekerja ambil kredit aku|how to run a better meeting|patut ke aku tukar kerjaya",
        "family|Family|Keluarga",
            "anak aku tak nak dengar cakap|hadiah untuk mak aku|how do I tell my parents|bayi menangis tak berhenti|adik aku bergaduh dengan abang|aktiviti keluarga hujung minggu|my toddler refuses vegetables|hubungan dengan mentua",
        "pets|Pets|Haiwan Peliharaan",
            "kucing aku muntah|how do I train my puppy|ikan emas aku mati|nama sesuai untuk arnab|kenapa anjing makan rumput|my cat scratches the sofa|hamster perlu sangkar besar mana|vaksin kucing bila",
        "writing|Writing|Penulisan",
            "tulis satu sajak tentang laut|macam mana nak mula novel|make this paragraph sound better|watak utama aku membosankan|idea tajuk untuk cerpen|how do I write dialogue|pantun nasihat empat kerat|betulkan penulisan esei aku",
        "books|Books|Buku",
            "cadangkan buku untuk dibaca|siapa tulis Salina|summarise this book for me|buku macam Harry Potter|baca berapa muka sehari|what should I read after Dune|perpustakaan negara buka bila|review novel Laut Bercerita",
        "film-tv|Film & TV|Filem & TV",
            "filem seram terbaik|siapa pelakon dalam drama tu|explain the ending of Inception|anime apa patut aku tengok|pengarah filem Sepet|is the new season worth watching|cerita Korea romantik|filem P Ramlee paling lucu",
        "games|Games|Permainan",
            "cara kalahkan boss dalam Elden Ring|best build for Genshin|strategi catur untuk pemula|game mobile tanpa iklan|how do I get diamonds in Minecraft|Mobile Legends hero terbaik|teka silang kata hari ini|permainan papan untuk empat orang",
        "art-design|Art & Design|Seni & Reka Bentuk",
            "warna apa sesuai dengan hijau zaitun|cara lukis tangan|design a logo for my shop|fon mana sesuai untuk poster|apa itu impresionisme|how do I shade with pencil|susun atur laman web|lukisan cat air untuk pemula",
        "photography|Photography|Fotografi",
            "setting kamera untuk ambil gambar malam|lensa apa untuk potret|how do I use shutter speed|cara ambil gambar produk|edit gambar dalam Lightroom|what is ISO|gambar aku selalu gelap|komposisi rule of thirds",
        "science|Science|Sains",
            "kenapa langit biru|apa itu relativiti|how do vaccines work|apa berlaku bila garam larut|what is an atom made of|elektrik mengalir macam mana|evolusi manusia|apa itu tenaga kinetik",
        "mathematics|Mathematics|Matematik",
            "selesaikan persamaan 2x+3=9|apa itu pembezaan|how do I find the area of a circle|kebarangkalian dapat dua enam|explain standard deviation|cara darab pecahan|teorem Pythagoras|what is a prime number",
        "space|Space|Angkasa",
            "berapa jauh matahari dari bumi|apa itu lubang hitam|is there life on Mars|kenapa Pluto bukan planet|how are stars born|bila gerhana bulan seterusnya|roket SpaceX|galaksi Bima Sakti",
        "history|History|Sejarah",
            "siapa Sultan Melaka pertama|kenapa Perang Dunia Pertama berlaku|when did the Ottoman Empire fall|sejarah kemerdekaan Malaysia|who built the pyramids|pendudukan Jepun di Tanah Melayu|tamadun Indus|what caused the French Revolution",
        "language|Language|Bahasa",
            "apa maksud perkataan serendipity|terjemah ayat ini ke bahasa Arab|when do I use whom|beza di dan ke dalam tatabahasa|how do you say thank you in Thai|peribahasa untuk orang malas|belajar bahasa Jepun dari mana|ejaan yang betul risiko atau resiko",
        "religion|Religion|Agama",
            "waktu solat asar|doa sebelum makan|what is the meaning of Lent|hukum puasa kalau sakit|cara bayar zakat|siapa nabi Yusuf|tafsir surah Al-Kahfi|Buddhist view of suffering",
        "psychology|Psychology|Psikologi",
            "kenapa aku suka bertangguh|macam mana nak kurangkan rasa cemas|what is confirmation bias|kenapa manusia mudah lupa|personaliti introvert|how do habits form|cara kawal marah|aku rasa kosong dan tak bermotivasi",
        "nature-weather|Nature & Weather|Alam & Cuaca",
            "esok hujan ke|kenapa berlaku banjir kilat|how do hurricanes form|burung apa berbunyi waktu pagi|hutan hujan tropika|cuaca panas sampai bila|why do leaves change colour|haiwan pupus di Borneo",
        "home|Home|Rumah",
            "paip sinki bocor|cara hilangkan bau dalam almari|how do I remove mould from walls|susun ruang tamu kecil|cat bilik warna apa|mesin basuh aku bergegar|cara gantung rak di dinding|lantai licin lepas mop",
        "vehicles|Vehicles|Kenderaan",
            "enjin kereta aku berbunyi pelik|bila nak tukar tayar|is an electric car worth it|motor tak boleh start|cukai jalan berapa|how do I parallel park|aircond kereta tak sejuk|bateri kereta kong",
        "technology|Technology|Teknologi",
            "telefon aku cepat panas|laptop apa bagus untuk pelajar|how does wifi work|apa itu kecerdasan buatan|WhatsApp aku kena hack|set up a home server|internet rumah perlahan|beza SSD dengan HDD",
        "law-government|Law & Government|Undang-undang & Kerajaan",
            "cara buat laporan polis|hak pekerja kalau dibuang kerja|how do I register to vote|kena saman macam mana nak rayu|what is a constitution|wasiat perlu saksi ke|parlimen berfungsi macam mana|kontrak ni sah ke",
        "education|Education|Pendidikan",
            "tips jawab SPM|macam mana nak fokus belajar|which university should I choose|biasiswa luar negara|help me plan my revision|cikgu bagi tugasan susah|syarat masuk matrikulasi|how to take good notes",
        "shopping|Shopping|Beli-belah",
            "kasut mana selesa untuk jalan jauh|is this watch worth the price|beli baju raya di mana|beza dua jenama beg ni|barang Shopee rosak nak pulang|best gift under RM100|saiz seluar aku berapa|mana kedai perabot murah",
        "relationships|Relationships|Hubungan",
            "crush aku tak balas mesej|macam mana nak minta maaf pada kawan|how do I get over a breakup|kawan baik aku menjauh|patut ke aku percaya dia lagi|first date ideas|pasangan aku selalu cemburu|how to say no to a friend",
        "small-talk||",
            "hai apa khabar|terima kasih|okay sambung|boleh cuba sekali lagi|what can you do|ringkaskan jawapan tadi|yang kedua tu|haha betul|teruskan|lagi satu|tak faham, ulang|siapa kau"
        )
        val SUBJECTS:List<Subject> = TABLE.toList().chunked(2).map{(head,questions)->
            head.split('|').let{(id,english,malay)->Subject(id,english,malay,questions.split('|'))}}
        private val IDEAS="aku terfikir nak buat satu aplikasi sendiri|apa kata kalau aku buka kedai kecil|aku ada idea untuk satu produk baharu|mungkin aku patut cuba tulis buku|teringin nak bina sesuatu dengan tangan sendiri nanti|aku terbayang satu tempat di mana orang boleh berkumpul|kalau la ada benda yang boleh buat ni sendiri|idea aku: satu permainan yang guna suara|satu hari nanti aku nak mulakan projek sendiri|best kalau aku gabungkan dua benda ni jadi satu|I have an idea for an app|what if I made a tool that does this for people|I was thinking of starting a small business|maybe I could turn this into a series|I keep imagining a place where people share things|one day I would like to build my own|it would be cool if there was a machine for this|my idea is to combine the two into one product|thinking about creating a course for beginners|aku nak cuba cipta sesuatu yang belum pernah ada".split('|')
        private val OTHERS="tolong buat aplikasi untuk aku|macam mana nak buka kedai|aku dah buka kedai tahun lepas|berapa harga benda ni|bagi aku idea untuk tajuk buku|cadangkan nama yang sesuai|tulis satu cerita pendek|apa maksud perkataan ini|aku tinggal di bandar dan kerja sebagai guru|aku suka makan nasi lemak|semalam aku pergi makan dengan kawan|esok aku ada janji dengan doktor|aku penat dan nak tidur|di rumah aku ada dua ekor kucing|isteri aku pandai memasak|kenapa telefon aku rosak|tunjuk gambar tempat ni|set penggera pukul tujuh|betulkan ayat ini|apa beza antara dua benda ni|aku tak faham, terangkan semula|terima kasih, dah jadi|build me an app|how do I start a business|I already finished building it last year|what should I name my project|give me some ideas for a gift|write a poem about the sea|I work as a designer|where is the nearest shop|why is this not working|translate this to English|I want you to summarise this text|what is the best way to do it|aku nak tahu pasal sejarah tempat ni|aku nak tukar bahasa jawapan kau|boleh ke aku buat macam ni|aku nak beli telefon baru|aku nak minta cuti minggu depan|aku rasa jawapan kau salah".split('|')
        private val QUESTIONS=SUBJECTS.flatMap{it.examples}+IDEAS+OTHERS
        fun subject(id:String)=SUBJECTS.firstOrNull{it.id==id&&it.english.isNotEmpty()}
    }
}
