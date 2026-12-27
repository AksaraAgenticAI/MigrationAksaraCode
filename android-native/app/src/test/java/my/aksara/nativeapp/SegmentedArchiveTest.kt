package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.AesGcmArchiveCipher
import my.aksara.nativeapp.core.storage.ArchiveCipher
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SegmentedArchive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.crypto.KeyGenerator

class SegmentedArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun archive(dir: File = File(temp.root, "s")) = SegmentedArchive(dir, AesGcmArchiveCipher { key })
    private fun m(id: String, at: Long, role: String = "user", text: String = "t$id") = Message(id, role, text, at)
    private fun files(dir: File = File(temp.root, "s")) = dir.listFiles().orEmpty().map { it.name }.toSet()
    private fun history(sessions: Int, perSession: Int): Pair<List<Message>, List<String>> {
        val all = ArrayList<Message>(); val starts = ArrayList<String>()
        for (s in 0 until sessions) for (i in 0 until perSession) {
            val id = "s${s}m$i"; if (i == 0) starts += id; all += m(id, s * 1_000L + i)
        }
        return all to starts
    }

    @Test fun roundTripPreservesMessagesOrderAndSessionStarts() {
        val (all, starts) = history(3, 4)
        archive().commit(all, starts)
        val loaded = archive().load()
        assertEquals(all, loaded.messages); assertEquals(starts, loaded.starts); assertEquals(0, loaded.damagedSessions)
    }

    @Test fun appendingToTheActiveSessionRewritesOnlyThatSession() {
        val (all, starts) = history(40, 6)
        val a = archive(); a.commit(all, starts)
        val before = files()
        val grown = all + m("new", 999_999L, "assistant")
        a.commit(grown, starts)
        val after = files()
        // Exactly one segment file was replaced; 39 other sessions kept their files untouched.
        assertEquals(1, (after - before).size)
        assertEquals(1, (before - after).size)
        assertEquals(41, after.size)
        assertEquals(grown, archive().load().messages)
    }

    @Test fun identicalCommitWritesNothing() {
        val (all, starts) = history(3, 3)
        val a = archive(); a.commit(all, starts)
        val manifest = File(temp.root, "s/manifest-v2.enc"); val stamp = manifest.lastModified(); val bytes = manifest.readBytes()
        Thread.sleep(15); a.commit(all, starts)
        assertArrayEquals(bytes, manifest.readBytes()); assertEquals(stamp, manifest.lastModified())
    }

    @Test fun deletingASessionRemovesItsEncryptedFile() {
        val (all, starts) = history(3, 3)
        val a = archive(); a.commit(all, starts)
        val kept = all.filter { !it.id.startsWith("s1") }
        a.commit(kept, starts - "s1m0")
        assertEquals(3, files().size)  // manifest + 2 sessions
        assertEquals(kept, archive().load().messages)
        a.commit(emptyList(), emptyList())
        assertEquals(setOf("manifest-v2.enc"), files())
        assertTrue(archive().load().messages.isEmpty())
    }

    @Test fun deletedTextIsNotLeftOnDiskInAnyFile() {
        val a = archive()
        a.commit(listOf(m("a", 1, text = "RAHSIA-PADAM")), listOf("a"))
        a.commit(emptyList(), emptyList())
        File(temp.root, "s").listFiles()!!.forEach { assertFalse(String(it.readBytes(), Charsets.ISO_8859_1).contains("RAHSIA-PADAM")) }
    }

    @Test fun crashBeforeManifestCommitKeepsThePreviousStateAndCleansOrphansLater() {
        val (all, starts) = history(2, 3)
        val a = archive(); a.commit(all, starts)
        val dir = File(temp.root, "s")
        val previous = dir.listFiles()!!.associate { it.name to it.readBytes() }
        a.commit(all + m("x", 9_999), starts)
        // Simulate the crash between writing the new segment and renaming the manifest: the
        // previous generation is on disk as it was, plus the already-written new segment.
        val written = dir.listFiles()!!.filter { it.name !in previous }.associate { it.name to it.readBytes() }
        dir.listFiles()!!.forEach { it.delete() }
        (previous + written).forEach { (name, bytes) -> File(dir, name).writeBytes(bytes) }
        assertEquals(1, written.size)
        val loaded = archive().load()
        assertEquals(all, loaded.messages)
        assertEquals(0, loaded.damagedSessions)
        assertEquals(3, files().size) // orphan from the interrupted commit was removed
    }

    @Test fun oneCorruptSegmentDropsOnlyThatSession() {
        val (all, starts) = history(3, 3)
        archive().commit(all, starts)
        val victim = File(temp.root, "s").listFiles()!!.first { it.name.startsWith("seg-") }
        victim.writeBytes(victim.readBytes().also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() })
        val loaded = archive().load()
        assertEquals(1, loaded.damagedSessions)
        assertEquals(6, loaded.messages.size)
        assertEquals(2, loaded.starts.size)
    }

    @Test fun missingOrCorruptManifestIsRebuiltFromSessionsInChronologicalOrder() {
        val (all, starts) = history(4, 3)
        archive().commit(all, starts)
        File(temp.root, "s/manifest-v2.enc").writeBytes(ByteArray(64) { 7 })
        val loaded = archive().load()
        assertTrue(loaded.rebuilt)
        assertEquals(all, loaded.messages); assertEquals(starts, loaded.starts)
        // The rebuilt state is usable: a following commit writes a valid manifest.
        val next = archive(); next.load(); next.commit(loaded.messages + m("z", 99_999), loaded.starts)
        assertFalse(archive().load().rebuilt)
    }

    @Test fun aFileThatCannotBeDeletedNeverBringsItsTextBack() {
        val dir = File(temp.root, "s")
        fun stuck() = SegmentedArchive(dir, AesGcmArchiveCipher { key }) { false }
        val full = listOf(m("a", 1), m("b", 2), m("c", 3)); val short = full.take(1)
        val a = stuck(); a.commit(full, listOf("a")); a.commit(short, listOf("a"))
        assertEquals("The old generation is emptied", 1, dir.listFiles()!!.count { it.length() == 0L })
        File(dir, "manifest-v2.enc").writeBytes(ByteArray(40))
        assertEquals(short, stuck().load().messages)
        // The emptied name can be needed again.
        val again = stuck(); again.load(); again.commit(full, listOf("a"))
        assertEquals(full, archive().load().messages)
        stuck().run { load(); erase() }
        assertTrue(archive().load().messages.isEmpty())
    }
    @Test fun aRebuildTakesTheGenerationWrittenLastNotTheLongest() {
        val dir = File(temp.root, "s")
        val full = listOf(m("a", 1), m("b", 2)); val short = full.take(1)
        val a = archive(); a.commit(full, listOf("a"))
        val old = dir.listFiles()!!.single { it.name.startsWith("seg-") }; val bytes = old.readBytes()
        a.commit(short, listOf("a"))
        old.writeBytes(bytes); old.setLastModified(System.currentTimeMillis() - 60_000)
        File(dir, "manifest-v2.enc").delete()
        assertEquals(short, archive().load().messages)
    }

    @Test fun blobsCannotBeSwappedBetweenFiles() {
        val (all, starts) = history(2, 2)
        archive().commit(all, starts)
        val segs = File(temp.root, "s").listFiles()!!.filter { it.name.startsWith("seg-") }
        val (x, y) = segs
        val bytes = x.readBytes(); x.writeBytes(y.readBytes()); y.writeBytes(bytes)
        val loaded = archive().load()
        assertEquals(2, loaded.damagedSessions); assertTrue(loaded.messages.isEmpty())
    }

    @Test fun aSaveAfterDamageKeepsTheDamagedFileUntilTheOwnerErasesEverything() {
        val (all, starts) = history(3, 3)
        archive().commit(all, starts)
        val dir = File(temp.root, "s")
        val victim = dir.listFiles()!!.first { it.name.startsWith("seg-") }
        val bytes = victim.readBytes().also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() }
        victim.writeBytes(bytes)
        val a = archive(); val loaded = a.load()
        a.commit(loaded.messages + m("new", 99_999), loaded.starts)
        assertArrayEquals(bytes, File(dir, "damaged-" + victim.name).readBytes())
        val next = archive(); assertEquals("It is reported once, not after every start", 0, next.load().damagedSessions)
        next.commit(emptyList(), emptyList())
        assertTrue("Deleting the last visible conversation is not erasing everything", files().any { it.startsWith("damaged-") })
        next.erase()
        assertEquals(setOf("manifest-v2.enc"), files())
    }

    /** A key store that does not answer: the content is intact, it only cannot be opened now. */
    private class Flaky(private val real: ArchiveCipher) : ArchiveCipher {
        var failures = 0
        override fun seal(plain: ByteArray, aad: ByteArray) = real.seal(plain, aad)
        override fun open(blob: ByteArray, aad: ByteArray): ByteArray {
            if (failures > 0) { failures--; throw java.security.ProviderException("Keystore operation failed") }
            return real.open(blob, aad)
        }
    }

    @Test fun aKeyStoreThatDoesNotAnswerNeverCostsAConversation() {
        val (all, starts) = history(3, 3)
        archive().commit(all, starts)
        val before = files()
        val cipher = Flaky(AesGcmArchiveCipher { key })
        val a = SegmentedArchive(File(temp.root, "s"), cipher)
        cipher.failures = 100
        assertThrows(java.security.ProviderException::class.java) { a.load() }
        assertThrows(IllegalStateException::class.java) { a.commit(listOf(m("x", 1)), listOf("x")) }
        assertEquals("Nothing was replaced", before, files())
        cipher.failures = 1
        val loaded = a.load()
        assertEquals("One hiccup is retried", all, loaded.messages); assertEquals(0, loaded.damagedSessions)
        a.commit(all + m("x", 99_999), starts)
        assertEquals(10, archive().load().messages.size)
    }

    @Test fun aFileThatIsThereButCannotBeOpenedIsNotDamage() {
        val (all, starts) = history(3, 3)
        archive().commit(all, starts)
        val dir = File(temp.root, "s")
        for (name in files()) {
            // Android reports a file that it cannot open just like one that is missing; a directory in its place does the same here.
            val file = File(dir, name); val away = File(temp.root, "away"); assertTrue(file.renameTo(away)); assertTrue(file.mkdir())
            val a = archive()
            assertThrows(java.io.IOException::class.java) { a.load() }
            assertThrows(IllegalStateException::class.java) { a.commit(emptyList(), emptyList()) }
            assertTrue(file.delete()); assertTrue(away.renameTo(file))
            assertEquals(all, a.load().messages); assertEquals(0, a.load().damagedSessions)
        }
    }

    @Test fun messagesBeforeTheFirstBoundaryAreKeptAndDuplicateBoundariesDoNotSplitTwice() {
        val msgs = listOf(m("h", 1), m("a", 2), m("b", 3), m("a", 4))
        archive().commit(msgs, listOf("a", "a"))
        val loaded = archive().load()
        assertEquals(msgs, loaded.messages); assertEquals(listOf("a"), loaded.starts)
    }

    @Test fun largeHistoryCommitIsIncrementalAndBounded() {
        val (all, starts) = history(300, 20) // 6,000 messages
        val full0 = System.nanoTime()
        val a = archive(); a.commit(all, starts)
        val fullMs = (System.nanoTime() - full0) / 1_000_000.0
        val t0 = System.nanoTime()
        repeat(20) { i -> a.commit(all + m("n$i", 10_000_000L + i), starts) }
        val perCommitMs = (System.nanoTime() - t0) / 20 / 1_000_000.0
        println("full write of 6000 messages: %.2f ms; incremental commit: %.2f ms".format(fullMs, perCommitMs))
        assertTrue("incremental commit should stay far below a full rewrite: $perCommitMs ms", perCommitMs < 400)
        assertEquals(301, files().size)
    }
}
