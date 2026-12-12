package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class NativeToolRouterTest {
    private fun user(text:String)=Message("u","user",text)
    @Test fun explicitRefreshIsPreservedAcrossNativeReadTools(){
        val examples=mapOf("refresh cuaca" to NativeToolRouter.Tool.WEATHER,
            "refresh waktu solat" to NativeToolRouter.Tool.PRAYER,
            "refresh status commit" to NativeToolRouter.Tool.COMMIT,
            "refresh ram" to NativeToolRouter.Tool.MONITOR,
            "refresh status linux" to NativeToolRouter.Tool.LINUX)
        for((query,tool) in examples){
            val request=NativeToolRouter.explicit(query)
            assertEquals(query,tool,request?.tool)
            assertEquals(query,true,request?.refresh)
        }
    }
    @Test fun bitcoinTodayUsesNativeMarketAndRefreshInheritsSubject(){
        val first=NativeToolRouter.explicit("bitcoin hari ni")!!
        assertEquals(NativeToolRouter.Tool.CRYPTO,first.tool)
        assertEquals("BTC",first.argument)
        val again=NativeToolRouter.resolve("semakkan",listOf(user("bitcoin hari ni")))!!
        assertEquals(first.copy(refresh=true),again)
        assertEquals(again,NativeToolRouter.resolve("semak lagi",listOf(user("bitcoin hari ni"),user("semakkan"))))
    }
    @Test fun routesActualCapabilities(){
        val queries=mapOf(
            "cuaca petang nanti" to NativeToolRouter.Tool.FORECAST,
            "cuaca sekarang" to NativeToolRouter.Tool.WEATHER,
            "berapa minit lagi Maghrib?" to NativeToolRouter.Tool.PRAYER,
            "commit terbaru kita apa?" to NativeToolRouter.Tool.COMMIT,
            "RAM aku tinggal berapa?" to NativeToolRouter.Tool.MONITOR,
            "GCC dah dipasang ke?" to NativeToolRouter.Tool.LINUX,
            "senaraikan fail Python aku" to NativeToolRouter.Tool.EXPLORER,
            "buat kajian mendalam tentang semikonduktor" to NativeToolRouter.Tool.RESEARCH
        )
        queries.forEach{(q,tool)->assertEquals(q,tool,NativeToolRouter.explicit(q)?.tool)}
        assertEquals("BTC,ETH",NativeToolRouter.explicit("harga BTC dan ETH")?.argument)
    }
    @Test fun noOverreachOrStaleSubject(){
        for(q in listOf("buat puisi tentang bitcoin","kenapa bitcoin jatuh","tulis skrip python","padam fail aku","beli bitcoin","apa itu gcc","semakkan")){
            assertNull(q,NativeToolRouter.explicit(q))
        }
        assertNull(NativeToolRouter.resolve("semakkan",listOf(user("bitcoin hari ni"),user("buat puisi"))))
    }
    @Test fun nativeObservationExcludedFromProviderHistory(){
        val rows=listOf(
            user("RAM aku tinggal berapa?"),
            Message("a","assistant","private memory usage",model="native-system-bridge-v6",toolsUsed=listOf("system.monitor")),
            Message("u2","user","apa itu entropi"),
            Message("a2","assistant","jawapan biasa")
        )
        assertEquals(listOf("u2","a2"),NativeEpisodicMemory.cloudHistory(rows).map{it.id})
    }
    @Test fun dualAgentStatusRoutesToReadOnlyLinuxObservation(){
        for((question,subject) in mapOf("status Agentic AI" to "all","OpenCode dah dipasang ke?" to "opencode","status Hermes Agent" to "hermes","refresh hermes" to "hermes")){
            val request=NativeToolRouter.explicit(question)
            assertEquals(question,NativeToolRouter.Tool.LINUX,request?.tool)
            assertEquals(question,"agents:"+subject,request?.argument)
        }
        assertNull(NativeToolRouter.explicit("apa itu Hermes Agent"))
        assertNull(NativeToolRouter.explicit("jalankan Hermes Agent"))
        assertNull(NativeToolRouter.explicit("status OpenClaw"))
    }
    @Test fun namedProviderDiagnosticsUseExistingNativeTool(){
        for((q,id) in mapOf("uji NaraRouter" to "nararouter","test OpenRouter" to "openrouter","semak sambungan Groq" to "groq","check CloudFlare" to "workers_ai")){
            val request=NativeRuntimePlanner.plan(q)?.requests?.single()
            assertEquals(q,NativeToolRouter.Tool.PROVIDER_HEALTH,request?.tool)
            assertEquals(q,id,request?.argument)
            assertEquals(q,true,request?.refresh)
        }
        assertEquals(false,NativeToolRouter.explicit("status Gemini")?.refresh)
        assertNull(NativeToolRouter.explicit("jangan uji NaraRouter"))
        assertNull(NativeToolRouter.explicit("cara test NaraRouter"))
        assertNull(NativeToolRouter.explicit("test random-provider"))
    }
    @Test fun pagedInventoryAndProviderDiagnostics(){
        assertEquals("all:1",NativeToolRouter.explicit("senarai semua pakej Linux")?.argument)
        assertEquals("all:2",NativeToolRouter.explicit("pakej Linux halaman 2")?.argument)
        assertEquals(NativeToolRouter.Tool.PROVIDER_HEALTH,NativeRuntimePlanner.plan("diagnostik Multi A.I.")?.requests?.single()?.tool)
    }
}
