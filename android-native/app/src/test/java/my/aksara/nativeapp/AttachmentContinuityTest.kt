package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.ActiveAttachment
import my.aksara.nativeapp.feature.chat.AttachmentContinuity
import org.junit.Assert.*
import org.junit.Test

class AttachmentContinuityTest {
    private fun retained(name: String, since: Long, receipts: String = "[]") =
        ActiveAttachment(listOf(name),"","","[]",receipts,since)

    @Test fun theTurnAfterAnUploadContinuesWithItInAnyWording() {
        for(question in listOf("bagi full lirik","Apa maksud bahagian kedua?","Why does he say that?","ringkaskan","これは何ですか"))
            assertTrue(question,AttachmentContinuity.shouldReuse(question,listOf("lagu.mp3"),true))
        for(question in listOf("Jawab tanpa lampiran","Jangan guna fail tadi","Answer without the file"))
            assertFalse(question,AttachmentContinuity.shouldReuse(question,listOf("lagu.mp3"),true))
    }
    @Test fun staleAttachmentHintsDoNotPreemptOrdinaryChat() {
        val names=listOf("old.pdf")
        assertFalse(AttachmentContinuity.shouldReuse("Apa itu fail PDF?",names,false))
        assertFalse(AttachmentContinuity.explicitReference("Apa itu fail PDF?",names))
        assertTrue(AttachmentContinuity.explicitReference("Rumuskan pdf tadi",names))
        assertTrue(AttachmentContinuity.explicitReference("Read old.pdf",names))
        assertTrue(AttachmentContinuity.explicitReference("Read OLD.PDF",names))
        assertFalse(AttachmentContinuity.shouldReuse("bagi full lirik",listOf("lagu.mp3"),false))
    }
    @Test fun rejectsExpiredGeminiReceiptsButKeepsInlineMedia() {
        val base=1000L
        assertTrue(AttachmentContinuity.receiptValid(retained("lagu.mp3",base,"[\"signedReceipt\"]"),
            base+AttachmentContinuity.FILE_RECEIPT_SAFE_MS-1))
        assertFalse(AttachmentContinuity.receiptValid(retained("lagu.mp3",base,"[\"signedReceipt\"]"),
            base+AttachmentContinuity.FILE_RECEIPT_SAFE_MS))
        assertTrue(AttachmentContinuity.receiptValid(retained("photo.png",base),base+5*60*60*1000L))
    }
    @Test fun stripsUserSuppliedMarkupFromManifest() {
        assertEquals("hello bad.mp3",AttachmentContinuity.manifest(listOf("hello\n[bad].mp3")))
    }
}
