package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.*
import java.util.Locale

/** Learning records describe observed events, never invented accuracy.
 * Drafts remain quarantined; approval and feedback are explicit local commands. */
internal object AksaraContinuousLearning {
    private const val marker="[Kemahiran Aksara] "
    private const val staleMs=90L*24*60*60*1000
    private fun key(s:String)=s.trim().lowercase(Locale.ROOT)
    private fun allNoteSkills(notes:String):List<Pair<String,String>> = notes.lineSequence()
        .filter{it.startsWith(marker)}.map{it.removePrefix(marker)}
        .mapNotNull{val t=it.substringBefore(" => ").trim();val l=it.substringAfter(" => ","").trim()
            if(t.length in 2..80&&l.length in 3..500)t to l else null}
        .distinctBy{key(it.first)}.toList()
    private fun notesSkills(notes:String)=allNoteSkills(notes)
    fun canRepresentNotes(notes:String):Boolean {
        val normalized=NativeMemoryIntegrity.consolidate(notes)
        return allNoteSkills(normalized).size==normalized.lines().count{it.startsWith(marker)}
    }

    /** Stamp owner fact edits, including profile capture, before ledger sync. */
    fun stampFactChanges(previous: SavedConversationContext, notes: String,
                         now: Long = System.currentTimeMillis(), sourceMessageId:String="", changeKind:String="unspecified"): SavedConversationContext {
        fun facts(text: String) = NativeMemoryIntegrity.consolidate(text).lines()
            .mapNotNull { line -> NativeMemoryIntegrity.revisionTopic(line)?.let{NativeMemoryIntegrity.topicKey(it) to line} }.toMap()
        val before = facts(previous.memoryNotes)
        val after = facts(notes)
        val stamps = NativeMemoryIntegrity.canonicalStamps(previous.learning.factStamps).toMutableList()
        after.forEach { (topic, line) ->
            if (before[topic] != line) {
                val prior = stamps.lastOrNull { NativeMemoryIntegrity.topicKey(it.topic) == topic }
                stamps.removeAll { NativeMemoryIntegrity.topicKey(it.topic) == topic }
                val history=if(prior==null||prior.forgotten||before[topic]==null)emptyList() else
                    prior.previous+FactRevision(prior.revision,prior.at,prior.sourceMessageId,
                        changeKind.takeIf{it in setOf("correction","reported_change")} ?:"unspecified")
                stamps += FactStamp(NativeMemoryIntegrity.revisionTopic(line)!!,
                    (prior?.revision ?: 0) + 1, now, sourceMessageId=sourceMessageId,previous=history)
            }
        }
        before.forEach { (topic, line) ->
            if (topic !in after) {
                val prior = stamps.lastOrNull { NativeMemoryIntegrity.topicKey(it.topic) == topic }
                stamps.removeAll { NativeMemoryIntegrity.topicKey(it.topic) == topic }
                stamps += FactStamp(NativeMemoryIntegrity.revisionTopic(line)!!,
                    (prior?.revision ?: 0) + 1, now, forgotten = true)
            }
        }
        // Pure additions cannot supersede an earlier statement. Preserve existing
        // summaries and approved maintenance work when only new entries are appended.
        // Replacements/deletions still invalidate potentially stale derivatives.
        val oldRows=NativeMemoryIntegrity.consolidate(previous.memoryNotes).lines().filter{it.isNotBlank()}.toSet()
        val newRows=NativeMemoryIntegrity.consolidate(notes).lines().filter{it.isNotBlank()}.toSet()
        val changed = !newRows.containsAll(oldRows)
        return previous.copy(memoryNotes = notes,
            summary = if (changed) "" else previous.summary,
            summarizedThrough = if (changed) 0 else previous.summarizedThrough,
            thoughtLedger = if (changed) emptyList() else previous.thoughtLedger,
            adaptiveDrafts = if (changed) emptyList() else previous.adaptiveDrafts,
            lastReflection = if (changed) "" else previous.lastReflection,
            learning = previous.learning.copy(factStamps = stamps))
    }

