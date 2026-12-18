package my.aksara.engine.localinference

import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class LocalModelAdmissionTest {
    @Test fun verifiesPrivateSingleFileAndDigestWithoutClaimingModelValidity() {
        val root = java.nio.file.Files.createTempDirectory("aksara-models").toFile()
        try {
            val model = File(root, "fixture.gguf")
            val bytes = byteArrayOf(71,71,85,70,3,0,0,0) + ByteArray(32)
            model.writeBytes(bytes)
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val descriptor = LocalModelDescriptor(model.path, sha, 1024)
            assertEquals(bytes.size.toLong(), LocalModelAdmission.verify(root, descriptor)?.bytes)
            assertNull(LocalModelAdmission.verify(root, descriptor.copy(expectedSha256="a".repeat(64))))
            assertNull(LocalModelAdmission.verify(root, descriptor.copy(contextTokens=4096)))
            val split = File(root, "fixture-00001-of-00002.gguf").apply { writeBytes(bytes) }
            assertNull(LocalModelAdmission.verify(root, descriptor.copy(absolutePath=split.path)))
            val external = File(root.parentFile, root.name+"-external.gguf").apply { writeBytes(bytes) }
            try {
                assertNull(LocalModelAdmission.verify(root, descriptor.copy(absolutePath=external.path)))
                val alias = File(root, "alias.gguf")
                java.nio.file.Files.createSymbolicLink(alias.toPath(), external.toPath())
                assertNull(LocalModelAdmission.verify(root, descriptor.copy(absolutePath=alias.path)))
            } finally { external.delete() }
            assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                LocalModelAdmission.verify(root, descriptor) { throw kotlinx.coroutines.CancellationException() }
            }
            model.writeBytes(bytes.copyOf(10))
            assertNull(LocalModelAdmission.verify(root, descriptor))
        } finally { root.deleteRecursively() }
    }

    @Test fun admissionRejectsPressureHeatAndExcessContext() {
        val bytes = 400L * 1024 * 1024
        val required = LocalResourceAdmission.requiredBytes(bytes,1024)!!
        val snapshot = LocalResourceSnapshot(required,false,0,8)
        assertEquals(4,LocalResourceAdmission.admit(bytes,1024,snapshot))
        assertEquals(2,LocalResourceAdmission.admit(bytes,1024,snapshot.copy(thermalStatus=2)))
        assertNull(LocalResourceAdmission.admit(bytes,1024,snapshot.copy(thermalStatus=3)))
        assertNull(LocalResourceAdmission.admit(bytes,1024,snapshot.copy(thermalStatus=null)))
        assertNull(LocalResourceAdmission.admit(bytes,1024,snapshot.copy(lowMemory=true)))
        assertNull(LocalResourceAdmission.admit(bytes,1024,snapshot.copy(availableBytes=required-1)))
        assertNull(LocalResourceAdmission.requiredBytes(bytes,4096))
    }

    @Test fun reducedContextNeverBypassesMemoryOrThermalAdmission() {
        val bytes=400L*1024*1024
        val required=LocalResourceAdmission.requiredBytes(bytes,1024)!!
        val snapshot=LocalResourceSnapshot(required,false,0,8)
        assertEquals(1024,LocalResourceAdmission.admittedContext(bytes,2048,snapshot))
        assertEquals(1024,LocalResourceAdmission.admittedContext(bytes,1024,snapshot))
        assertNull(LocalResourceAdmission.admittedContext(bytes,2048,snapshot.copy(lowMemory=true)))
        assertNull(LocalResourceAdmission.admittedContext(bytes,2048,snapshot.copy(thermalStatus=3)))
        assertNull(LocalResourceAdmission.admittedContext(bytes,2048,snapshot.copy(availableBytes=LocalResourceAdmission.requiredBytes(bytes,512)!!-1)))
    }

    @Test fun chatTrialUsesObservedAvailableRamWithoutLegacyFixedReserve(){
        val bytes=527502816L
        val phone=LocalResourceSnapshot(1534L*1024*1024,false,0,8)
        assertNull(LocalResourceAdmission.admittedContext(bytes,2048,phone))
        assertEquals(2048,LocalResourceAdmission.admittedContext(bytes,2048,phone,chatTrial=true))
        assertNull(LocalResourceAdmission.admittedContext(bytes,2048,phone.copy(lowMemory=true),chatTrial=true))
        assertNull(LocalResourceAdmission.admittedContext(bytes,2048,phone.copy(thermalStatus=3),chatTrial=true))
        assertNull(LocalResourceAdmission.admittedContext(bytes,2048,phone.copy(availableBytes=bytes),chatTrial=true))
    }

    @Test fun largeModelBudgetUsesLongAndRetainsHardCeiling() {
        val bytes = 3427875808L
        val required = LocalResourceAdmission.requiredBytes(bytes,2048)!!
        assertTrue(required > Int.MAX_VALUE.toLong())
        assertEquals(4, LocalResourceAdmission.admit(bytes,2048,LocalResourceSnapshot(required,false,0,8)))
        assertNull(LocalResourceAdmission.admit(bytes,2048,LocalResourceSnapshot(required-1,false,0,8)))
        assertNull(LocalResourceAdmission.requiredBytes(LocalModelAdmission.MAX_MODEL_BYTES+1,2048))
    }

    @Test fun resultFrameChecksCountsAndDecodesRealUtf8() {
        val text="Selamat 🦋".toByteArray(Charsets.UTF_8)
        val frame=ByteBuffer.allocate(12+text.size).putInt(0).putInt(12).putInt(3).put(text).array()
        val result=CpuLocalInferenceEngine.decode(frame,16,512) as LocalInferenceResult.Success
        assertEquals("Selamat 🦋",result.value.text)
        assertTrue(CpuLocalInferenceEngine.decode(frame,2,512) is LocalInferenceResult.Failure)
        assertTrue(CpuLocalInferenceEngine.decode(frame.copyOf(10),16,512) is LocalInferenceResult.Failure)
        val bad=ByteBuffer.allocate(13).putInt(0).putInt(12).putInt(3).put(0xff.toByte()).array()
        assertTrue(CpuLocalInferenceEngine.decode(bad,16,512) is LocalInferenceResult.Failure)
    }
}
