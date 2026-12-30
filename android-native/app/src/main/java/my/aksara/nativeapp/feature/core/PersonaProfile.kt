package my.aksara.nativeapp.feature.core

import android.content.Context
import my.aksara.nativeapp.core.network.AksaraBrain
import my.aksara.nativeapp.core.network.NativeSensitiveInput
import my.aksara.nativeapp.feature.backup.RestoreRecovery

/** User-owned identity only. Never a WritingShelf document or an automatically learned memory. */
internal object PersonaProfile {
    const val STORE="aksara_persona"
    const val KEY="markdown"
    const val MAX_LENGTH=6000
    fun default(context:Context)=AksaraBrain.load(context).editablePersona
    private fun prefs(context:Context)=context.getSharedPreferences(STORE,Context.MODE_PRIVATE)
    fun read(context:Context):String=prefs(context).getString(KEY,null)?.takeIf(::valid)?:default(context)
    fun valid(value:String)=value.isNotBlank()&&value.length<=MAX_LENGTH&&!NativeSensitiveInput.detected(value)
    fun save(context:Context,value:String):Boolean{
        RestoreRecovery.requireReady()
        return valid(value)&&prefs(context).edit().putString(KEY,value).commit()
    }
    fun reset(context:Context):Boolean{
        RestoreRecovery.requireReady()
        return prefs(context).edit().remove(KEY).commit()
    }
    /** Custom personal context is never included in isolated or context-sharing-off requests. */
    fun customForInference(context:Context,authorized:Boolean):String? =
        if(authorized)read(context).takeIf{it!=default(context)&&valid(it)} else null
}
