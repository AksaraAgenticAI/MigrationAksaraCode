package my.aksara.nativeapp.core.linux

import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

class LinuxPayloadFoundationTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun detectsDistroFromGuestNotHost() {
        val root = temp.newFolder()
        File(root, "usr/lib").mkdirs()
        File(root, "usr/lib/os-release").writeText("ID=ubuntu\nNAME=\"Ubuntu\"\nVERSION_ID=\"26.04\"\n")
        val identity = LinuxRuntimeIdentity.detect(root)!!
        assertEquals("ubuntu", identity.id)
        assertEquals("APT/DPKG", identity.packageManager)
    }

    @Test fun dpkgExcludesRemovedAndIncompletePackages() {
        val status = """Package: gcc
Status: install ok installed
Version: 15.1

Package: removed
Status: deinstall ok config-files
Version: 1

Package: python3
Version: 3.13
Status: install ok installed"""
        assertEquals(mapOf("gcc" to "15.1", "python3" to "3.13"),
            LinuxRuntimeIdentity.parseDpkg(status.lineSequence()))
    }

    @Test fun resumeRangeMustMatchPinnedSize() {
        assertTrue(LinuxPayloadDownload.validRange("bytes 10-99/100", 10, 100))
        assertFalse(LinuxPayloadDownload.validRange("bytes 9-99/100", 10, 100))
        assertFalse(LinuxPayloadDownload.validRange("bytes 10-99/101", 10, 100))
    }

    @Test fun digestMustMatchBeforeActivation() {
        val f = temp.newFile()
        f.writeText("abc")
        val manifest = LinuxPayloadDownload.Manifest("https://example.com/payload", 
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3)
        assertTrue(LinuxPayloadDownload.verify(f, manifest))
        f.writeText("abd")
        assertFalse(LinuxPayloadDownload.verify(f, manifest))
    }

    private val payload = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val pinned = LinuxPayloadDownload.Manifest("https://example.com/payload",
        java.security.MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }, payload.size.toLong())
    /** A server whose every connection ends after [each] bytes; [status] may answer a request in its place. */
    private fun server(each: Int, asked: MutableList<String?>, ranges: Boolean = true, size: (Int) -> Int = { each }, status: (Int) -> Int? = { null }) = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
        val range = chain.request().header("Range"); asked += range
        val each = size(asked.size)
        val from = range?.takeIf { ranges }?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
        val answer = okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).message("")
        status(asked.size)?.let { return@addInterceptor answer.code(it).body("".toResponseBody()).build() }
        val content = okio.Buffer().write(payload, from, minOf(each, payload.size - from))
        val cut = object : okio.ForwardingSource(content) {
            override fun read(sink: okio.Buffer, byteCount: Long): Long =
                super.read(sink, byteCount).also { if (it < 0 && from + each < payload.size) throw java.io.IOException("connection reset") }
        }
        answer.code(if (from > 0) 206 else 200).header("Content-Range", "bytes $from-${payload.size - 1}/${payload.size}")
            .body(cut.buffer().asResponseBody(null, (payload.size - from).toLong())).build()
    }.build()

    @Test fun aDroppedConnectionContinuesWhereItEnded() {
        val asked = mutableListOf<String?>()
        val file = LinuxPayloadDownload.fetch(pinned, temp.newFolder(), server(130_000, asked), 0) { _, _ -> }
        assertArrayEquals(payload, file.readBytes())
        assertEquals(listOf(null, "bytes=130000-", "bytes=260000-"), asked)
    }

    @Test fun aServerInTroubleIsAskedAgainAndARefusalIsNot() {
        val asked = mutableListOf<String?>()
        LinuxPayloadDownload.fetch(pinned, temp.newFolder(), server(400_000, asked) { if (it < 3) 503 else null }, 0) { _, _ -> }
        assertEquals(3, asked.size)
        asked.clear()
        assertThrows(IllegalStateException::class.java) { LinuxPayloadDownload.fetch(pinned, temp.newFolder(), server(1, asked) { 404 }, 0) { _, _ -> } }
        assertEquals(1, asked.size)
    }

    @Test fun aServerThatStartsAgainEachTimeIsNotAskedWithoutEnd() {
        val asked = mutableListOf<String?>()
        assertThrows(java.io.IOException::class.java) {
            LinuxPayloadDownload.fetch(pinned, temp.newFolder(), server(0, asked, ranges = false, size = { if (it % 2 == 1) 100_000 else 80_000 }) { if (it > 50) 404 else null }, 0) { _, _ -> }
        }
        assertEquals(4, asked.size)
    }

    @Test fun whatArrivedStaysWhenTheNetworkIsGone() {
        val asked = mutableListOf<String?>()
        val cache = temp.newFolder()
        assertThrows(java.io.IOException::class.java) {
            LinuxPayloadDownload.fetch(pinned, cache, server(100_000, asked) { if (it > 1) 503 else null }, 0) { _, _ -> }
        }
        assertEquals(4, asked.size)
        assertEquals(100_000L, File(cache, pinned.sha256 + ".part").length())
    }
}
