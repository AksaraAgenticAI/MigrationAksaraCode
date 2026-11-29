package my.aksara.nativeapp.feature.chat

/** Exact identity questions only. Never pretend to know the user's identity or runtime provider. */
internal object NativeIdentity {
    // Journey matching intentionally removes "kau"; identity must preserve subject pronouns.
    private fun normalizeIdentity(question:String):String {
        if(question.length>180)return ""
        val text=java.text.Normalizer.normalize(question.lowercase(java.util.Locale.ROOT),java.text.Normalizer.Form.NFKC)
            .replace(Regex("""\ba\s*[.]\s*i\b"""),"ai")
            .replace(Regex("""[^\p{L}\p{N}]+""")," ").trim()
        val aliases=mapOf("sape" to "siapa","sapa" to "siapa","syape" to "siapa","ko" to "kau","kow" to "kau","ape" to "apa")
        return text.split(Regex("""\s+""")).joinToString(" "){aliases[it]?:it}
            .replace(Regex("""\ba i\b"""),"ai")
    }
    fun answer(question:String):String? {
        val q=normalizeIdentity(question)
        return when(q){
            "siapa kau","kau siapa","siapakah kau","siapa awak","awak siapa","siapakah awak","apa itu aksara ai","kenalkan diri kau","perkenalkan diri kau","who are you" ->
                "Aku Aksara A.I., pembantu Android Native dalam ekosistem Aksara Moden yang dibangunkan oleh Shaiful Ridhwan. Aku mengurus konteks dan strategi pada Android, dengan Adaptive AI untuk memilih model melalui Native Gateway. Identiti aku kekal sama walaupun provider bertukar. ${if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) "Linux menggunakan Cortex Engine dengan Ubuntu ARM64. Main Session ialah terminal Ubuntu; OpenCode (Build/Plan) dan Hermes (Autonomous) menggunakan interface native serta engine rasmi. /agent boleh memilih laluan artifact, media dan execution yang tersedia; status pemasangan dan provider mesti disemak. Tutorial Aksara menerangkan fungsi ini." else "Agentic AI menyediakan OpenCode dan Hermes Agent sebagai runtime Kali yang berasingan."} ⚙️📚"
            "siapa pembangun kau","siapa yang membangunkan kau","siapa pembangun aksara ai","siapa pencipta aksara ai" ->
                "Aksara A.I. dibangunkan oleh Shaiful Ridhwan, dikenali sebagai The Coder Poet dan penulis puisi gaya bebas. Beliau membangunkan aplikasi Aksara, bukan mencipta genre puisi gaya bebas atau melatih sendiri semua model awan. 📚💻"
            "shaiful ada web tak","shaiful ada website tak","website puisi shaiful","website puisi shaiful ridhwan","laman web shaiful ridhwan","laman rasmi aksara","web rasmi aksara","apa website shaiful","apa laman web shaiful" ->
                "Laman web rasmi puisi Shaiful Ridhwan ialah https://shaifulridhwan-penulispuisigayabebas.netlify.app/ . Ini pautan rasmi ekosistem Aksara, bukan dakwaan halaman telah dibaca secara langsung. 📚🌐"
            else -> null
        }
    }
}
