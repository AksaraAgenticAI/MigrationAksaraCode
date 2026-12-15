package my.aksara.nativeapp.feature.chat

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.core.platform.AttachmentReader
import org.junit.Assert.*
import org.junit.Test

class AttachmentsPluginsMasterTest {
    @Test fun exactMenuOrderAndDistinctKnownGlyphs() {
        assertEquals(listOf("Camera Vision","Photos","Documents","Plugins","Connector","Smart Clipboard"),attachmentMenuItems.map{it.label})
        assertEquals(6,attachmentMenuItems.map{it.icon}.distinct().size)
        assertTrue(my.aksara.nativeapp.core.design.hasUniqueAksaraIconArtwork("attachment-connector"))
        assertTrue((attachmentMenuItems.map{it.icon}+"attachment-plus").all{isKnownAksaraIcon(it)})
        assertEquals("CameraVision",attachmentMenuItems[0].category)
        assertEquals("PluginHub",attachmentMenuItems[3].category)
        assertEquals("Connectors",attachmentMenuItems[4].category)
        assertEquals("SmartClipboard",attachmentMenuItems.last().category)
        assertEquals(listOf("Plugins","McpPlugins"),pluginMenuItems.map{it.category})
        assertEquals("cortex-paste",attachmentMenuItems.last().icon)
        assertArrayEquals(arrayOf("image/*", "video/*"),AttachmentSendPolicy.mimeTypes(attachmentMenuItems[1].category))
        assertTrue(AttachmentSendPolicy.mimeTypes(attachmentMenuItems[2].category).contains("audio/*"))
        assertArrayEquals(arrayOf("video/*"),AttachmentSendPolicy.mimeTypes("Video"))
        assertArrayEquals(arrayOf("audio/*"),AttachmentSendPolicy.mimeTypes("Audio"))
    }

    @Test fun allCatalogueOrganizationsHaveBundledBrandArtwork() {
        assertEquals(9,OfficialSkillLibrary.organizations.size)
        assertTrue(OfficialSkillLibrary.organizations.all { hasOfficialOrganizationMark(it) })
        assertFalse(hasOfficialOrganizationMark("Unknown"))
    }

    @Test fun popupAnchorsAboveButtonAndStaysOnScreen() {
        assertEquals(IntOffset(8,342),attachmentPopupPosition(IntRect(8,600,50,642),IntSize(400,700),IntSize(220,250),8))
        assertEquals(IntOffset(180,342),attachmentPopupPosition(IntRect(380,600,400,642),IntSize(400,700),IntSize(220,250),8))
        assertEquals(IntOffset(8,60),attachmentPopupPosition(IntRect(8,10,50,52),IntSize(400,700),IntSize(220,250),8))
    }

    @Test fun mediaMimeAliasesAreCanonicalized() {
        assertEquals("audio/mpeg",AttachmentReader.normalizedMime("MP3","Audio/MP3; charset=binary"))
        assertEquals("audio/mp4",AttachmentReader.normalizedMime("m4a","application/octet-stream"))
        assertEquals("video/mp4",AttachmentReader.normalizedMime("m4v","video/x-m4v"))
        assertEquals("audio/webm",AttachmentReader.normalizedMime("weba",""))
        assertEquals("application/pdf",AttachmentReader.normalizedMime("pdf","application/x-pdf"))
        assertEquals("application/zip",AttachmentReader.normalizedMime("mp4","application/zip"))
    }

    private fun active(id:String,hash:String,body:String)=ActiveOfficialSkill(
        OfficialSkill(id,"Anthropic","Example","items/$id/SKILL.md","anthropics/skills","c","skills/example/SKILL.md","Apache-2.0",body.length,hash),body)

    @Test fun unselectedPluginsNeverEnterContextAndDuplicatesAreNotReinjected() {
        assertEquals("",OfficialSkillLibrary.context(emptyList()))
        val marker="UNIQUE_GUIDANCE_82"
        val first=active("1","same",marker)
        val second=active("2","same",marker)
        val ctx=OfficialSkillLibrary.context(listOf(first,first,second))
        assertEquals(1,Regex(marker).findAll(ctx).count())
        assertTrue(ctx.contains("Arahan teras Aksara"))
        assertTrue(ctx.contains("Jangan jalankan kod"))
    }

    @Test fun oversizedSelectedContextIsRejectedNotSilentlyTruncated() {
        assertThrows(IllegalArgumentException::class.java){
            OfficialSkillLibrary.context(listOf(active("1","x","a".repeat(OfficialSkillLibrary.MAX_CONTEXT_BYTES))))
        }
    }
}
