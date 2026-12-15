package my.aksara.nativeapp.feature.chat

import android.content.Context

/** One visible, revocable approval for ordinary Adaptive chat. Not a
 * provider ranking preference, and never a grant for Connector results,
 * separately protected data, or attachments without their own approval. */
internal object AdaptivePoolConsent {
    private const val STORE="aksara_adaptive_pool_approval"
    private const val KEY="ordinary_chat_pool_v1"
    const val NOTICE_EN="Adaptive automatically chooses among eligible Gemini, Groq, OpenRouter, Cloudflare AI, SEA-LION, CrowLLM, APIsFreeLLM and NaraRouter routes. Allow these providers to process your question and selected conversation history and memory. This approval remains until revoked in Privacy. Attachments and Connector data retain separate approvals. Aksara does not control provider retention."
    const val NOTICE_MS="Adaptive memilih secara automatik antara laluan Gemini, Groq, OpenRouter, Cloudflare AI, SEA-LION, CrowLLM, APIsFreeLLM dan NaraRouter yang layak. Benarkan penyedia ini memproses soalan, sejarah perbualan dan memori terpilih. Kelulusan kekal sehingga ditarik balik dalam Privacy. Lampiran dan data Connector masih memerlukan kelulusan berasingan. Aksara tidak mengawal retensi penyedia."
    fun allowed(context:Context):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).getBoolean(KEY,false)
    // Distinguish a fresh installation from an explicit OFF choice. Never
    // reopen first-use consent merely because the owner has revoked it.
    fun hasChoice(context:Context):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).contains(KEY)
    const val OFF_EN="Off keeps saved conversation context on-device for ordinary Adaptive chat. Eligible cloud providers receive the current question only (and separately approved attachments). Memory storage is unchanged."
    const val OFF_MS="Off mengekalkan konteks perbualan tersimpan pada peranti untuk chat Adaptive biasa. Penyedia awan yang layak menerima soalan semasa sahaja (serta lampiran yang diluluskan berasingan). Penyimpanan memori tidak berubah."
    fun set(context:Context,allowed:Boolean):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit().putBoolean(KEY,allowed).commit()
}