    /** Notes what a background reading did. Readings close together are one dream. */
    fun dreamed(before:SavedConversationContext,after:SavedConversationContext,now:Long=System.currentTimeMillis()):SavedConversationContext {
        fun waiting(s:SavedConversationContext)=(s.learning.pendingMemorySources+s.learning.pendingDreamingAnswers).toSet()
        fun rows(s:SavedConversationContext)=s.memoryNotes.lines().filter{it.isNotBlank()}.toSet()
        val read=(waiting(before)-waiting(after)).size
        val added=rows(after)-rows(before)
        val known=NativeMemoryIntegrity.factKeys(before.memoryNotes)
        // A disputed mark rewrites an old answer; that is neither new nor a change of what it says.
        val old=before.memoryNotes.lineSequence().mapNotNull(DreamingKnowledge::decode).mapTo(mutableSetOf()){it.text to it.source}
        val changed=added.filter{line->NativeMemoryIntegrity.revisionTopic(line)?.let{NativeMemoryIntegrity.topicKey(it) in known}==true}
        val learned=added.filter{line->DreamingKnowledge.decode(line)?.let{(it.text to it.source) !in old}
            ?:(NativeMemoryIntegrity.revisionTopic(line)?.let{NativeMemoryIntegrity.topicKey(it) !in known}!=false)}
        if(read==0&&learned.isEmpty()&&changed.isEmpty())return after
        val last=after.learning.dreams.lastOrNull()?.takeIf{now-it.at in 0..ONE_DREAM_MS}
        val entries=MemoryBook.entries(after.memoryNotes,after.learning.factStamps).associateBy{it.line}
        fun refs(earlier:List<String>?,lines:List<String>):List<String> {
            val now=lines.mapNotNull{entries[it]?.let(MemoryBook::ref)}
            // The same note written twice in one dream counts as it was left.
            val again=now.map{it.substringBefore('@')}.toSet()
            return earlier.orEmpty().filterNot{it.substringBefore('@') in again}+now
        }
        val new=refs(last?.added,learned+changed.filter{line->entries[line]?.let(MemoryBook::ref)?.substringBefore('@') in last?.added.orEmpty().map{it.substringBefore('@')}}).distinct().takeLast(LearningLedger.MAX_REFS)
        val record=DreamRecord(now,read+(last?.read?:0),learned.size+(last?.learned?:0),changed.size+(last?.changed?:0),
            new,refs(last?.revised,changed).distinct().filterNot{it in new}.takeLast(LearningLedger.MAX_REFS))
        val dreams=((if(last==null)after.learning.dreams else after.learning.dreams.dropLast(1))+record).takeLast(LearningLedger.MAX_DREAMS)
        return after.copy(learning=after.learning.copy(dreams=dreams))
    }
    private const val ONE_DREAM_MS=30L*60*1000

