package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.AksaraPermissions
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.feature.today.TodayRepository
import my.aksara.nativeapp.feature.today.todayLocation
import org.json.JSONObject

/**
 * Carries out a model's typed proposal that is not a single native tool request. A proposal never authorizes anything:
 * paid media, agent tasks and connector actions ask the owner, memory changes must match the owner's own words, and
 * search needs the saved public-research grant.
 */
internal class ChatTypedActions(private val host: ChatTurnHost, private val autonomous: ChatAutonomousTurn) {
    /** What was offered to the model for this turn; a proposal outside it is refused. */
    class Offer(
        val api: ChatApi,
        val personalRoute: PersonalRoute?,
        val personalSession: PersonalInferenceSession?,
        val personalMedia: Boolean,
        val assets: List<GeneratedAssetRefs.Ref>,
        val connectors: List<Pair<String, String>>,
        val memoryQuestion: String,
    )

    private val app get() = host.app
    private var savedContext
        get() = host.savedContext
        set(value) { host.savedContext = value }

    suspend fun run(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done? = when (action.action) {
        "task.run" -> runTask(turn, offer, action)
        "media.generate" -> generateMedia(turn, offer, action)
        "memory.manage" -> changeMemory(turn, offer, action)
        "connector.use" -> useConnector(turn, offer, action)
        "explore.read" -> readExplore(turn, offer, action)
        "explore.open" -> if (!turn.isCurrent) null else ExploreActions.open(app, action, turn.previous.filter { it.role == "user" }.map { it.text } + turn.question, ::label)
        "explore.save" -> ExploreActions.save(app, action, turn.previous.lastOrNull { it.role == "assistant" && !it.incomplete }?.text.orEmpty(), ::label) { proposal ->
            turn.isCurrent && host.approve(proposal) && turn.isCurrent
        }
        "web.search" -> searchWeb(turn, offer, action)
        "web.read" -> readPage(turn, offer, action)
        "live.weather", "live.prayer" -> liveFact(turn, action)
        else -> null
    }

    /** The exact task is shown first: a page or a connector may have written it, and the agent runs commands. */
    suspend fun allowOutsideTask(turn: ChatTurn, action: NativeActionDirective): Boolean = turn.isCurrent && host.approve(McpChatTools.Approval(
        java.util.UUID.randomUUID().toString(), "OpenCode", "Cortex", label("Task suggested after reading outside content", "Tugasan dicadangkan selepas membaca kandungan luar"),
        action.prompt, engineering = true)) && turn.isCurrent

    private fun label(english: String, malay: String) = backgroundUiLabel(app, english, malay)

    private fun refused(english: String, malay: String) = refused(label(english, malay))

    private fun refused(text: String) = ChatEvent.Done(text, "aksara_local", emptyList(), model = "native-action-v1", researchStatus = "native_unavailable")

    private fun finished(result: ChatAutonomousTurnRunner.Outcome) = ChatEvent.Done(result.text, "aksara_local", emptyList(),
        model = ChatAutonomousTurn.MODEL, researchStatus = if (result.partial) "native_partial" else if (result.success) "native_observation" else "native_unavailable", toolsUsed = result.reportedTools(),nativeAudit=result.audit,partial=result.partial,partialReason=if(result.partial)"unknown" else "")

    private suspend fun runTask(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done {
        if (!turn.nativeEligible) return refused("An autonomous task needs a message without an attachment or Skill. No task was run.", "Tugasan autonomi memerlukan giliran tanpa lampiran atau Skill. Tiada tugasan dijalankan.")
        val task = runCatching { AutonomousCore.typed(action.args.optString("mode"), action.prompt) }
            .getOrElse { return refused(it.message ?: "Task is invalid. Nothing was run.") }
        return finished(autonomous.run(turn, offer.api, eligible = true, task = task))
    }

    private suspend fun generateMedia(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done {
        if (!offer.personalMedia) return refused("No personal media provider is allowed. No media request was sent.", "Tiada provider media peribadi yang dibenarkan. Tiada permintaan media dihantar.")
        // Resolve an issued asset handle to real bytes; the operation becomes a genuine edit or animation of that asset,
        // never a silent text-to-image substitute.
        val reference = action.args.optString("reference")
        var kind = action.args.optString("kind")
        var input = turn.attachment
        var image = ChatTurnAttachments.isReferenceImage(turn.attachment)
        var audio = ChatTurnAttachments.isReferenceAudio(turn.attachment)
        if (reference == GeneratedAssetRefs.ATTACHMENT) {
            if (!image && !audio) return refused("This message has no image or audio attached. No media request was sent.", "Tiada imej atau audio dilampirkan pada giliran ini. Tiada permintaan media dihantar.")
            if (image && kind == "image") kind = "edit"
            if (image && kind == "video") kind = "animate"
        } else if (reference.isNotEmpty()) {
            val issued = offer.assets.firstOrNull { it.handle == reference }
                ?: return refused("That file does not belong to this chat. No media request was sent.", "Rujukan aset tidak sah untuk perbualan ini. Tiada permintaan media dihantar.")
            if (issued.kind != "image") return refused("Your personal media provider cannot edit or convert an existing video yet. No media request was sent.", "Suntingan atau penukaran video sedia ada belum disokong oleh laluan media peribadi. Tiada permintaan media dihantar.")
            val media = withContext(Dispatchers.IO) { GeneratedAssetRefs.loadImage(app, issued) }
                ?: return refused("The reference file is gone or too large to edit. No media request was sent.", "Aset rujukan tidak lagi tersedia atau melebihi had saiz suntingan. Tiada permintaan media dihantar.")
            kind = when (kind) {
                "image", "edit" -> "edit"
                "video", "animate" -> "animate"
                else -> return refused("This operation does not accept a reference image. No media request was sent.", "Operasi ini tidak menerima imej rujukan. Tiada permintaan media dihantar.")
            }
            input = ActiveAttachment(listOf("generated-" + issued.handle), "", "", media, "[]", System.currentTimeMillis())
            image = true
            audio = false
        } else if (kind in setOf("edit", "animate") && !image)
            return refused("Choose a reference image first: attach one, or refer to an image generated earlier. No media request was sent.", "Pilih imej rujukan dahulu: lampirkan imej atau rujuk imej yang dijana sebelum ini. Tiada permintaan media dihantar.")
        val proposal = PersonalMediaProposal.from(JSONObject(action.args.toString()).put("kind", kind), action.prompt, image, audio)
        val route = withContext(Dispatchers.IO) { PersonalProviderVault(app).mediaRoute(proposal) }
            ?: return refused("The allowed personal media model does not support this request. No media request was sent.", "Model media peribadi yang dibenarkan tidak menyokong permintaan ini. Tiada permintaan media dihantar.")
        val request = PersonalMediaRequest.requestFor(route.second.profile, proposal)
            ?: return refused("The allowed personal media model does not support these settings. No media request was sent.", "Model media peribadi yang dibenarkan tidak menyokong parameter ini. Tiada permintaan media dihantar.")
        val api = if (offer.personalSession != null && route.second.profile == offer.personalRoute?.second?.profile) offer.api
            else host.api.withPersonal(PersonalInferenceSession(app, route.first, route.second))
        return finished(autonomous.run(turn, api, eligible = true, attachment = input, task = AutonomousCore.media(request)))
    }

    /** The receipt is kept, because a model that reads it may answer in its own words. */
    private suspend fun changeMemory(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done =
        proposedMemory(turn, offer, action).also { turn.memoryReceipts += it.reply }

    private suspend fun proposedMemory(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done {
        if (offer.personalRoute == null && !AdaptiveContextSharing.allowed(app)) return refused("Context sharing is off. No change was saved.", "Perkongsian konteks dimatikan. Tiada perubahan disimpan.")
        if (!host.memoryAvailable) return refused("Memory is off. No change was saved.", "Memori dimatikan. Tiada perubahan disimpan.")
        val operation = action.args.optString("op")
        val old = savedContext
        // The model may point at nothing that exists. What the owner clearly asked to keep is then kept in their own words.
        val learned = AksaraMemoryProfile.applyTypedProposal(old.memoryNotes, offer.memoryQuestion, action.args)
            ?: AksaraMemoryProfile.askedToKeep(old.memoryNotes, offer.memoryQuestion).takeIf { operation != "delete" }
            ?: return refused("The memory change does not match your own words exactly. No change was saved.", "Perubahan memori tidak dapat dipadankan dengan tepat kepada kata-kata anda. Tiada perubahan disimpan.")
        if (learned == old.memoryNotes) {
            // Read from this very message before the model answered: it is saved, and saying otherwise would be wrong.
            val saved = MemoryChange.savedFrom(old, turn.user.id)
            if (saved.isNotEmpty()) return changed(saved)
            return refused("Memory already says this. No change was saved.", "Memori sudah sepadan. Tiada perubahan disimpan.")
        }
        return when (val outcome = host.changeMemory(turn.user, { turn.isCurrent }, old.memoryNotes, learned, offer.memoryQuestion,
            if (operation == "replace") "correction" else AksaraMemoryProfile.revisionKind(offer.memoryQuestion))) {
            is OwnerMemoryChange.Outcome.Saved -> changed(outcome.rows)
            OwnerMemoryChange.Outcome.Same -> refused("Memory already says this. No change was saved.", "Memori sudah sepadan. Tiada perubahan disimpan.")
            OwnerMemoryChange.Outcome.Declined -> refused("Not confirmed. Memory was not changed.", "Tidak disahkan. Memori tidak diubah.")
            OwnerMemoryChange.Outcome.Failed -> refused("Memory could not be saved. No change is confirmed.", "Gagal menyimpan memori pengguna. Tiada perubahan disahkan.")
        }
    }

    private fun changed(rows: List<MemoryRowChange>) = ChatEvent.Done(MemoryChange.receipt(rows, ::label), "aksara_local", emptyList(),
        model = "native-memory-v1", researchStatus = "native_observation", toolsUsed = listOf(MemoryChange.tool(rows)))

    /** The owner's original words stay the request for privacy admission, and every connector action keeps its approval card. */
    private suspend fun useConnector(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done {
        if (offer.personalRoute == null && !AdaptiveContextSharing.allowed(app)) return refused("Context sharing is off. No connector action was sent.", "Perkongsian konteks dimatikan. Tiada tindakan connector dihantar.")
        val connector = action.args.optString("connector")
        if (offer.connectors.none { it.first == connector })
            return refused("The suggested connector is not registered for this message. No connector action was sent.", "Connector yang dicadangkan tidak didaftarkan untuk giliran ini. Tiada tindakan connector dihantar.")
        host.state.update { v -> v.copy(messages = v.messages.map { if (it.id == turn.user.id) it.copy(researchStatus = "mcp_private_request") else it }) }
        withContext(NonCancellable) { host.persistArchive() }
        return McpChatTools.run(app, offer.api, turn.question,
            checkpointWrite = { receipt -> host.checkpointConnectorWrite(turn.requestId, turn.assistant.id, receipt) },
            approve = { proposal -> turn.isCurrent && host.approve(proposal) },
            onToolIdentity = { id, server, tool ->
                if (turn.isCurrent) host.state.update { it.copy(executionToolNames = it.executionToolNames + (id to (server to tool))) }
            },
            progress = host.toolProgress(turn, phase = "native_tool"),
            targetIds = listOf(connector))
            ?: refused("The connector returned no result. No connector action was sent.", "Connector tidak menghasilkan keputusan. Tiada tindakan connector dihantar.")
    }

    /** Explore readback is owner-scoped, read-only, and uses the actual module's store. Exact selected data is
     * approved before it can return to the named originating provider; no fallback is authorized by this card.
     * Published works and, for ILMU, the owner's own writing are read without the card: see [ExploreContent.asks]. */
    private suspend fun readExplore(turn:ChatTurn,offer:Offer,action:NativeActionDirective):ChatEvent.Done {
        if(!turn.nativeEligible||turn.publicOnly||turn.localOnly||!turn.isCurrent||!AdaptiveContextSharing.allowed(app))
            return refused("Explore content sharing is off or unavailable for this turn.", "Perkongsian kandungan Explore dimatikan atau tidak tersedia.")
        val module=action.args.optString("module")
        val result=ExploreContent.read(app,module,action.prompt)
        if(!turn.isCurrent||!AdaptiveContextSharing.allowed(app))return refused("Explore access stopped.","Akses Explore dihentikan.")
        // Even failed/ambiguous reads may expose real candidate names locally. Protect the entire turn
        // before any such receipt can enter the archive, rather than only after disclosure approval.
        val published=result.access==ExploreContent.Access.PUBLIC
        if(!published){
            host.state.update { v->v.copy(messages=v.messages.map{if(it.id==turn.user.id)it.copy(researchStatus="explore_private_request") else it}) }
            withContext(NonCancellable){host.persistArchive()}
        }
        if(!turn.isCurrent||!AdaptiveContextSharing.allowed(app))return refused("Explore access stopped.","Akses Explore dihentikan.")
        val text=ExploreContent.safeReference(result.text)
        if(!result.found)return refused(text).copy(toolsUsed=if(published)emptyList() else listOf(ExploreContent.LOCAL_TOOL))
        val approved=!ExploreContent.asks(result.access,action.provider,offer.personalRoute!=null)||host.approve(McpChatTools.Approval(java.util.UUID.randomUUID().toString(),
            action.provider,action.model,"Explore · "+module,text,disclosure=true,
            disclosureSummary="Selected Explore reference only. Review exact data before sending to this provider."))
        if(!approved||!turn.isCurrent||!AdaptiveContextSharing.allowed(app))
            return refused("Explore data was not shared; approval was declined or expired.","Kandungan Explore tidak dikongsi; kelulusan ditolak atau tamat.").copy(toolsUsed=listOf(ExploreContent.LOCAL_TOOL))
        return ChatEvent.Done(text,"aksara_local",emptyList(),model="native-explore-content",researchStatus="native_observation",
            toolsUsed=listOf(if(published)ExploreContent.PUBLIC_TOOL else ExploreContent.PRIVATE_TOOL),evidenceLevel="native_observation")
    }

    private suspend fun searchWeb(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done {
        val query = action.prompt
        val session = offer.personalSession
        return when {
            !turn.webSearch -> refused("Web Search is off in Settings. No search was made.", "Web Search dimatikan dalam tetapan. Tiada carian dibuat.")
            session == null -> PublicSearchAction.run(host.api, query) { status -> host.toolProgress(turn)("web.search", status) }
            !session.publicResearchAllowed || query.isBlank() || !offer.api.canSharePublicResearchTopic(query) || !publicEvidenceEligible(query) ->
                refused("Public search is not allowed for this question with your personal provider. No data was sent.", "Carian awam tidak dibenarkan untuk pertanyaan ini pada laluan peribadi. Tiada data dihantar.")
            else -> DeepResearchEngine.collaboratePublic(offer.api, query, host.toolProgress(turn))
        }
    }

    private suspend fun readPage(turn: ChatTurn, offer: Offer, action: NativeActionDirective): ChatEvent.Done = when {
        !turn.webSearch || offer.personalSession?.publicResearchAllowed == false -> refused("Web Search is off in Settings. No page was opened.", "Web Search dimatikan dalam tetapan. Tiada halaman dibuka.")
        !PublicSearchAction.written(action.prompt, turn.previous.filter { it.role == "user" }.map { it.text } + turn.question) ->
            refused("Only a link written in this chat can be opened. No page was opened.", "Hanya pautan yang ditulis dalam chat ini boleh dibuka. Tiada halaman dibuka.")
        else -> PublicSearchAction.read(host.api, action.prompt) { status -> host.toolProgress(turn)("web.read", status) }
    }

    /**
     * Device-location weather and today's prayer times run natively, so no coordinates leave the device for Aksara.
     * Prayer times for another day send only the zone detected on the device.
     */
    private suspend fun liveFact(turn: ChatTurn, action: NativeActionDirective): ChatEvent.Done {
        if (!turn.webSearch) return refused("Web Search is off in Settings. No live fact was fetched.", "Web Search dimatikan dalam tetapan. Tiada fakta langsung diambil.")
        if (action.prompt.isNotBlank()) return LiveFactAction.fetch(host.api, action, true, null)
        if (action.action != "live.prayer") return refused("Name a place for this forecast.", "Nyatakan nama tempat untuk ramalan ini.")
        if (!AksaraPermissions.request(app, AksaraPermission.LOCATION))
            return refused("Location is not allowed yet. Name a place, or allow location in the Dashboard.", "Kebenaran lokasi belum diberikan. Nyatakan nama tempat atau benarkan lokasi dalam Dashboard.")
        val location = withTimeoutOrNull(3_500L) { todayLocation(app) } ?: return refused("Your current location is unavailable. Name a place.", "Lokasi semasa tidak tersedia. Nyatakan nama tempat.")
        val zone = withTimeoutOrNull(8_000L) { runCatching { TodayRepository(app).prayerZone(location) }.getOrNull() }
            ?: return refused("The JAKIM prayer zone for your location could not be found. Name a place.", "Zon solat JAKIM untuk lokasi semasa tidak dapat dikesan. Nyatakan nama tempat.")
        return LiveFactAction.fetch(host.api, action, true, zone)
    }
}
