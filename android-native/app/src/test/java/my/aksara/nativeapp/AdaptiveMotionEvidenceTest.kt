package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random
import kotlin.math.*

class AdaptiveMotionEvidenceTest {
    @Test fun previousProviderDoesNotBecomeLiveRoute() {
        assertNull(AdaptiveMotionEvidence.confirmedProvider(ChatState(busy=true,lastProvider="gemini")))
        assertEquals("gemini",AdaptiveMotionEvidence.confirmedProvider(ChatState(lastProvider="gemini")))
        assertNull(AdaptiveMotionEvidence.confirmedProvider(ChatState(lastProvider="aksara_local")))
    }
    @Test fun refreshAndProcessingReflectActualState() {
        assertEquals("Checking providers",AdaptiveMotionEvidence.activity(ChatState(providerRefreshing=true)))
        assertEquals("Menjana respons",AdaptiveMotionEvidence.activity(ChatState(busy=true,responsePhase="streaming")))
        assertEquals("Routing Mode · Auto",AdaptiveMotionEvidence.activity(ChatState()))
    }
    @Test fun excursionSelectsOnlyOnlineAndAllowsMultipleNodes() {
        // Only providers in the current native registry may be treated as live.
        // Unknown/retired IDs remain ignored even when a stale status map says Online.
        val statuses = mapOf("gemini" to "Ready", "groq" to "Online",
            "workers_ai" to "Online", "openrouter" to "Online", "sealion" to "Online",
            "nvidia" to "online", "typhoon" to "Online", "unknown" to "Online")
        val online = AdaptiveOrbitMotion.onlineIds(statuses)
        assertEquals(setOf("groq","workers_ai","openrouter","sealion"),online.toSet())
        repeat(100) { seed ->
            val selected = AdaptiveOrbitMotion.select(online,Random(seed))
            assertTrue(selected.size in 3..4)
            assertEquals(selected.size,selected.toSet().size)
            assertTrue(selected.all { it in online })
        }
        val fullOnline = (0 until 8).map { "provider-$it" }
        val groupSizes = (0 until 100).map { seed ->
            val group = AdaptiveOrbitMotion.select(fullOnline,Random(seed))
            assertTrue(group.size in 3..6)
            assertEquals(group.size,group.toSet().size)
            assertTrue(group.all { it in fullOnline })
            group.size
        }.toSet()
        assertEquals(setOf(3,4,5,6),groupSizes)
        assertEquals(2,AdaptiveOrbitMotion.select(listOf("groq","nvidia"),Random(1)).size)
        assertTrue(AdaptiveOrbitMotion.select(emptyList(),Random(1)).isEmpty())
        assertEquals(listOf("groq"),AdaptiveOrbitMotion.select(listOf("groq"),Random(1)))
    }
    @Test fun excursionsRecoverAndStayInsideCanvas() {
        assertEquals(0f,AdaptiveOrbitMotion.excursion(.5f,-1),0f)
        for(index in 0..5) {
            assertEquals(0f,AdaptiveOrbitMotion.excursion(0f,index),0f)
            assertEquals(0f,AdaptiveOrbitMotion.excursion(1f,index),0f)
            assertTrue(AdaptiveOrbitMotion.excursion(index*.04f+.38f,index)>.99f)
        }
        for(x in listOf(54f,74f,94f)) for(degrees in 0..359) {
            val angle=degrees*Math.PI/180
            val dx=cos(angle).toFloat()
            val dy=sin(angle).toFloat()
            val radius=AdaptiveOrbitMotion.safeRadius(x,46f,160f,92f,dx,dy,8f)
            assertTrue(radius>=34.9f)
            assertTrue(x+radius*dx in 7.99f..152.01f)
            assertTrue(46f+radius*dy in 7.99f..84.01f)
        }
    }
    @Test fun tenNodesFollowTheirActualTiltedEllipses() {
        val indices = (0 until 10).toList()
        assertEquals(listOf(4,3,3),(0..2).map { ring -> indices.count { AdaptiveOrbitMotion.ring(it)==ring } })
        for(index in indices) {
            val tilt = AdaptiveOrbitMotion.tilt(index)
            val rotation = tilt*Math.PI/180.0
            fun point(phase:Float) = AdaptiveOrbitMotion.ellipsePoint(36.8f,16.56f,tilt,AdaptiveOrbitMotion.nodeAngle(index,phase))
            assertTrue((point(0f)-point(.25f)).getDistance()>10f)
            assertTrue((point(0f)-point(1f)).getDistance()<.001f)
            for(step in 0..100) {
                val p=point(step/100f)
                val x=p.x*cos(rotation)+p.y*sin(rotation)
                val y=-p.x*sin(rotation)+p.y*cos(rotation)
                assertEquals(1.0,(x/36.8).pow(2)+(y/16.56).pow(2),.0001)
            }
        }
    }
}
