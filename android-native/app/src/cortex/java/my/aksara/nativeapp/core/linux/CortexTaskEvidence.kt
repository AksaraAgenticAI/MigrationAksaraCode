package my.aksara.nativeapp.core.linux

/** Conservative evidence check: only explicit creation + requested deliverable format.
 * Missing changed artifact is inconclusive, not proof that the file does not exist. */
internal object CortexTaskEvidence {
    fun expected(prompt:String):Set<String>{
        val q=prompt.lowercase(java.util.Locale.ROOT)
        if(!Regex("""\b(?:buat|bina|cipta|hasilkan|jana|create|generate|build|render|export|eksport|simpan)\b""").containsMatchIn(q))return emptySet()
        val formats=linkedSetOf<String>()
        if(Regex("""\b(?:video|mp4)\b""").containsMatchIn(q)&&!Regex("""\b(?:skrip|script|kod|code)\s+(?:untuk|to|for)\s+(?:video|generate video)\b""").containsMatchIn(q))formats+="mp4"
        for(ext in listOf("pdf","docx","xlsx","pptx","csv","png"))if(Regex("""\b$ext\b""").containsMatchIn(q))formats+=ext
        return formats
    }
    fun missing(prompt:String,paths:List<String>):Set<String> =
        expected(prompt)-paths.map{it.substringAfterLast('.',"").lowercase(java.util.Locale.ROOT)}.toSet()
}
