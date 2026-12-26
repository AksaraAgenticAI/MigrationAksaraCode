package my.aksara.nativeapp.feature.chat

import kotlin.random.Random
import my.aksara.nativeapp.core.storage.FactRevision
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupersededFactsTest {
    /** The rule itself, written the slow way: every fact is compared with every row. */
    private fun everyFactWithEveryRow(rows:List<Message>,stamps:List<FactStamp>):List<Message> {
        val rules=stamps.filter{it.topic.isNotBlank()&&it.at>0}.map{stamp->
            stamp to Regex("(?<![\\p{L}\\p{N}])"+Regex.escape(stamp.topic)+"(?![\\p{L}\\p{N}])",RegexOption.IGNORE_CASE)
        }
        fun match(row:Message,stamp:FactStamp,pattern:Regex)=
            stamp.previous.any{it.sourceMessageId.isNotBlank()&&it.sourceMessageId==row.id}||pattern.containsMatchIn(row.text)||
                row.role=="user"&&NativeMemoryIntegrity.topicKey(stamp.topic) in AksaraMemoryProfile.factTopics(row.text).map(NativeMemoryIntegrity::topicKey)
        val matching=rows.filter{row->rules.any{(stamp,pattern)->stamp.at>row.at&&match(row,stamp,pattern)}}.map{it.id}.toSet()
        val paired=rows.zipWithNext().filter{(user,answer)->
            user.role=="user"&&answer.role=="assistant"&&rules.any{(stamp,pattern)->
                stamp.at>user.at&&(match(user,stamp,pattern)||pattern.containsMatchIn(answer.text))
            }
        }.flatMap{listOf(it.first.id,it.second.id)}.toSet()
        return rows.filterNot{it.id in matching||it.id in paired}
    }

    @Test fun keepsExactlyTheRowsThatTheRuleKeeps() {
        val topics=listOf("Lokasi","Umur","kucing","Minat: laksa","C++","C","nama projek","projek","café","CAFÉ","ﬁle","x²","-- ","?!",
            "kucing-2","🙂","rumah🙂baru","Straße","İpoh","名前","Pekerjaan","Tempat kerja","a.b","", "  ")
        val texts=listOf("Aku tinggal di Ipoh.","umur aku 30 tahun","kucing aku comel","KUCING2 bukan kucing","aku suka laksa",
            "Minat: Laksa ialah topik","guna C++ sahaja","bahasa C, bukan D","NAMA PROJEK aku Aksara","jumpa di Café esok","cafe biasa",
            "file biasa","ﬁle pelik","x² dan x2","tanda -- di sini","apa?!","rumah🙂baru dibeli","🙂","STRASSE 5","straße lama","ipoh",
            "名前 saya","kucing_kecil","kucing-2 lari","a.b dan axb","aku bekerja sebagai guru","Lokasi kedai","lokasi\nbaru","x\u0301 kucing\u0301","KUCING","","laksa² sedap")
        repeat(3_000){seed->
            val random=Random(seed)
            val rows=List(random.nextInt(1,9)){Message("m$it",if(random.nextInt(5)==0)"user" else if(it%2==0)"user" else "assistant",
                List(random.nextInt(1,4)){texts.random(random)}.joinToString(" "),at=random.nextLong(1,12))}
            val stamps=List(random.nextInt(0,7)){FactStamp(topics.random(random),it+1,random.nextLong(0,14),sourceMessageId="",
                previous=if(random.nextInt(3)==0)listOf(FactRevision(1,1,listOf("","m1","m2","m9").random(random),"")) else emptyList())}
            assertEquals("seed $seed",everyFactWithEveryRow(rows,stamps),ContextPolicy.withoutSupersededPairs(rows,stamps))
        }
    }

    @Test fun aLongArchiveIsReadOnceNotOncePerFact() {
        val rows=(0 until 2_000).flatMap{listOf(Message("u$it","user","cerita biasa nombor $it tentang cuaca",at=it*2L+1),
            Message("a$it","assistant","jawapan panjang tentang cuaca hari itu ".repeat(20),at=it*2L+2))}
        val stamps=(0 until 300).map{FactStamp("perkara lama $it",1,1_000_000L)}
        val started=System.nanoTime()
        assertEquals(rows,ContextPolicy.withoutSupersededPairs(rows,stamps))
        // Comparing every fact took more than ten seconds here; reading once takes a fraction of one.
        assertTrue((System.nanoTime()-started)/1_000_000<4_000)
    }
}