    /** Restore persisted data; only a legacy record or an explicit notes edit
     * may import skills from the editable projection. */
    fun restore(saved:SavedConversationContext):SavedConversationContext {
        val migratedNotes=NativeMemoryIntegrity.migrateNotes(
            AksaraMemoryProfile.withoutLegacyProviderCopies(saved.memoryNotes),saved.learning.factStamps)
        val migratedStamps=NativeMemoryIntegrity.canonicalStamps(saved.learning.factStamps)
        val changed=migratedNotes!=saved.memoryNotes||migratedStamps!=saved.learning.factStamps
        val s=saved.copy(memoryNotes=migratedNotes,learning=saved.learning.copy(factStamps=migratedStamps),
            summary=if(changed)"" else saved.summary,summarizedThrough=if(changed)0 else saved.summarizedThrough,
            thoughtLedger=if(changed)emptyList() else saved.thoughtLedger,
            adaptiveDrafts=if(changed)emptyList() else saved.adaptiveDrafts,
            lastReflection=if(changed)"" else saved.lastReflection)
        if(s.skillLedgerRevision==0)return sync(s)
        require(s.skillLedgerRevision==1)
        val canonical=s.learning.skills.map{key(it.topic) to it.lesson}.toMap()
        val projection=allNoteSkills(NativeMemoryIntegrity.consolidate(s.memoryNotes)).map{key(it.first) to it.second}.toMap()
        if(canonical==projection)return s
        val nonSkills=s.memoryNotes.lines().filter{allNoteSkills(it).isEmpty()}
        val notes=(nonSkills+ s.learning.skills.map{"$marker${it.topic} => ${it.lesson}"}).joinToString("\n")
        return s.copy(memoryNotes=notes)
    }
    private fun event(l:LearningLedger,kind:String):LearningLedger =
        l.copy(events=(l.events+kind.take(180)).takeLast(60))
    fun sync(s:SavedConversationContext,origin:String="owner",now:Long=System.currentTimeMillis()):SavedConversationContext{
        if(!s.memoryEnabled)return s
        var changes=0
        var created=0
        val old=s.learning.skills.associateBy{key(it.topic)}
        val skills=notesSkills(NativeMemoryIntegrity.consolidate(s.memoryNotes)).map{(topic,lesson)->
            val prior=old[key(topic)]
            when{
                prior==null->{created++;SkillRecord(topic,lesson,updatedAt=now,origin=origin)}
                prior.lesson==lesson->prior
                else->{changes++;prior.copy(topic=topic,lesson=lesson,revision=prior.revision+1,
                    uses=0,positive=0,negative=0,updatedAt=now,previous=(prior.previous+prior.lesson).takeLast(3),origin=origin)}
            }
        }
        val factKeys=NativeMemoryIntegrity.factKeys(s.memoryNotes)
        var l=s.learning.copy(skills=skills,evolutions=s.learning.evolutions+changes,
            factStamps=NativeMemoryIntegrity.canonicalStamps(s.learning.factStamps).filter{it.forgotten||NativeMemoryIntegrity.topicKey(it.topic) in factKeys})
        if(created>0)l=event(l,"skill-created: $created · $origin")
        if(changes>0)l=event(l,"skill-evolved: $changes · $origin")
        if(skills.size<old.size)l=event(l,"skill-removed: "+(old.size-skills.size))
        val notes=NativeMemoryIntegrity.consolidate(s.memoryNotes)
        // Preserve legacy unrepresentable rows verbatim. Never mark a partial projection as
        // canonical until all structured skill rows are representable.
        return s.copy(memoryNotes=notes,learning=l,skillLedgerRevision=if(canRepresentNotes(notes))1 else 0)
    }
    fun snapshot(s:SavedConversationContext,now:Long=System.currentTimeMillis()):LearningSnapshot{
        if(!s.memoryEnabled)return LearningSnapshot()
        val l=s.learning
        return LearningSnapshot(l.skills.count{!it.retired},s.adaptiveDrafts.size,l.reviews,l.failures,l.attempts,l.proposals,
            l.evolutions,l.rollbacks,l.skills.sumOf{it.uses},l.skills.sumOf{it.positive},l.skills.sumOf{it.negative},
            l.skills.count{it.updatedAt>0&&now-it.updatedAt>staleMs},s.memoryNotes.length,l.events.takeLast(8).reversed(),
            l.skills.map{SkillMetric(it.topic,it.revision,it.uses,it.positive,it.negative,it.updatedAt>0&&now-it.updatedAt>staleMs,it.retired)},
            l.samples.filter{it.at in (now-86_400_000L)..now},l.skillChecks,l.skillPasses,if(l.reviewDay==now/86_400_000L)l.dailyReviews else 0, evidenceLinks=l.evidenceLinks.takeLast(48), factStamps=l.factStamps,
            pendingSources=l.pendingMemorySources.size+l.pendingDreamingAnswers.size,dreams=l.dreams,pendingMemory=l.pendingMemorySources)
    }
    fun canReview(s:SavedConversationContext,now:Long=System.currentTimeMillis()):Boolean =
        s.memoryEnabled && s.adaptiveDrafts.size<12 && (s.learning.lastAttemptAt==0L||now-s.learning.lastAttemptAt>=60_000L) &&
            (s.learning.reviewDay!=now/86_400_000L||s.learning.dailyReviews<12)
    fun attempted(s:SavedConversationContext,now:Long=System.currentTimeMillis()):SavedConversationContext =
        if(!s.memoryEnabled)s else s.copy(learning=event(s.learning.copy(attempts=s.learning.attempts+1,lastAttemptAt=now,reviewDay=now/86_400_000L,dailyReviews=if(s.learning.reviewDay==now/86_400_000L)s.learning.dailyReviews+1 else 1),"model-review-attempt"))
    /** Count only complete, current lessons delivered to a successful inference.
     * Neither a local turn nor plan access authorizes a provider review. */
    fun recordUsage(s: SavedConversationContext, delivered: String): SavedConversationContext {
        if (!s.memoryEnabled || delivered.isBlank()) return s
        val used = notesSkills(delivered).associate { key(it.first) to it.second }
        if (used.isEmpty()) return s
        val skills = s.learning.skills.map {
            if (!it.retired && used[key(it.topic)] == it.lesson) it.copy(uses = it.uses + 1) else it
        }
        return if (skills == s.learning.skills) s else s.copy(learning = s.learning.copy(skills = skills))
    }

