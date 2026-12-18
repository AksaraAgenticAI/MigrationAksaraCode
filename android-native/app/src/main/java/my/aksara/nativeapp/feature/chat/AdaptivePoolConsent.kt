package my.aksara.nativeapp.feature.chat

import android.content.Context

/** One visible, revocable approval for ordinary Adaptive chat. Not a
 * provider ranking preference, and never a grant for Connector results,
 * separately protected data, or attachments without their own approval. */
internal object AdaptivePoolConsent {
    private const val STORE="aksara_adaptive_pool_approval"
    private const val KEY="ordinary_chat_pool_v1"
    const val NOTICE_EN="Adaptive automatically chooses among eligible Gemini, Groq, OpenRouter, Cloudflare AI, SEA-LION, CrowLLM, APIsFreeLLM and NaraRouter routes. When On, these providers may process your question and selected conversation history and memory. Selected query and skill topics may also use cloud semantic retrieval. Turn Off here to restrict ordinary Adaptive chat to the current question. Attachments and Connector data retain separate approvals. Aksara does not control provider retention."
    const val NOTICE_MS="Adaptive memilih secara automatik antara laluan Gemini, Groq, OpenRouter, Cloudflare AI, SEA-LION, CrowLLM, APIsFreeLLM dan NaraRouter yang layak. Apabila On, penyedia ini boleh memproses soalan, sejarah perbualan dan memori terpilih. Pertanyaan dan topik kemahiran terpilih juga boleh menggunakan retrieval semantik awan. Pilih Off di sini untuk mengehadkan chat Adaptive biasa kepada soalan semasa. Lampiran dan data Connector masih memerlukan kelulusan berasingan. Aksara tidak mengawal retensi penyedia."
    // Owner-only build: absent settings inherit the owner's explicit ON default.
    // A recorded OFF remains authoritative across upgrades and restarts.
    const val DEFAULT_ENABLED=true
    fun allowed(context:Context):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).getBoolean(KEY,DEFAULT_ENABLED)
    const val OFF_EN="Off keeps saved conversation context on-device for ordinary Adaptive chat. Eligible cloud providers receive the current question only (and separately approved attachments). Memory storage is unchanged."
    const val OFF_MS="Off mengekalkan konteks perbualan tersimpan pada peranti untuk chat Adaptive biasa. Penyedia awan yang layak menerima soalan semasa sahaja (serta lampiran yang diluluskan berasingan). Penyimpanan memori tidak berubah."
    fun set(context:Context,allowed:Boolean):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit().putBoolean(KEY,allowed).commit()
}
