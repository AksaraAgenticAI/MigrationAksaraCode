package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class StudioIntentTest {
    @Test fun equivalentMultilingualRequestsReachStudioBeforeTextProvider() {
        val cases = mapOf(
            "jana image wanita bergaun ayu" to "wanita bergaun ayu",
            "jana imej wanita bergaun ayu" to "wanita bergaun ayu",
            "buat gambar wanita bergaun ayu" to "wanita bergaun ayu",
            "hasilkan foto: Wanita Bergaun Emas" to "Wanita Bergaun Emas",
            "Generate an image of a woman" to "a woman",
            "Can you draw a rose?" to "a rose",
            "aku nak gambar bunga" to "bunga",
            "lukiskan seorang wanita" to "seorang wanita",
            "cuba visualisasikan gambar hutan" to "hutan",
            "boleh kau buat gambar kucing?" to "kucing",
            "jana imej: langit; bulan dan bintang" to "langit; bulan dan bintang"
        )
        for ((query,prompt) in cases) {
            assertEquals(query,prompt,StudioIntent.prompt(query))
            val plan=NativeRuntimePlanner.plan(query)
            assertEquals(query,NativeToolRouter.Tool.STUDIO_GENERATE,plan?.requests?.single()?.tool)
            assertEquals(query,prompt,plan?.requests?.single()?.argument)
            assertEquals(query,prompt,NativeToolRouter.explicit(LiveExecutionIntent.nativeQuestion(query))?.argument)
        }
    }
    @Test fun informationalAndEditingRequestsDoNotGenerate() {
        for (q in listOf("buat prompt imej wanita","jana imej prompt untuk wanita","cara jana image wanita",
            "jangan jana gambar kucing","apa itu image generation","boleh jana imej?",
            "jana imej itu","ubah imej tadi","cari gambar wanita","jana imej daripada lampiran",
            "jana imej wanita?","tulis kod generate image","jana imej:","generate image")) {
            assertNull(q,StudioIntent.prompt(q))
            assertNull(q,NativeRuntimePlanner.plan(q))
        }
    }
    @Test fun repeatUsesOnlyTheLatestCompletedStudioTurn() {
        val user=my.aksara.nativeapp.core.storage.Message("u","user","jana image bunga")
        val result=my.aksara.nativeapp.core.storage.Message("a","assistant","siap",toolsUsed=listOf("studio.generate"),studioImageId="image-id")
        assertEquals("bunga",NativeRuntimePlanner.plan("jana semula imej",listOf(user,result))?.requests?.single()?.argument)
        assertNull(NativeRuntimePlanner.plan("cuba lagi",listOf(user,result)))
        assertNull(NativeRuntimePlanner.plan("jana semula imej",listOf(user,result.copy(studioImageId=null))))
        assertNull(NativeRuntimePlanner.plan("jana semula imej",listOf(user,result,result.copy(id="later",toolsUsed=emptyList(),studioImageId=null))))
    }
    @Test fun outfitPromptPreservesSubjectAndExplicitFraming() {
        assertTrue(StudioIntent.visualPrompt("wanita bergaun ayu").startsWith("wanita bergaun ayu."))
        assertEquals("potret wanita bergaun ayu",StudioIntent.visualPrompt("potret wanita bergaun ayu"))
        assertEquals("hutan",StudioIntent.visualPrompt("hutan"))
    }
    @Test fun readToolsRemainIndependent() {
        assertEquals(NativeToolRouter.Tool.LINUX,NativeRuntimePlanner.plan("status Kali Linux")?.requests?.single()?.tool)
        assertEquals(NativeToolRouter.Tool.RESEARCH,NativeRuntimePlanner.plan("buat kajian mendalam tentang entropi")?.requests?.single()?.tool)
        assertEquals(NativeToolRouter.Tool.STUDIO,NativeRuntimePlanner.plan("status studio")?.requests?.single()?.tool)
    }
}
