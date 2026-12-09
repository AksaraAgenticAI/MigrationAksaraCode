package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class MessageRemovalTest {
    private fun row(id:String,role:String="user")=Message(id,role,id)
    @Test fun deletingFirstPreservesFollowingSessionBoundary(){
        val archive=listOf(row("a"),row("b"),row("c","assistant"),row("d"))
        val plan=planMessageRemoval(archive,listOf("a","b","d"),"b")!!
        assertEquals(listOf("a","c","d"),plan.starts)
        assertEquals(listOf(listOf("a"),listOf("c"),listOf("d")),groupSessions(plan.archive,plan.starts).map{it.messages.map{m->m.id}})
    }
    @Test fun deletingMiddleDoesNotDeletePartner(){
        val archive=listOf(row("a"),row("b","assistant"),row("c"))
        val plan=planMessageRemoval(archive,listOf("a"),"b")!!
        assertEquals(listOf("a","c"),plan.archive.map{it.id})
        assertEquals(setOf("b"),plan.removedIds)
    }
    @Test fun deletingSingletonAndUnknown(){
        val archive=listOf(row("a"),row("b"))
        assertEquals(listOf("b"),planMessageRemoval(archive,listOf("a","b"),"a")!!.starts)
        assertNull(planMessageRemoval(archive,listOf("a","b"),"absent"))
    }
}
