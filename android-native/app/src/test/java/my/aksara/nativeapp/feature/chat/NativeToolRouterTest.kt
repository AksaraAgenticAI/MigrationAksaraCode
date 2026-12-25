package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

/** NativeToolRouter is an optional, language-neutral command grammar; natural requests are typed proposals. */
class NativeToolRouterTest {
    @Test fun phrasesInAnyLanguageAreNotCommands(){
        for(q in listOf("refresh cuaca","bitcoin hari ni","cuaca petang nanti","status Agentic AI","uji NaraRouter",
            "senarai semua pakej linux","status commit","what's the weather","semakkan"))
            assertNull(q,NativeToolRouter.explicit(q))
        assertNull(NativeToolRouter.resolve("semakkan",listOf(Message("u","user","/native today.crypto BTC"))))
    }
    @Test fun typedShortcutsShareTheProposalValidator(){
        val btc=NativeToolRouter.explicit("/native today.crypto BTC")!!
        assertEquals(NativeToolRouter.Tool.CRYPTO,btc.tool)
        assertEquals("BTC",btc.argument)
        assertTrue(btc.refresh)
        assertEquals("all:1",NativeToolRouter.explicit("/native linux.inventory all")?.argument)
        assertEquals("agents:opencode",NativeToolRouter.explicit("/native linux.inventory agents:opencode")?.argument)
        assertEquals(NativeToolRouter.Tool.WEATHER,NativeToolRouter.explicit("/native live.weather")?.tool)
        assertEquals(TodayGateway,NativeToolRouter.explicit("/native today.github gateway")?.argument)
        assertNull(NativeToolRouter.explicit("/native today.crypto DOGE"))
        assertNull(NativeToolRouter.explicit("/native system.monitor now"))
        assertNull(NativeToolRouter.explicit("/native"))
    }
    private val TodayGateway=my.aksara.nativeapp.feature.today.TodayDevelopmentSource.GATEWAY_BRANCH
}
