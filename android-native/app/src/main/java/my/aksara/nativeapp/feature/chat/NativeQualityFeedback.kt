package my.aksara.nativeapp.feature.chat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Explicit owner ratings, metadata only, kept here. A rated model weighs a little more or less when Adaptive chooses;
 * the gateway is told one number per provider for its own choice, and no provider is told any. */
internal class NativeQualityFeedback(context:Context){
    private val prefs=context.getSharedPreferences("native_quality_v1",Context.MODE_PRIVATE)
    data class Sample(val id:String,val provider:String,val model:String,val task:String,val good:Boolean,val version:String="unknown")
    fun rows():List<Sample> = runCatching{
        val data=JSONArray(prefs.getString("rows","[]")?:"[]")
        (0 until minOf(data.length(),200)).mapNotNull{i->
            val row=data.optJSONObject(i)?:return@mapNotNull null
            Sample(row.optString("id"),row.optString("provider"),row.optString("model"),row.optString("task"),row.optBoolean("good"),row.optString("version","unknown").take(40))
                .takeIf{it.id.isNotBlank()&&it.provider in ProviderConnectionStatus.expected}
        }
    }.getOrDefault(emptyList())
    /** How often the owner marked answers of this model useful and not useful; an empty [model] means every model of the provider. */
    fun ratings(provider:String,model:String):Pair<Int,Int> = rows().filter{it.provider==provider&&(model.isEmpty()||it.model==model)}.let{own->own.count{it.good} to own.count{!it.good}}
    fun record(trace:NativeRequestTrace,good:Boolean):List<Sample>{
        if(trace.outcome!="done"||trace.requestId.isBlank()||trace.provider !in ProviderConnectionStatus.expected||trace.model.isBlank())return rows()
        val next=(rows().filterNot{it.id==trace.requestId}+Sample(trace.requestId.take(64),trace.provider,trace.model.take(100),trace.task.take(30),good,my.aksara.nativeapp.BuildConfig.SOURCE_COMMIT_SHA.take(12).ifBlank{"unknown"})).takeLast(200)
        prefs.edit().putString("rows",JSONArray().apply{next.forEach{put(JSONObject().put("id",it.id).put("provider",it.provider).put("model",it.model).put("task",it.task).put("good",it.good).put("version",it.version))}}.toString()).apply()
        return next
    }
    fun clear(){prefs.edit().remove("rows").apply()}
}
