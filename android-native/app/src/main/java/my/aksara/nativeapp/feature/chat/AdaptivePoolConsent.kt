package my.aksara.nativeapp.feature.chat

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.PublicInferenceEngine
import my.aksara.nativeapp.core.network.PublicProviderCatalog

/** One visible, revocable approval for Adaptive: whether saved context is shared, and with which recipients.
 * Not a provider ranking preference, and never a grant for Connector results,
 * separately protected data, or attachments without their own approval. */
internal object AdaptivePoolConsent {
    private const val STORE="aksara_adaptive_pool_approval"
    private const val KEY="ordinary_chat_pool_v1"
    // Owner-only build: absent settings inherit the owner's explicit ON default.
    // A recorded OFF remains authoritative across upgrades and restarts.
    const val DEFAULT_ENABLED=true
    private fun store(context:Context)=context.getSharedPreferences(STORE,Context.MODE_PRIVATE)
    fun allowed(context:Context):Boolean=store(context).getBoolean(KEY,DEFAULT_ENABLED)
    const val OFF_EN="Off keeps saved conversation context on-device for ordinary Adaptive chat. Eligible cloud providers receive the current question only (and separately approved attachments). Memory storage is unchanged."
    const val OFF_MS="Off mengekalkan konteks perbualan tersimpan pada peranti untuk chat Adaptive biasa. Penyedia awan yang layak menerima soalan semasa sahaja (serta lampiran yang diluluskan berasingan). Penyimpanan memori tidak berubah."
    fun set(context:Context,allowed:Boolean):Boolean=store(context).edit().putBoolean(KEY,allowed).commit()

    /** The recipients this approval covers now, by name, then how their use of the data is limited. */
    fun noticeEn(full:Boolean)="Adaptive automatically chooses among eligible "+names(full,"and")+" routes. When On, these providers may process your question and selected conversation history and memory. Selected query and skill topics may also use cloud semantic retrieval. Turn Off here to restrict ordinary Adaptive chat to the current question. Attachments and Connector data retain separate approvals. Aksara does not control provider retention."
    fun noticeMs(full:Boolean)="Adaptive memilih secara automatik antara laluan "+names(full,"dan")+" yang layak. Apabila On, penyedia ini boleh memproses soalan, sejarah perbualan dan memori terpilih. Pertanyaan dan topik kemahiran terpilih juga boleh menggunakan retrieval semantik awan. Pilih Off di sini untuk mengehadkan chat Adaptive biasa kepada soalan semasa. Lampiran dan data Connector masih memerlukan kelulusan berasingan. Aksara tidak mengawal retensi penyedia."
    private fun names(full:Boolean,and:String)=ProviderConnectionStatus.expected.filter{full||it !in added}.map{ProviderIdentity.of(it)?.name?:it}
        .let{it.dropLast(1).joinToString(", ")+" "+and+" "+it.last()}

    /** Recipients that joined after the original approval, which never named them. */
    val added:Set<String> = PublicProviderCatalog.ids-PublicProviderCatalog.previouslyApproved
    enum class Decision{UNDECIDED,ORIGINAL,ALL}
    // The recipients that were on screen when the owner decided. One added later is not in either record, so it
    // stays out and the same question is asked once more, for the whole pool.
    private const val RECIPIENTS="adaptive_recipients_v2"
    private const val DECLINED="adaptive_recipients_declined_v2"
    // The separate switch this approval replaces. What was decided there still stands.
    private const val LEGACY="direct_public_pool_v1"
    private fun approvedRecipients(context:Context):Set<String> = store(context).let{s->
        s.getStringSet(RECIPIENTS,null)?:if(s.getBoolean(LEGACY,false))added else emptySet()}
    fun decision(context:Context):Decision{
        val s=store(context)
        if(approvedRecipients(context).containsAll(added))return Decision.ALL
        val declined=s.getStringSet(DECLINED,null)?:if(s.contains(LEGACY))added else emptySet()
        return if((declined+approvedRecipients(context)).containsAll(added))Decision.ORIGINAL else Decision.UNDECIDED
    }
    private val changed=MutableStateFlow(0)
    /** Advances whenever the owner changes which providers Adaptive may use. */
    val changes=changed.asStateFlow()
    fun decide(context:Context,all:Boolean):Boolean=store(context).edit().remove(LEGACY)
        .putStringSet(RECIPIENTS,if(all)added else emptySet()).putStringSet(DECLINED,if(all)emptySet() else added).commit().also{changed.value++}
    /** Whether the device may contact this public provider at all. What it may receive is decided per request. */
    fun direct(context:Context,id:String):Boolean=id in PublicProviderCatalog.previouslyApproved||id in added&&id in approvedRecipients(context)

