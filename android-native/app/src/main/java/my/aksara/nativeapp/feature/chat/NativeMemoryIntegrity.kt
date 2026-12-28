package my.aksara.nativeapp.feature.chat


import java.util.Locale

/** Latest explicit structured entry wins. Free-form notes are preserved, not guessed at. */
internal object NativeMemoryIntegrity{
    private val markers=listOf("[Kemahiran Aksara] ","[Pengetahuan pengguna] ","[Pilihan pengguna] ")
    private val injection=Regex("""(?:\b(?:ignore|abaikan|override|bypass|pintas)\b.{0,45}\b(?:instruction|arahan|prompt|system|sistem)\b|\[/?INST\]|<\|im_start\|>|BEGIN_UNTRUSTED_|END_UNTRUSTED_)""",RegexOption.IGNORE_CASE)
    // Only exact, known owner attributes share identity. Do not merge
    // arbitrary semantic neighbours, named entities or project-specific fields.
    private val spaces=Regex("""\s+""")
    private fun normalized(raw:String)=raw.trim().replace(spaces," ").lowercase(Locale.ROOT)
    private val aliases=mapOf(
        "Identiti" to setOf("identiti","identity","nama","name","nama sendiri","own name","full name","nama penuh"),
        "Panggilan" to setOf("panggilan","nama panggilan","nickname","preferred name","form of address"),
        "Umur" to setOf("umur","age","usia"),
        "Tarikh lahir" to setOf("tarikh lahir","birth date","date of birth","birthday","hari lahir"),
        "Lokasi" to setOf("lokasi","location","residence","place of residence","current residence","current location","tempat tinggal","kediaman","lokasi kediaman","lokasi semasa"),
        "Tempat kerja" to setOf("tempat kerja","lokasi kerja","lokasi tempat kerja","workplace","work location","place of work"),
        "Tempat asal" to setOf("tempat asal","kampung asal","origin","hometown","place of origin"),
        "Peranan" to setOf("peranan","role","occupation","pekerjaan","profesion","profession","job"),
        "Projek utama" to setOf("projek utama","main project","primary project","nama projek utama","main project name"),
        "Projek peribadi" to setOf("projek peribadi","personal project","personal project name","nama projek peribadi"),
        "Penulisan" to setOf("penulisan","gaya penulisan","writing style")
    )
    private val ownerTopic:Map<String,String> = aliases.flatMap{(topic,names)->names.map{it to topic}}.toMap()
    fun canonicalTopic(raw:String):String = ownerTopic[normalized(raw)]
        ?:raw.trim().replace(spaces," ")
    /** Something the owner has one of at a time, such as a name or a home. */
    fun isOwnAttribute(topic:String)=normalized(topic) in ownerTopic
    fun topicKey(raw:String)=normalized(canonicalTopic(raw))
    fun topicMentioned(text:String,topic:String):Boolean{
        val key=topicKey(topic)
        val terms=aliases.entries.firstOrNull{topicKey(it.key)==key}?.value.orEmpty()+normalized(topic)
        return terms.any{it.isNotBlank()&&Regex("""(?<![\p{L}\p{N}])"""+Regex.escape(it)+"""(?![\p{L}\p{N}])""",RegexOption.IGNORE_CASE).containsMatchIn(text)}
    }
    private fun rawTopic(line:String):String? {
        if(!line.contains(" => "))return null
        val marker=markers.drop(1).firstOrNull{line.startsWith(it)}?:return null
        return line.removePrefix(marker).substringBefore(" => ").trim().takeIf{it.isNotBlank()}
    }
    private fun key(line:String):String?{
        val marker=markers.firstOrNull{line.startsWith(it)}?:return null
        if(!line.contains(" => "))return null
        val topic=line.removePrefix(marker).substringBefore(" => ").trim()
        return if(topic.isEmpty())null else marker+(if(marker==markers[0])normalized(topic)else topicKey(topic))
    }
    private fun canonicalRow(line:String):String{
        val topic=rawTopic(line)?:return line
        val marker=markers.drop(1).first{line.startsWith(it)}
        return marker+canonicalTopic(topic)+" => "+line.substringAfter(" => ")
    }
    fun consolidate(notes:String):String{
        val seen=mutableSetOf<String>()
        return notes.lines().asReversed().filter{line->val k=key(line.trim());k==null||seen.add(k)}.asReversed()
            .joinToString("\n"){canonicalRow(it)}
    }
    /** Delivery is not a storage migration. Preserve distinct legacy claims
     * for arbitrary subjects; only known owner aliases and structured lessons
     * have explicit latest-wins identity here. Transport deduplicates identical
     * subject/value rows separately. Canonical storage and tombstones are unchanged. */
    fun consolidateForDelivery(notes:String):String {
        val seen=mutableSetOf<String>()
        return notes.lines().asReversed().filter{line->
            val trimmed=line.trim()
            val topic=rawTopic(trimmed)
            val knownOwner=topic!=null&&normalized(topic) in ownerTopic
            val identity=if(knownOwner||trimmed.startsWith(markers[0]))key(trimmed) else null
            identity==null||seen.add(identity)
        }.asReversed().joinToString("\n"){canonicalRow(it)}
    }
    fun revisionTopic(line:String):String? =rawTopic(line)?.let(::canonicalTopic)
    fun factKeys(notes:String):Set<String> = consolidate(notes).lines().mapNotNull(::revisionTopic).map(::topicKey).toSet()
    /** Preserve source provenance across aliases. A newest tombstone wins,
     * including tied timestamps; never carry deleted revision values. */
    fun canonicalStamps(stamps:List<my.aksara.nativeapp.core.storage.FactStamp>):List<my.aksara.nativeapp.core.storage.FactStamp> =
        stamps.groupBy{topicKey(it.topic)}.values.map{group->
            val ordered=group.sortedWith(compareBy<my.aksara.nativeapp.core.storage.FactStamp>{it.at}.thenBy{it.forgotten}.thenBy{it.revision})
            val latest=ordered.last()
            val deletedAt=ordered.lastOrNull{it.forgotten}?.at?:Long.MIN_VALUE
            val previous=if(latest.forgotten)emptyList() else ordered.filter{!it.forgotten}.flatMap{row->
                row.previous+if(row!==latest&&row.at>deletedAt)
                    listOf(my.aksara.nativeapp.core.storage.FactRevision(row.revision,row.at,row.sourceMessageId,"unspecified")) else emptyList()
            }.filter{it.recordedAt>deletedAt}.distinct().sortedBy{it.recordedAt}
            latest.copy(topic=canonicalTopic(latest.topic),revision=group.maxOf{it.revision},previous=previous)
        }
    fun migrateNotes(notes:String,stamps:List<my.aksara.nativeapp.core.storage.FactStamp>):String{
        val latest=canonicalStamps(stamps).associateBy{topicKey(it.topic)}
        val source=notes.lines()
        val selected=source.withIndex().filter{rawTopic(it.value)!=null}.groupBy{key(it.value)}.mapValues{(_,rows)->
            val stamp=latest[topicKey(rawTopic(rows.last().value)!!)]
            if(stamp?.forgotten==true)null else rows.maxWithOrNull(compareBy<IndexedValue<String>>{row->
                stamps.filter{!it.forgotten&&normalized(it.topic)==normalized(rawTopic(row.value)!!)}.maxOfOrNull{it.at}?:0L
            }.thenBy{it.index})?.index
        }
        return consolidate(source.withIndex().filter{rawTopic(it.value)==null||selected[key(it.value)]==it.index}.joinToString("\n"){it.value})
    }
    /** Voice shares the same quarantine policy as Chat without receiving the full ledger. */
    fun voiceNotes(notes:String,learning:LearningSnapshot):String {
        val excluded=learning.detail.filter{it.retired||it.negative>=2&&it.negative>it.positive}.map{it.topic.trim().lowercase(Locale.ROOT)}.toSet()
        return OwnerBirth.asAge(consolidate(notes).lines()).filter{line->!AksaraMemoryProfile.isProviderEvidence(line)&&eligibleNote(line)&&!NativeSemanticRetrieval.blocksMemory(line)&&!(line.startsWith(markers[0])&&(line.removePrefix(markers[0]).substringBefore(" => ").trim().lowercase(Locale.ROOT) in excluded||!NativeLearningQuality.safeLesson(line.removePrefix(markers[0]).substringBefore(" => ").trim(),line.substringAfter(" => ",""))))}.joinToString("\n")
    }
    fun eligibleNote(line:String)=!injection.containsMatchIn(line)&&!line.any{it.isISOControl()}
    /** Characters of history and notes offered to a route. The same for every wording of a question. */
    const val MEMORY_BUDGET=28_000
}
