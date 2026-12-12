package my.aksara.nativeapp.core.mcp

import android.content.Context
import java.util.UUID

/** One persistent preference, no persistent provider or tool permission grants.
 * Automatic authorization is owned by the current request only. */
internal object ConnectorSharingPolicy {
    enum class Mode{AUTOMATIC,ASK,LOCAL}
    enum class Decision{ASK,REUSE,BLOCK}
    data class Snapshot(val mode:Mode,val revision:String)
    private const val STORE="aksara_privacy"
    private const val MODE="connector_sharing_mode"
    private const val REVISION="connector_sharing_revision"
    fun read(context:Context):Snapshot=synchronized(this){
        try{
            val p=context.getSharedPreferences(STORE,Context.MODE_PRIVATE)
            val mode=p.getString(MODE,null)?.let{Mode.valueOf(it)}?:Mode.AUTOMATIC
            Snapshot(mode,p.getString(REVISION,"initial")?:"initial")
        }catch(_:Exception){Snapshot(Mode.LOCAL,"unavailable")}
    }
    fun set(context:Context,mode:Mode):Boolean=synchronized(this){
        try{
            context.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit()
                .putString(MODE,mode.name).putString(REVISION,UUID.randomUUID().toString()).commit()
        }catch(_:Exception){false}
    }
    fun decision(mode:Mode,approvedScope:Boolean):Decision=when(mode){
        Mode.LOCAL->Decision.BLOCK
        Mode.ASK->Decision.ASK
        Mode.AUTOMATIC->if(approvedScope)Decision.REUSE else Decision.ASK
    }
}
