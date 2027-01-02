package my.aksara.nativeapp.feature.chat

/**
 * Writes the short forms of a Malay question out, only to look for a saved note: E5 and the word match know "kerja", not
 * "keje". The question that is shown, sent and saved stays as it was typed, and so does every note.
 * android-native/ci/memory_retrieval_fixtures.py reads the same list and measures it with the real model.
 */
internal object MalaySlang {
    private const val WORDS="""
        sekarang = skang skrg skg skrang
        duduk = dok duk
        mana = mane
        di = kat
        kerja = keje kije kje
        apa = ape pe
        siapa = sape sapa
        bila = bile
        berapa = brape brapa bape
        kenapa = nape npe
        macam mana = camne camner camna cemana
        buat = wat
        selalu = slalu sllu
        kegemaran = fevret feveret favret
        suka = suke
        boleh = bole leh blh
        makan = mkn
        minum = mnm
        tidak = tak tk
        tidak boleh = takleh xleh
        nak = nk
        pergi = gi
        rumah = umah rmh
        anak = ank
        kawan = kwn membe
        kereta = kete keta
        telefon = hp fon
        warna = kaler
        hari jadi = besday bday
        isteri = bini
    """
    private val fillers=setOf("weh","wei","ek","eh","doh")
    /** "x" means "tidak" only before one of these; in "iPhone X" or "3 x 4" it does not. */
    private val negated=setOf("boleh","nak","suka","makan","minum","tahu","tau","ingat","pernah","ada","pergi","buat")
    private val written:Map<String,String> = WORDS.lines().filter{'=' in it}.flatMap{row->
        val (full,short)=row.split('=').map(String::trim)
        short.split(' ').map{it to full}
    }.toMap()
    private val word=Regex("[\\p{L}\\p{N}]+")
    private val spaces=Regex("\\s+")

    fun spelled(question:String):String {
        val found=word.findAll(question).toList()
        fun full(match:MatchResult):String = match.value.let{raw->
            // An abbreviation in capitals is a name: HP, GI.
            if(raw.length>1&&raw.all(Char::isUpperCase))raw else written[raw.lowercase()]?:raw
        }
        var changed=false
        val out=StringBuilder();var from=0
        found.forEachIndexed{index,match->
            out.append(question,from,match.range.first);from=match.range.last+1
            val lower=match.value
            val next=when{
                lower in fillers->""
                lower=="x"&&found.getOrNull(index+1)?.let{full(it).lowercase() in negated}==true->"tidak"
                else->full(match)
            }
            if(next!=match.value)changed=true
            out.append(next)
        }
        if(!changed)return question
        return out.append(question,from,question.length).toString().replace(spaces," ").trim()
    }
}
