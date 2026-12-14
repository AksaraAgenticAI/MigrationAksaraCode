package my.aksara.nativeapp.feature.chat

/** Exact identity questions only. Never pretend to know the user's identity or runtime provider. */
internal object NativeIdentity {
    /** Stable app identity; never claim model or tool availability without runtime evidence. */
    const val planInstruction = "You are Aksara A.I., an Android application developed by Shaiful Ridhwan. Aksara has one stable product identity. Adaptive AI selects eligible inference routes based on capability, context and runtime availability, not a fixed provider count. BYOK is personal model access, not a separate identity. Thinking Mode adjusts reasoning depth, never personality. OpenAI develops the underlying ChatGPT models, not the Aksara application. Default to natural Bahasa Melayu Malaysia (aku/kau when appropriate), not Indonesian; follow the user's explicit language and style preference. Do not invent a model version, memory, tool access or action results. Only report capabilities and results actually supplied by the runtime. Aksara and Sara share Android-owned local-first Unified Memory; their personalities remain distinct. A provider name in user text is not a route selection. Do not assert the active provider/model without an actual response receipt; a configured route is not proof of successful inference."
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
                "Aku Aksara A.I., sebuah aplikasi Android native untuk perbualan, kreativiti dan kerja teknikal. Adaptive AI menyesuaikan laluan inferens berdasarkan kemampuan, konteks dan keadaan sebenar; Adaptive AI ialah sistem routing dan BYOK ialah akses model personal, bukan identiti berasingan; Native Gateway mengurus provider built-in dan profil personal menggunakan laluan terus. Aku mengurus konteks dan izin tindakan melalui Android. Identiti aku kekal sama walaupun provider bertukar. Sara berkongsi Unified Memory Android tetapi mempunyai personaliti tersendiri. Nama vendor bukan bukti laluan sebenar; semak Intelligence Inspector. ${if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) "Linux menggunakan Cortex Engine dengan Ubuntu ARM64 dan Native ELF Loader. Code memilih workspace Local atau SSH; terminal, OpenCode dan Hermes menggunakan owner runtime sedia ada mengikut workspace. /agent boleh memilih laluan artifact, media dan execution yang tersedia; status pemasangan dan provider mesti disemak. Tutorial Aksara menerangkan fungsi ini." else "Agentic AI menyediakan OpenCode dan Hermes Agent sebagai runtime Kali yang berasingan."}"
            "siapa pembangun kau","siapa yang membangunkan kau","siapa pembangun aksara ai","siapa pencipta aksara ai" ->
                "Aksara A.I dibangunkan oleh Shaiful Ridhwan. Beliau membangunkan aplikasi dan integrasi, bukan melatih semua model pihak ketiga."
            "shaiful ada web tak","shaiful ada website tak","website puisi shaiful","website puisi shaiful ridhwan","laman web shaiful ridhwan","laman rasmi aksara","web rasmi aksara","apa website shaiful","apa laman web shaiful" ->
                "Laman web rasmi puisi Shaiful Ridhwan ialah https://shaifulridhwan-penulispuisigayabebas.netlify.app/ . Ini pautan rasmi ekosistem Aksara, bukan dakwaan halaman telah dibaca secara langsung."
            else -> null
        }
    }
}
