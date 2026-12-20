package my.aksara.nativeapp.feature.chat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Application-issued references to media the owner already has in this conversation, so a model can ask to
 * edit or animate "the second picture" without ever naming a path. Each turn Android issues short handles
 * (a1 = newest generated asset, then a2...; `attachment` = the image or audio attached to this turn). A model
 * may only choose one of the issued handles; Android resolves it to the artifact of an assistant message in the
 * visible session and re-validates the file (kind, size, container) before any bytes are used.
 */
internal object GeneratedAssetRefs {
    const val ATTACHMENT="attachment"
    private const val MAX=6
    private val handle=Regex("a[1-6]")
    data class Ref(val handle:String,val messageId:String,val kind:String)

    fun validHandle(value:String)=value==ATTACHMENT||handle.matches(value)

    /** Newest first; only assistant messages of the visible session whose artifact is an image or video. */
    fun issue(messageIds:List<String>,kindOf:(String)->String?):List<Ref> =
        messageIds.asReversed().asSequence().mapNotNull{id->kindOf(id)?.let{id to it}}.take(MAX)
            .mapIndexed{i,(id,kind)->Ref("a"+(i+1),id,kind)}.toList()

    fun kindOf(context:Context,messageId:String):String? = runCatching{
        when(AutonomousArtifacts.lookup(context,messageId)?.kind){
            AutonomousCore.Kind.IMAGE->"image"
            AutonomousCore.Kind.VIDEO->"video"
            else->null
        }
    }.getOrNull()

    /** Wire description of the issued handles for the model (kinds and order only; no ids, paths or content). */
    fun describe(refs:List<Ref>,attachment:String?):JSONArray = JSONArray().also{a->
        attachment?.let{a.put(JSONObject().put("ref",ATTACHMENT).put("kind",it))}
        refs.forEach{a.put(JSONObject().put("ref",it.handle).put("kind",it.kind))}
    }

    /** The real container type; generated images are stored as output.png whatever the provider returned. */
    fun sniff(bytes:ByteArray):String? = when{
        bytes.size>=8&&bytes.copyOfRange(0,8).contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a))->"image/png"
        bytes.size>=3&&bytes[0]==0xff.toByte()&&bytes[1]==0xd8.toByte()&&bytes[2]==0xff.toByte()->"image/jpeg"
        bytes.size>=12&&String(bytes,0,4,Charsets.US_ASCII)=="RIFF"&&String(bytes,8,4,Charsets.US_ASCII)=="WEBP"->"image/webp"
        else->null
    }

    /** Inline media JSON for one issued image reference, or null when it is no longer a valid image. */
    fun loadImage(context:Context,ref:Ref):String? = runCatching{
        require(ref.kind=="image")
        val artifact=requireNotNull(AutonomousArtifacts.lookup(context,ref.messageId))
        require(artifact.kind==AutonomousCore.Kind.IMAGE&&artifact.file.length() in 1..3_600_000)
        val bytes=artifact.file.readBytes()
        try{
            val mime=requireNotNull(sniff(bytes))
            JSONArray().put(JSONObject().put("mimeType",mime).put("data",java.util.Base64.getEncoder().encodeToString(bytes))).toString()
        }finally{bytes.fill(0)}
    }.getOrNull()
}
