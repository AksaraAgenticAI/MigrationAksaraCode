package my.aksara.nativeapp.feature.backup

import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.*
import org.junit.Test

class BackupOutputFailureTest {
    @Test fun failedFinalPieceStillClosesDestination() {
        val sink=object:OutputStream() {
            var failed=false
            var closed=false
            override fun write(value:Int){if(failed)throw IOException("disk full")}
            override fun close(){closed=true}
        }
        val encrypted=BackupKey.create("backup failure fixture",1000).seal(sink)
        encrypted.write(ByteArray(42))
        sink.failed=true
        assertThrows(IOException::class.java){encrypted.close()}
        assertTrue(sink.closed)
        encrypted.close()
    }
}
