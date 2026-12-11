package my.aksara.nativeapp.core.linux

import org.json.JSONObject

/** Recovery metadata only. Never persists/replays prompts, transcripts, tools or credentials. */
internal object CortexSessionCheckpoint {
    fun needsRecovery(status:String)=status in setOf("Running","Installing","Cancelling","Outcome Unknown","Interrupted")
    fun encode(s:CortexNativeState, active:Boolean):String = JSONObject().apply {
        put("schema",2);put("workspace",s.workspace);put("mode",s.mode);put("model",s.model)
        put("provider",s.provider);put("session",s.session);put("profileId",s.profileId);put("interrupted",active||s.status=="Interrupted"||s.status=="Outcome Unknown")
    }.toString()
    fun decode(value:String):CortexNativeState? = runCatching {
        val j=JSONObject(value)
        val workspace=j.optString("workspace","default")
        val savedMode=j.optString("mode","build")
        require(savedMode in setOf("plan","build"))
        // One-time migration: old installs defaulted to Plan. New explicit Plan choices persist.
        val mode=if(j.optInt("schema",1)<2 && savedMode=="plan")"build" else savedMode
        val model=j.optString("model")
        val provider=j.optString("provider")
        val session=j.optString("session")
        val profileId=j.optString("profileId")
        require(profileId.isEmpty()||Regex("[a-f0-9-]{36}").matches(profileId))
        require(Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,47}").matches(workspace))
        require(mode in setOf("plan","build"))
        require(model.isEmpty()||Regex("[A-Za-z0-9._:/@+-]{1,160}").matches(model))
        require(provider.isEmpty()||Regex("[A-Za-z0-9_-]{1,60}").matches(provider))
        require(session.isEmpty()||Regex("[A-Za-z0-9_.:-]{1,160}").matches(session))
        CortexNativeState(workspace=workspace,mode=mode,model=model,provider=provider,session=session,profileId=profileId,
            status=if(j.optBoolean("interrupted"))"Interrupted" else "Idle")
    }.getOrNull()
}
