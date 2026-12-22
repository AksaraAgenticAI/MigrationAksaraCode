package my.aksara.nativeapp.feature.chat

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import my.aksara.nativeapp.core.network.PublicProviderCatalog

/** One visible, revocable approval for ordinary Adaptive chat. Not a
 * provider ranking preference, and never a grant for Connector results,
 * separately protected data, or attachments without their own approval. */
internal object AdaptivePoolConsent {
    private const val STORE="aksara_adaptive_pool_approval"
    private const val KEY="ordinary_chat_pool_v1"
    const val NOTICE_EN="Adaptive automatically chooses among eligible Gemini, Groq, OpenRouter, Cloudflare AI, SEA-LION, CrowLLM, APIsFreeLLM and NaraRouter routes. This device contacts APIsFreeLLM directly. When On, these providers may process your question and selected conversation history and memory. Selected query and skill topics may also use cloud semantic retrieval. Turn Off here to restrict ordinary Adaptive chat to the current question. Attachments and Connector data retain separate approvals. Aksara does not control provider retention."
    const val NOTICE_MS="Adaptive memilih secara automatik antara laluan Gemini, Groq, OpenRouter, Cloudflare AI, SEA-LION, CrowLLM, APIsFreeLLM dan NaraRouter yang layak. Peranti ini menghubungi APIsFreeLLM secara terus. Apabila On, penyedia ini boleh memproses soalan, sejarah perbualan dan memori terpilih. Pertanyaan dan topik kemahiran terpilih juga boleh menggunakan retrieval semantik awan. Pilih Off di sini untuk mengehadkan chat Adaptive biasa kepada soalan semasa. Lampiran dan data Connector masih memerlukan kelulusan berasingan. Aksara tidak mengawal retensi penyedia."
    // Owner-only build: absent settings inherit the owner's explicit ON default.
    // A recorded OFF remains authoritative across upgrades and restarts.
    const val DEFAULT_ENABLED=true
    fun allowed(context:Context):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).getBoolean(KEY,DEFAULT_ENABLED)
    const val OFF_EN="Off keeps saved conversation context on-device for ordinary Adaptive chat. Eligible cloud providers receive the current question only (and separately approved attachments). Memory storage is unchanged."
    const val OFF_MS="Off mengekalkan konteks perbualan tersimpan pada peranti untuk chat Adaptive biasa. Penyedia awan yang layak menerima soalan semasa sahaja (serta lampiran yang diluluskan berasingan). Penyimpanan memori tidak berubah."
    fun set(context:Context,allowed:Boolean):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit().putBoolean(KEY,allowed).commit()

    // Recipients added later were never named in the approval above, so they start Off and are asked about once,
    // here, instead of inheriting it.
    private const val PUBLIC_KEY="direct_public_pool_v1"
    const val PUBLIC_EN="Faucet LLM, Kilo, Horde, OVH Cloud and Block Run are free public services. When On, this device contacts them directly, so they see its network address. Kilo, OVH Cloud and Block Run may process your question with the context you already share with Adaptive; free Kilo routes may keep prompts to improve their services. Horde runs on volunteers' computers and Faucet LLM forwards requests to other operators, so both receive standalone questions only. Text recognised as a password, key or identity number is not sent. Paid models are never used."
    const val PUBLIC_MS="Faucet LLM, Kilo, Horde, OVH Cloud dan Block Run ialah servis awam percuma. Apabila On, peranti ini menghubungi mereka secara terus, jadi mereka nampak alamat rangkaiannya. Kilo, OVH Cloud dan Block Run boleh memproses soalan anda bersama konteks yang sudah dikongsi dengan Adaptive; laluan percuma Kilo mungkin menyimpan prompt untuk menambah baik servis mereka. Horde berjalan pada komputer sukarelawan dan Faucet LLM memanjangkan permintaan kepada operator lain, jadi kedua-duanya menerima soalan tunggal sahaja. Teks yang dikenal pasti sebagai kata laluan, kunci atau nombor pengenalan tidak dihantar. Model berbayar tidak pernah digunakan."
    private val changed=MutableStateFlow(0)
    /** Advances whenever the owner changes this approval. */
    val publicChanges=changed.asStateFlow()
    fun publicAllowed(context:Context):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).getBoolean(PUBLIC_KEY,false)
    fun setPublic(context:Context,allowed:Boolean):Boolean=context.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit().putBoolean(PUBLIC_KEY,allowed).commit().also{changed.value++}
    /** Whether the device may contact this public provider at all. What it may receive is decided per request. */
    fun direct(context:Context,id:String):Boolean=id in PublicProviderCatalog.previouslyApproved||publicAllowed(context)
}
