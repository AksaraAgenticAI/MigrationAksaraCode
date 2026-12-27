package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AutonomousVideoTest{
    @Test fun explicitAnimationIntent(){
        listOf("Buat video promosi Aksara A.I. berdurasi 20 saat, tema emas dan hitam, resolusi 1080p.",
            "buat video promo tentang aksara ai 10 saat","buat video animasi neuron 10 saat",
            "hasilkan animasi sistem suria 15 saat","create video custom diagram").forEach{assertTrue(it,AutonomousVideo.matches(it))}
        listOf("Jangan buat video promosi Aksara AI","Cara buat video promosi Aksara AI","buat prompt video promosi Aksara AI").forEach{
            assertFalse(it,AutonomousVideo.matches(it))}
    }
    @Test fun abstractBrandIsNotPromotion(){
        val q="Cipta video animasi abstrak bertemakan Aksara AI selama 10 saat menggunakan FFmpeg, 720p, 24fps, 16:9. Simpan dalam Download."
        assertTrue(AutonomousVideo.matches(q))
        val spec=AutonomousVideo.spec(q)
        assertEquals(AutonomousScene.Style.PARTICLES,spec.scene.style)
        assertEquals(10,spec.seconds)
        assertEquals(1280,spec.width)
        assertEquals(24,spec.fps)
        assertEquals(AutonomousScene.Style.PROMO,AutonomousScene.known("buat video promosi Aksara AI")?.style)
        assertEquals(AutonomousScene.Style.PROMO,AutonomousScene.known("buat video promosi Aksara")?.style)
        assertFalse(AutonomousScene.promotionRequested("video Aksara AI tanpa promosi"))
        assertTrue(runCatching{AutonomousScene.decode("""{"style":"PROMO"}""")}.isFailure)
    }
    @Test fun boundedSpec(){
        assertEquals(AutonomousVideo.Spec(20,1920,1080),AutonomousVideo.spec("Buat video promosi Aksara A.I. 20 saat"))
        assertEquals(AutonomousVideo.Spec(10,1280,720),AutonomousVideo.spec("buat video promo aksara ai 10 saat 720p"))
        val neuron=AutonomousVideo.spec("buat video animasi neuron 10 saat")
        assertEquals(10,neuron.seconds)
        assertEquals(AutonomousScene.Style.NEURON,neuron.scene.style)
        assertEquals(1280,neuron.width)
        val portrait=AutonomousVideo.spec("buat video sistem suria 15 saat 9:16")
        assertEquals(720,portrait.width);assertEquals(1280,portrait.height)
        val fullHdPortrait=AutonomousVideo.spec("buat video bandul 10 saat 9:16 1080p")
        assertEquals(1080,fullHdPortrait.width);assertEquals(1920,fullHdPortrait.height)
        listOf("buat video promo aksara ai 301 saat","buat video promo aksara ai 120 fps",
            "buat video neuron potret square","buat video neuron 1:1","buat video neuron 4k","buat video neuron 1440p","buat video neuron 60 fps","buat video neuron 16:9 9:16").forEach{assertTrue(it,runCatching{AutonomousVideo.spec(it)}.isFailure)}
    }
    @Test fun deterministicPresetsAndData(){
        mapOf("neuron" to AutonomousScene.Style.NEURON,"sistem solar" to AutonomousScene.Style.SOLAR,
            "gelombang sinus" to AutonomousScene.Style.WAVE,"kubus 3D" to AutonomousScene.Style.GEOMETRY3D,
            "gerakan projektil" to AutonomousScene.Style.PROJECTILE,"bandul" to AutonomousScene.Style.PENDULUM).forEach{(q,style)->
            assertEquals(style,AutonomousScene.known("buat video "+q)?.style)}
        val bars=requireNotNull(AutonomousScene.known("buat video carta bar: A=10, B=20"))
        assertEquals(listOf(10.0,20.0),bars.values)
        assertTrue(AutonomousScene.matchesBarData("buat video carta bar: A=10, B=20",bars))
        assertFalse(AutonomousScene.matchesBarData("buat video carta bar: A=10, B=30",bars))
        assertNull(AutonomousScene.known("buat video carta bar tanpa data"))
    }
    @Test fun customSceneBoundsAndRoundTrip(){
        val raw="""{"style":"CUSTOM","title":"Motion","elements":[{"shape":"CIRCLE","tone":"AQUA","from":[0.1,0.2,0.1,0],"to":[0.9,0.2,0.1,0],"start":0.1,"end":0.9,"cycles":1}]}"""
        val scene=AutonomousScene.decode(raw)
        val element=scene.elements.single()
        assertNull(element.at(0.0))
        assertEquals(.1,element.at(.1)!![0],.00001)
        assertEquals(.5,element.at(.5)!![0],.00001)
        assertEquals(.9,element.at(.9)!![0],.00001)
        assertEquals(scene,AutonomousScene.restore(AutonomousScene.encode(scene)))
        assertTrue(runCatching{AutonomousScene.decode(raw.replace("0.9,0.2","2.0,0.2"))}.isFailure)
        assertTrue(runCatching{AutonomousScene.decode(raw.replace("CIRCLE","SHELL"))}.isFailure)
        assertTrue(runCatching{AutonomousScene.decode(raw.replace("AQUA","INVALID"))}.isFailure)
        assertTrue(runCatching{AutonomousScene.decode("""{"style":"UNSUPPORTED"}""")}.isFailure)
        assertTrue(runCatching{AutonomousScene.decode("""{"style":"NEURON","command":"rm"}""")}.isFailure)
        assertTrue(runCatching{AutonomousScene.decode("""{"style":"BARS","labels":["A","B"],"values":[-1,2]}""")}.isFailure)
    }
    @Test fun reducedVideoProfileKeepsSceneCapacity(){
        val s=AutonomousVideo.spec("buat video animasi neuron 300 saat 1080p 30 fps")
        assertEquals(300,s.seconds)
        assertEquals(1920,s.width)
        assertEquals(1080,s.height)
        assertEquals(30,s.fps)
        assertTrue(AutonomousVideo.valid(s))
        assertEquals(1,AutonomousVideo.spec("buat video neuron 1 saat").seconds)
        assertEquals(30,AutonomousVideo.spec("buat video neuron 10 saat 720p 30 fps").fps)
        // A subject is not a request for sound: the scene planner decides, not a word. A video asked for with music has its own engine.
        assertEquals(AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.typed("video","buat video neuron dengan muzik").agent)
        assertEquals(10,AutonomousVideo.spec("buat video diagram voice recognition 10 saat").seconds)
        assertFalse(AutonomousVideo.valid(s.copy(width=3840,height=2160)))
        assertFalse(AutonomousVideo.valid(s.copy(fps=60)))
        assertFalse(AutonomousVideo.valid(s.copy(width=1080,height=1080)))
        val e=AutonomousScene.Element(AutonomousScene.Shape.CIRCLE,AutonomousScene.Tone.AQUA,listOf(.1,.2,.1,0.0),listOf(.9,.2,.1,0.0),cycles=20)
        assertEquals(96,AutonomousScene.Plan(AutonomousScene.Style.CUSTOM,elements=List(96){e}).elements.size)
        assertTrue(runCatching{AutonomousScene.Plan(AutonomousScene.Style.CUSTOM,elements=List(97){e})}.isFailure)
    }
}
