package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CortexArm64ElfTest {
    @Test fun rejectsCorruptBootstrapBeforeMapping() {
        val candidate=File.createTempFile("cortex-elf-", ".so")
        val data=ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0,0x464c457f)
            put(4,2);put(5,1);put(6,1)
            putShort(16,3);putShort(18,183);putInt(20,1)
            putLong(24,128);putLong(32,64)
            putShort(52,64);putShort(54,56);putShort(56,1)
            putInt(64,1);putInt(68,5)
            putLong(96,4096);putLong(104,4096)
        }.array()
        fun valid(bytes:ByteArray):Boolean {
            candidate.writeBytes(bytes)
            return CortexArm64Elf.valid(candidate,loader=true)
        }
        try {
            assertTrue(valid(data))
            assertFalse(valid(data.copyOf(256)))
            for(offset in listOf(0,4,5,6,16,18,20,52,54,56,64,68)){
                assertFalse(valid(data.clone().apply{this[offset]=0}))
            }
            assertFalse(valid(data.clone().apply{this[56]=65}))
            for(offset in listOf(24,32,72,80,96,104)){
                assertFalse(valid(data.clone().apply{fill((-1).toByte(),offset,offset+8)}))
            }
        } finally {candidate.delete()}
    }
}
