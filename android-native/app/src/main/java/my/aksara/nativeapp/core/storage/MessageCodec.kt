package my.aksara.nativeapp.core.storage

import my.aksara.nativeapp.core.network.ProviderUsage
import org.json.JSONArray
import org.json.JSONObject

/** The single JSON shape of a stored [Message]; every field is re-validated on read. */
internal object MessageCodec {
    fun encode(it: Message): JSONObject = JSONObject().put("id", it.id).put("role", it.role)
                .put("text", it.text).put("at", it.at).put("incomplete", it.incomplete)
                .put("provider", it.provider ?: JSONObject.NULL)
                .put("model", it.model ?: JSONObject.NULL)
                .put("researchStatus", it.researchStatus ?: JSONObject.NULL)
                .put("toolsUsed", JSONArray(it.toolsUsed.take(12)))
                .put("evidenceLevel", it.evidenceLevel ?: JSONObject.NULL)
                .put("reviewApplied", it.reviewApplied ?: JSONObject.NULL).put("studioImageId",it.studioImageId ?: JSONObject.NULL)
                .put("routingMode",it.routingMode?:JSONObject.NULL).put("thinkingTarget",it.thinkingTarget?:JSONObject.NULL)
                .put("firstTokenMs",it.firstTokenMs?:JSONObject.NULL).put("durationMs",it.durationMs?:JSONObject.NULL)
                .put("fallbackUsed",it.fallbackUsed?:JSONObject.NULL)
                .put("providerUsage",it.providerUsage?.toJson()?:JSONObject.NULL)
                .put("routingAdmission",it.routingAdmission?:JSONObject.NULL)
                .put("connectorRepository",if(it.role=="assistant")it.connectorRepository?:JSONObject.NULL else JSONObject.NULL)
                .put("connectorWriteReceipts",JSONArray(if(it.role=="assistant")it.connectorWriteReceipts.filter(ConnectorWriteJournal::valid).take(32) else emptyList<String>()))
                .put("selectedSkillIds",JSONArray(if(it.role=="user")it.selectedSkillIds.filter(SkillSelectionJournal::validId).distinct().take(128) else emptyList<String>()))
                .put("selectedSkillDigest",if(it.role=="user")it.selectedSkillDigest?.let(SkillSelectionJournal::digest)?:JSONObject.NULL else JSONObject.NULL)
                .put("intentPreflightMs",it.intentPreflightMs?:JSONObject.NULL).put("gatewayRoutingMs",it.gatewayRoutingMs?:JSONObject.NULL)
                .put("failureClass",it.failureClass?:JSONObject.NULL).put("saraExperience",if(it.role=="user")it.saraExperience?:JSONObject.NULL else JSONObject.NULL)

    fun decode(it: JSONObject): Message =
        Message(it.getString("id"), it.getString("role"),
            // Earlier builds could persist leaked action control metadata in an assistant reply; never replay it.
            it.getString("text").let{text->if(it.getString("role")=="assistant")my.aksara.nativeapp.core.network.NativeActionFrame.stripControl(text) else text},
            it.getLong("at"),
                it.optBoolean("incomplete"), it.optString("provider").takeIf { id ->
                    !it.isNull("provider") && id.isNotBlank() && id != "null"
                },
                it.optString("model").takeIf { v -> v.isNotBlank() && v != "null" },
                it.optString("researchStatus").takeIf { v -> v.isNotBlank() && v != "null" },
                it.optJSONArray("toolsUsed")?.let { tools ->
                    (0 until minOf(tools.length(),12)).mapNotNull { index ->
                        tools.optString(index).takeIf { entry -> entry.isNotBlank() }
                    }
                } ?: emptyList(),
                it.optString("evidenceLevel").takeIf { v -> v.isNotBlank() && v != "null" },
                it.opt("reviewApplied") as? Boolean, it.optString("studioImageId").takeIf{v->v.matches(Regex("[a-f0-9-]{36}"))},
                it.optString("routingMode").takeIf{v->v in setOf("cahaya","adaptive","gelap")},
                it.optString("thinkingTarget").takeIf{v->v.isNotBlank()&&v!="null"}?.take(64),
                it.optLong("firstTokenMs",-1).takeIf{v->v>=0},
                it.optLong("durationMs",-1).takeIf{v->v>=0},
                it.opt("fallbackUsed") as? Boolean,
                it.optString("failureClass").takeIf { v -> v in setOf("timeout","cancelled","backend","transport","provider_unavailable","partial") },
                if(it.optString("role")=="user")it.opt("saraExperience") as? Boolean else null,
                ProviderUsage.parse(it.optJSONObject("providerUsage")),
                it.optString("routingAdmission").takeIf{v->v in setOf("protected_context","consented_context","standalone","consented_image","consented_document","reduced_context")},
                it.optLong("intentPreflightMs",-1).takeIf{v->v in 0L..200_000L},
                it.optLong("gatewayRoutingMs",-1).takeIf{v->v in 0L..200_000L},
                it.optString("connectorRepository").takeIf{v->it.optString("role")=="assistant"&&
                    v.matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}"))},
                if(it.optString("role")=="assistant")it.optJSONArray("connectorWriteReceipts")?.let{receipts->
                    (0 until minOf(receipts.length(),32)).mapNotNull{i->receipts.optString(i).takeIf(ConnectorWriteJournal::valid)}
                }.orEmpty() else emptyList(),
                if(it.optString("role")=="user")SkillSelectionJournal.ids(it.optJSONArray("selectedSkillIds")) else emptyList(),
                if(it.optString("role")=="user")SkillSelectionJournal.digest(it.optString("selectedSkillDigest")) else null)
}
