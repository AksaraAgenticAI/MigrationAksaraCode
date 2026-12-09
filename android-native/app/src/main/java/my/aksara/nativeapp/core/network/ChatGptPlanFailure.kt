package my.aksara.nativeapp.core.network

import org.json.JSONObject
import java.io.IOException

/** Only bounded, machine-readable evidence is exposed; raw OAuth bodies may contain secrets. */
internal class ChatGptPlanFailure(val http:Int,val code:String,val requestId:String,val shape:String):IOException(
    "ChatGPT request failed (HTTP $http)"+(if(code.isNotBlank())" · $code" else "")+
        (if(requestId.isNotBlank())" · Request $requestId" else "")
){
    val terminalRefresh get()=code in setOf("invalid_grant","invalid_refresh_token","token_expired",
        "refresh_token_expired","refresh_token_invalidated","refresh_token_reused")
    val pause get()=when{
        code=="subscription_sharing_usage_limit_exceeded"||http==429->"Usage limit reached"
        code=="subscription_sharing_user_not_eligible"->"Plan unavailable for account"
        http==401->"Account authorization rejected"
        http==403->"Plan access restricted"
        else->""
    }
    companion object {
        private fun field(value:String)=value.takeIf{it.length<=128&&it.matches(Regex("[A-Za-z0-9_.:-]+"))}.orEmpty()
        // Allow only documented machine-code forms, not arbitrary server prose.
        private fun machine(value:String)=field(value).takeIf{it.startsWith("subscription_sharing_")||it.startsWith("chatpass_v2_")||
            it in setOf("invalid_grant","invalid_refresh_token","token_expired","refresh_token_expired","refresh_token_invalidated","refresh_token_reused","invalid_client")}.orEmpty()
        fun parse(http:Int,body:JSONObject?,requestId:String):ChatGptPlanFailure{
            val error=body?.opt("error")
            val code=when(error){is JSONObject->error.optString("code");is String->error;else->""}
            val shape=when{error is JSONObject->"structured";error is String->"oauth";body?.has("detail")==true->"detail";else->"unknown"}
            return ChatGptPlanFailure(http,machine(code),field(requestId),shape)
        }
    }
}

/** Bounded local protocol/transport diagnostics, never raw service text or credentials. */
internal class ChatGptStreamFailure(message:String):IOException(message)