    fun reviewed(s:SavedConversationContext,usedNotes:String,proposal:Boolean,hasIssue:Boolean,latencyMs:Long=0,contextChars:Int=0,reviewedByModel:Boolean=false,sources:List<Pair<String,String>> = emptyList(),evidenceLevel:String="no_external_evidence"):SavedConversationContext{
        if(!s.memoryEnabled)return s
        val l=recordUsage(s,usedNotes).learning
        val delivered=l.skills.zip(s.learning.skills).count { (after,before) -> after.uses != before.uses }
        val at=System.currentTimeMillis()
        val sample=LearningSample(at,latencyMs.coerceIn(0,180000),delivered.coerceAtMost(2),contextChars.coerceIn(0,28000),hasIssue,reviewed=reviewedByModel)
        val safeSources=if(evidenceLevel in setOf("page_text","search_excerpt","grounded_search"))sources.take(6).mapNotNull{(title,url)->
            runCatching{java.net.URI(url)}.getOrNull()?.takeIf{it.scheme=="https"&&it.host!=null&&it.userInfo==null&&it.query==null&&it.fragment==null}?.let{EvidenceLink(at,title.take(120),url.take(1800),evidenceLevel,at.toString())}
        }else emptyList()
        return s.copy(learning=event(l.copy(evidenceLinks=(l.evidenceLinks+safeSources).takeLast(48),samples=(l.samples+sample).takeLast(96),reviews=l.reviews+1,proposals=l.proposals+if(proposal)1 else 0),
            if(hasIssue)"reflection: evidence gap" else "reflection: response complete"))
    }
    fun failed(s:SavedConversationContext,kind:String):SavedConversationContext =
        if(!s.memoryEnabled)s else s.copy(learning=event(s.learning.copy(failures=s.learning.failures+1,samples=(s.learning.samples+LearningSample(System.currentTimeMillis(),0,0,0,false,failed=true)).takeLast(96)),"request-failed: $kind"))
    fun localChecks():List<Pair<String,Boolean>>{
        val testNotes="$marker debugging => uji secara terasing"
        val baseline=sync(SavedConversationContext(memoryNotes=testNotes),now=1L)
        val rejected=baseline.copy(learning=baseline.learning.copy(skills=baseline.learning.skills.map{it.copy(negative=2)}))
        return listOf(
            "Retrieval sinonim" to ContextPolicy.selectMemory(testNotes,"ralat",baseline.learning).contains("uji secara terasing"),
            "Tolak konteks tidak relevan" to ContextPolicy.selectMemory(testNotes,"cuaca",baseline.learning).isBlank(),
            "Kemahiran negatif dikuarantin" to ContextPolicy.selectMemory(testNotes,"debugging",rejected.learning).isBlank(),
            "Opt-out tidak merekod kegagalan" to (failed(SavedConversationContext(memoryEnabled=false),"test").learning.failures==0)
        )
    }
    fun command(q:String,state:SavedConversationContext):AksaraReflection.Command?{
        val text=q.trim()
        NativeLearningQuality.preference(text,state)?.let{return it}
        NativeLearningQuality.evaluate(text,state)?.let{return it}
        val name=key(text)
        if(name=="kurikulum pembelajaran"){
            if(!state.memoryEnabled)return AksaraReflection.Command("Memori OFF.")
            val rows=state.learning.skills.filter{!it.retired}.sortedWith(compareByDescending<SkillRecord>{it.negative>it.positive}.thenBy{it.uses}.thenBy{it.updatedAt}).take(8)
            return AksaraReflection.Command(if(rows.isEmpty())"Belum ada kemahiran untuk kurikulum." else rows.mapIndexed{i,s->"${i+1}. "+s.topic+" · "+when{ s.negative>s.positive->"semak pembetulan";s.uses==0->"uji kontrak awal";s.positive==0->"dapatkan maklum balas";else->"nilai pemindahan kemahiran"}}.joinToString("\n")+"\nSusunan berdasarkan penggunaan dan maklum balas, bukan kebolehan model yang disahkan.")
        }
        if(name=="masa fakta"){
            if(!state.memoryEnabled)return AksaraReflection.Command("Memori OFF.")
            val rows=state.learning.factStamps.filterNot{it.forgotten}.sortedByDescending{it.at}.take(12)
            val formatter=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.ROOT).apply{timeZone=java.util.TimeZone.getTimeZone("Asia/Kuala_Lumpur")}
            return AksaraReflection.Command(if(rows.isEmpty())"Belum ada cap masa fakta eksplisit." else rows.joinToString("\n"){it.topic+" · revisi "+it.revision+" · "+formatter.format(java.util.Date(it.at))}+"\nMasa kemas kini pengguna, bukan tarikh fakta itu benar.")
        }
        if(name=="graf bukti"){
            if(!state.memoryEnabled)return AksaraReflection.Command("Memori OFF.")
            val rows=state.learning.evidenceLinks.groupBy{it.batch}.values.toList().takeLast(6)
            return AksaraReflection.Command(if(rows.isEmpty())"Belum ada hubungan sumber daripada penyelidikan yang dilaporkan." else rows.joinToString("\n\n"){batch->"Sumber dalam satu respons · "+batch.first().level+"\n"+batch.joinToString("\n"){it.title+" — "+it.url}}+"\nHubungan ialah sumber yang dilaporkan bersama, bukan dakwaan fakta disahkan.")
        }
        if(name=="padam graf bukti"){
            if(!state.memoryEnabled)return AksaraReflection.Command("Memori OFF.")
            return AksaraReflection.Command("Graf sumber dikosongkan.",state.copy(learning=state.learning.copy(evidenceLinks=emptyList())))
        }
        if(name in setOf("semantik on","semantik off")){
            if(!state.memoryEnabled)return AksaraReflection.Command("Memori OFF.")
            val enabled=name=="semantik on"
            return AksaraReflection.Command(if(enabled)"Semantik aktif: soalan bukan sensitif dan topik kemahiran yang diluluskan boleh dihantar ke Gemini Embedding, tanpa nota penuh atau sejarah." else "Semantik awan dimatikan.",state.copy(learning=state.learning.copy(semanticEnabled=enabled)))
        }
        val modes=listOf("maklum balas baik:","maklum balas buruk:","undur kemahiran:","ingat fakta:","lupakan fakta:","nyahaktif kemahiran:","aktifkan kemahiran:")
        val mode=modes.firstOrNull{name.startsWith(it)}
        if(mode==null&&name !in setOf("analitik pembelajaran","replay pengalaman","konsolidasi memori","peta pengetahuan","fakta tersimpan","uji pembelajaran"))return null
        if(!state.memoryEnabled)return AksaraReflection.Command("Memori dimatikan.")
        val s=sync(state)
        val l=s.learning
        if(name=="analitik pembelajaran")return AksaraReflection.Command("Refleksi: ${l.reviews}; cubaan model: ${l.attempts}; draf dijana: ${l.proposals}; kegagalan: ${l.failures}; versi baharu: ${l.evolutions}. Ini ukuran aktiviti, bukan skor IQ.")
        if(name=="replay pengalaman")return AksaraReflection.Command(l.events.takeLast(20).joinToString("\n").ifBlank{"Belum ada rekod pengalaman."})
        val factMarker="[Pengetahuan pengguna] "
        if(name=="fakta tersimpan")return AksaraReflection.Command(s.memoryNotes.lines().filter{it.startsWith(factMarker)}.joinToString("\n").ifBlank{"Tiada fakta pengguna."})
        if(mode=="ingat fakta:"||mode=="lupakan fakta:"){
            val body=text.substringAfter(':').trim()
            val topic=body.substringBefore("=>").trim()
            val value=body.substringAfter("=>","").trim()
            if(topic.length !in 2..80||topic.any{it.isISOControl()})return AksaraReflection.Command("Topik tidak sah.")
            val lines=s.memoryNotes.lines().filterNot{it.startsWith(factMarker)&&NativeMemoryIntegrity.topicKey(it.removePrefix(factMarker).substringBefore(" => "))==NativeMemoryIntegrity.topicKey(topic)}
            val next=if(mode=="lupakan fakta:")lines.joinToString("\n") else{
                if(value.length !in 3..300||value.any{it.isISOControl()}||value.contains("=>")||!NativeMemoryIntegrity.eligibleNote("$topic $value")||NativeSemanticRetrieval.blocksMemory("$topic $value"))return AksaraReflection.Command("Format: ingat fakta: topik => maklumat. Jangan simpan rahsia.")
                (lines.filter{it.isNotBlank()}+("$factMarker$topic => $value")).joinToString("\n")
            }
            val previous=l.factStamps.firstOrNull{NativeMemoryIntegrity.topicKey(it.topic)==NativeMemoryIntegrity.topicKey(topic)}
            val stamps=l.factStamps.filterNot{NativeMemoryIntegrity.topicKey(it.topic)==NativeMemoryIntegrity.topicKey(topic)}
            val updated=(stamps+FactStamp(NativeMemoryIntegrity.canonicalTopic(topic),(previous?.revision?:0)+1,
                System.currentTimeMillis(),mode=="lupakan fakta:"))
            return AksaraReflection.Command(if(mode=="lupakan fakta:")"Fakta pengguna dibuang. Topik lama disekat daripada konteks semantik semasa." else "Fakta pengguna disimpan sebagai revisi terbaru, bukan bukti disahkan.",
                s.copy(memoryNotes=NativeMemoryIntegrity.consolidate(next),summary="",summarizedThrough=0,thoughtLedger=emptyList(),
                    adaptiveDrafts=emptyList(),lastReflection="",
                    learning=event(l.copy(factStamps=updated),"user-knowledge-updated")))
        }
        if(name=="peta pengetahuan"){
            val nodes=MaturityKnowledgeGraph.nodes(s.memoryNotes,snapshot(s).detail)
            val edges=MaturityKnowledgeGraph.edges(nodes)
            return AksaraReflection.Command("Hubungan konsep berdasarkan istilah dan sinonim setempat, bukan fakta yang disahkan:\n"+edges.joinToString("\n"){edge->edge.first.topic+" ("+edge.first.kind+") ↔ "+edge.second.topic+" ("+edge.second.kind+") · "+edge.overlap+" istilah berkaitan"}.ifBlank{"Tiada hubungan dikesan."})
        }
        if(name=="uji pembelajaran"){
            val checks=localChecks()
            return AksaraReflection.Command(checks.joinToString("\n"){(label,ok)->(if(ok)"LULUS · " else "GAGAL · ")+label}+"\nUjian deterministik tempatan, bukan benchmark kualiti model.")
        }
        if(name=="konsolidasi memori"){
            val notes=NativeMemoryIntegrity.consolidate(s.memoryNotes)
            return AksaraReflection.Command("Entri kemahiran, fakta dan pilihan bertindih dikonsolidasikan; nilai terakhir menang. Nota lain dikekalkan.",sync(s.copy(memoryNotes=notes)))
        }
        val topic=text.substringAfter(':').trim()
        val skill=l.skills.firstOrNull{key(it.topic)==key(topic)}?:return AksaraReflection.Command("Topik kemahiran tidak ditemui.")
        if(mode in setOf("nyahaktif kemahiran:","aktifkan kemahiran:")){
            val retire=mode=="nyahaktif kemahiran:"
            if(!retire&&(!NativeLearningQuality.safeLesson(skill.topic,skill.lesson)||skill.negative>=2&&skill.negative>skill.positive))return AksaraReflection.Command("Kemahiran masih gagal penapis keselamatan atau maklum balas; betulkan dahulu.")
            return AksaraReflection.Command(if(retire)"Kemahiran dinyahaktifkan; sejarah versi dikekalkan." else "Kemahiran diaktifkan semula.",s.copy(learning=event(l.copy(skills=l.skills.map{if(key(it.topic)==key(topic))it.copy(retired=retire)else it}),if(retire)"skill-retired" else "skill-reactivated")))
        }
        if(mode=="undur kemahiran:"){
            val previous=skill.previous.lastOrNull()?:return AksaraReflection.Command("Tiada versi lama.")
            val notes=AksaraAdaptiveLearning.command("belajar: ${skill.topic} => $previous",true,s.memoryNotes)?.notes
                ?:return AksaraReflection.Command("Gagal mengundur kemahiran.")
            val next=sync(s.copy(memoryNotes=notes),"rollback")
            val nextLedger=next.learning.copy(rollbacks=l.rollbacks+1)
            return AksaraReflection.Command("Versi lama dipulihkan sebagai revisi baharu.",next.copy(learning=event(nextLedger,"skill-rollback")))
        }
        val good=mode=="maklum balas baik:"
        val next=l.skills.map{if(key(it.topic)==key(topic))it.copy(positive=it.positive+if(good)1 else 0,negative=it.negative+if(good)0 else 1)else it}
        return AksaraReflection.Command("Maklum balas direkodkan untuk versi semasa.",s.copy(learning=event(l.copy(skills=next),if(good)"feedback-positive" else "feedback-negative")))
    }
}
data class SkillMetric(val topic:String,val revision:Int,val uses:Int,val positive:Int,val negative:Int,val stale:Boolean,val retired:Boolean=false)
data class LearningSnapshot(
    val skills:Int=0,val drafts:Int=0,val reviews:Int=0,val failures:Int=0,val attempts:Int=0,val proposals:Int=0,
    val evolutions:Int=0,val rollbacks:Int=0,val uses:Int=0,val positive:Int=0,val negative:Int=0,
    val stale:Int=0,val memoryChars:Int=0,val events:List<String> = emptyList(),val detail:List<SkillMetric> = emptyList(),
    val samples:List<LearningSample> = emptyList(),val skillChecks:Int=0,val skillPasses:Int=0,val dailyReviews:Int=0,
    val evidenceLinks:List<EvidenceLink> = emptyList(),val factStamps:List<FactStamp> = emptyList(),val pendingSources:Int=0,
    val dreams:List<DreamRecord> = emptyList(),
    /** Messages that nothing has been read from yet. */
    val pendingMemory:List<String> = emptyList()
)
