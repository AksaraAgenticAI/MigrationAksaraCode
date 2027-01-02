package my.aksara.nativeapp.core.storage

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LeftoverFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val started = 1_800_000_000_000L
    private val names = listOf("voice-note-1.m4a", "aksara-document-1.pdf", "native-ocr-1.pdf", "agent-out-1.txt", "agent-err-1.txt", "restore-1.aksara")
    private fun make(name: String, at: Long) = File(folder.root, name).apply { parentFile!!.mkdirs(); writeText("private"); setLastModified(at) }
    private fun left() = folder.root.walkTopDown().filter { it.isFile }.map { it.relativeTo(folder.root).path }.toSortedSet()

    @Test fun whatAnEndedProcessLeftBehindIsDeletedAndCurrentWorkStays() {
        names.forEach { make(it, started - 60_000) }
        make("aksara-document-2.pdf", started + 1_000)
        make("camera/Photo-new.jpg", started - 60_000)
        make("camera/Photo-old.jpg", started - 2 * 24 * 60 * 60 * 1000L)
        make("gutenberg-covers/1.jpg", started - 60_000)
        LeftoverFiles.clear(folder.root, started)
        assertEquals(sortedSetOf("aksara-document-2.pdf", "camera/Photo-new.jpg", "gutenberg-covers/1.jpg"), left())
    }

    @Test fun deletingTheDataTakesEveryWorkingCopy() {
        names.forEach { make(it, started + 1_000) }
        make("camera/Photo-new.jpg", started + 1_000)
        make("gutenberg-covers/1.jpg", started)
        LeftoverFiles.erase(folder.root)
        assertEquals(sortedSetOf("gutenberg-covers/1.jpg"), left())
    }

    @Test fun filesMadeInAChatEndWithItAndALinkNeverLeadsOutside() {
        make("files/autonomous-artifacts/a/output.pdf", started)
        make("files/autonomous-journal/a.json", started)
        make("files/autonomous-projects/a/plan.json", started)
        make("files/studio-v2/history.json", started)
        make("private/research-project-a.enc", started)
        make("private/sessions-v2/index.enc", started)
        make("elsewhere/kept.txt", started)
        java.nio.file.Files.createSymbolicLink(File(folder.root, "files/autonomous-projects/a/link").toPath(), File(folder.root, "elsewhere").toPath())
        LeftoverFiles.eraseMadeInChat(File(folder.root, "files"), File(folder.root, "private"))
        assertEquals(sortedSetOf("files/studio-v2/history.json", "private/sessions-v2/index.enc", "elsewhere/kept.txt"), left())
    }

    @Test fun deletedSessionRemovesOnlyOwnedTaskFiles() {
        val id = java.util.UUID.randomUUID().toString()
        val shared = java.util.UUID.randomUUID().toString()
        val child = java.util.UUID.randomUUID().toString()
        make("files/autonomous-artifacts/$id/output", started)
        make("files/autonomous-artifacts/$child/result", started)
        make("files/autonomous-artifacts/$shared/result", started)
        make("files/autonomous-journal/$id.stage.bak", started)
        make("files/autonomous-projects/$id/project.json", started)
        File(folder.root,"files/autonomous-projects/$id/project.json").writeText(
            """{"receipts":{"one":{"artifactId":"$child"},"two":{"artifactId":"$shared"}}}""")
        make("private/research-project-$id-step.enc", started)
        make("private/research-checkpoint-v1.enc", started)
        make("saved/copy", started)
        java.nio.file.Files.createSymbolicLink(File(folder.root,"files/autonomous-artifacts/$id/link").toPath(),File(folder.root,"saved").toPath())
        repeat(2) {
            LeftoverFiles.eraseSession(File(folder.root,"files"),File(folder.root,"private"),setOf(id,shared,"../saved"),setOf(shared))
        }
        assertEquals(sortedSetOf("files/autonomous-artifacts/$shared/result","private/research-checkpoint-v1.enc","saved/copy"),left())
    }
}
