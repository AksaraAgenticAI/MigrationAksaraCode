package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class LinuxFilePolicyTest {
    @Test fun preservesUsefulFileExtensions() {
        assertEquals("about_you.py", LinuxFileNames.safeName("about_you.py"))
        assertEquals("About_You_00-02.mp3", LinuxFileNames.safeName("About_You_00-02.mp3"))
    }

    @Test fun stripsTraversalAndControlCharacters() {
        assertEquals("private.key", LinuxFileNames.safeName("../../private.key"))
        assertEquals("run.py", LinuxFileNames.safeName("C:\\Users\\any\\run.py"))
        assertEquals("a_b.txt", LinuxFileNames.safeName("a\nb.txt"))
        assertEquals("imported-file", LinuxFileNames.safeName("..."))
        assertEquals("imported-file", LinuxFileNames.safeName(null))
    }

    @Test fun duplicatesNeverOverwritePreviousImport() {
        assertEquals("song.mp3", LinuxFileNames.numbered("song.mp3", 0))
        assertEquals("song-1.mp3", LinuxFileNames.numbered("song.mp3", 1))
        assertEquals("script-1", LinuxFileNames.numbered("script", 1))
    }

    @Test fun aNameIsPublishedOnceAndTheFirstContentStays() {
        val dir = java.nio.file.Files.createTempDirectory("publish-once").toFile()
        try {
            val target = java.io.File(dir, "decision.json")
            fun offer(text: String): Boolean {
                val temp = java.io.File.createTempFile(".offer-", ".tmp", dir).apply { writeText(text) }
                return LinuxPublishOnce.publish(temp, target).also { temp.delete() }
            }
            assertTrue(offer("deny"))
            assertFalse(offer("once"))
            assertEquals("deny", target.readText())
            assertEquals(listOf("decision.json"), dir.list()!!.toList())
            // A dangling link occupies the name as well; it is neither followed nor replaced.
            val taken = java.io.File(dir, "taken")
            java.nio.file.Files.createSymbolicLink(taken.toPath(), java.io.File(dir, "missing").toPath())
            val temp = java.io.File(dir, "t").apply { writeText("x") }
            assertFalse(LinuxPublishOnce.publish(temp, taken))
            assertFalse(java.io.File(dir, "missing").exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun onlyOneOfManySimultaneousDecisionsIsPublished() {
        val dir = java.nio.file.Files.createTempDirectory("publish-race").toFile()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        try {
            val target = java.io.File(dir, "decision.json")
            val start = java.util.concurrent.CountDownLatch(1)
            val results = (0 until 32).map { n ->
                val temp = java.io.File(dir, "t$n").apply { writeText("$n") }
                pool.submit<Pair<Int, Boolean>> { start.await(); n to LinuxPublishOnce.publish(temp, target) }
            }
            start.countDown()
            val won = results.map { it.get() }.filter { it.second }
            assertEquals(1, won.size)
            assertEquals("${won.single().first}", target.readText())
        } finally { pool.shutdownNow(); dir.deleteRecursively() }
    }
}