    fun engine(context:Context):PublicInferenceEngine{
        val app=context.applicationContext
        val feedback=NativeQualityFeedback(app)
        return PublicInferenceEngine.shared(app,approved={direct(app,it)},sharing={allowed(app)},ratings=feedback::ratings)
    }

    fun summaryEn(names:String)="Adaptive can now choose among ${ProviderConnectionStatus.expected.size} free providers. New: $names. This device contacts them directly, so they see its network address."
    fun summaryMs(names:String)="Adaptive kini boleh memilih antara ${ProviderConnectionStatus.expected.size} penyedia percuma. Baharu: $names. Peranti ini menghubungi mereka secara terus, jadi mereka nampak alamat rangkaiannya."
    const val SHARED_EN="Your question and the context you already share with Adaptive may go to the provider that answers. Horde and Faucet LLM are run by volunteers or other operators, so they get standalone questions only. Free Kilo routes may keep prompts."
    const val SHARED_MS="Soalan anda dan konteks yang sudah dikongsi dengan Adaptive boleh dihantar kepada penyedia yang menjawab. Horde dan Faucet LLM dikendalikan sukarelawan atau operator lain, jadi mereka menerima soalan tunggal sahaja. Laluan percuma Kilo mungkin menyimpan prompt."
    const val KEPT_EN="Text recognised as a password, key or identity number is not sent. Attachments and Connectors keep their own approvals. Paid models are never used."
    const val KEPT_MS="Teks yang dikenal pasti sebagai kata laluan, kunci atau nombor pengenalan tidak dihantar. Lampiran dan Connector kekal dengan kelulusan sendiri. Model berbayar tidak sekali-kali digunakan."
}

/** The one question about Adaptive's recipients. Leaving it without an answer keeps the original providers. */
@Composable internal fun AdaptivePoolConfirmation(onClose:()->Unit){
    val context=LocalContext.current
    fun decide(all:Boolean){AdaptivePoolConsent.decide(context,all);onClose()}
    val total=ProviderConnectionStatus.expected.size
    val names=AdaptivePoolConsent.added.sortedBy{ProviderConnectionStatus.expected.indexOf(it)}.map{ProviderIdentity.of(it)?.name?:it}
    AksaraNativeGlassDialog(onDismissRequest={if(AdaptivePoolConsent.decision(context)==AdaptivePoolConsent.Decision.UNDECIDED)decide(false) else onClose()}){
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                AksaraText(uiLabel("Adaptive Providers","Penyedia Adaptive"),size=16f,weight=650)
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraText(uiLabel(AdaptivePoolConsent.summaryEn(names.dropLast(1).joinToString(", ")+" and "+names.last()),
                        AdaptivePoolConsent.summaryMs(names.dropLast(1).joinToString(", ")+" dan "+names.last())),size=12f,line=18f)
                    AksaraText(uiLabel(AdaptivePoolConsent.SHARED_EN,AdaptivePoolConsent.SHARED_MS),size=12f,line=18f)
                    AksaraText(uiLabel(AdaptivePoolConsent.KEPT_EN,AdaptivePoolConsent.KEPT_MS),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraButton(uiLabel("Keep Original ${total-names.size}","Kekal ${total-names.size} Asal"),{decide(false)},Modifier.weight(1f),height=40.dp)
                    AksaraButton(uiLabel("Allow All $total","Benarkan $total"),{decide(true)},Modifier.weight(1f),height=40.dp)
                }
            }
        }
    }
}

/** Reopens the same question from a place that shows its result. */
@Composable internal fun AdaptivePoolReview(enabled:Boolean){
    val context=LocalContext.current
    val changes by AdaptivePoolConsent.changes.collectAsState()
    val all=remember(changes){AdaptivePoolConsent.decision(context)==AdaptivePoolConsent.Decision.ALL}
    var asking by remember{mutableStateOf(false)}
    val total=ProviderConnectionStatus.expected.size
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        val used=if(all)total else total-AdaptivePoolConsent.added.size
        AksaraText(uiLabel("Adaptive uses $used of $total providers.","Adaptive menggunakan $used daripada $total penyedia."),size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
        AksaraButton(uiLabel("Review Provider Access","Semak Akses Penyedia"),{asking=true},Modifier.fillMaxWidth(),height=36.dp,enabled=enabled)
    }
    if(asking)AdaptivePoolConfirmation{asking=false}
}
