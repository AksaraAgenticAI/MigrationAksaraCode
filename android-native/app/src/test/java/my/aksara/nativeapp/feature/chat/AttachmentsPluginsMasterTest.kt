package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.core.platform.AttachmentReader
import org.junit.Assert.*
import org.junit.Test

class AttachmentsPluginsMasterTest {
    @Test fun exactMenuOrderAndDistinctKnownGlyphs() {
        assertEquals(listOf("Camera","Photos","Documents","Smart Clipboard"),attachmentMenuItems.map{it.label})
        assertEquals(4,attachmentMenuItems.map{it.icon}.distinct().size)
        assertTrue(my.aksara.nativeapp.core.design.hasUniqueAksaraIconArtwork("attachment-connector"))
        assertTrue((attachmentMenuItems.map{it.icon}+"attachment-plus").all{isKnownAksaraIcon(it)})
        assertEquals("Camera",attachmentMenuItems[0].category)
        assertFalse(attachmentMenuItems.any{it.category=="RecordVideo"})
        val tools=my.aksara.nativeapp.feature.dashboard.dashboardTools
        assertEquals(listOf("Web Search" to "web-search-info","Connector" to "connectors"),tools.map{it.label to it.route})
        assertTrue(tools.all{isKnownAksaraIcon(it.icon)})
        assertEquals("SmartClipboard",attachmentMenuItems.last().category)
        assertEquals("cortex-paste",attachmentMenuItems.last().icon)
        assertArrayEquals(arrayOf("image/*", "video/*"),AttachmentSendPolicy.mimeTypes(attachmentMenuItems[1].category))
        assertTrue(AttachmentSendPolicy.mimeTypes(attachmentMenuItems[2].category).contains("audio/*"))
        assertArrayEquals(arrayOf("video/*"),AttachmentSendPolicy.mimeTypes("Video"))
        assertArrayEquals(arrayOf("audio/*"),AttachmentSendPolicy.mimeTypes("Audio"))
    }

    @Test fun mediaMimeAliasesAreCanonicalized() {
        assertEquals("audio/mpeg",AttachmentReader.normalizedMime("MP3","Audio/MP3; charset=binary"))
        assertEquals("audio/mp4",AttachmentReader.normalizedMime("m4a","application/octet-stream"))
        assertEquals("video/mp4",AttachmentReader.normalizedMime("m4v","video/x-m4v"))
        assertEquals("audio/webm",AttachmentReader.normalizedMime("weba",""))
        assertEquals("application/pdf",AttachmentReader.normalizedMime("pdf","application/x-pdf"))
        assertEquals("application/zip",AttachmentReader.normalizedMime("mp4","application/zip"))
    }
}
