package my.aksara.nativeapp.feature.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.random.Random
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.writing.WritingDocument
import my.aksara.nativeapp.feature.writing.WritingSheet
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupTest {
    @get:Rule val folder=TemporaryFolder()
    private val phrase="kucing oren suka hujan"
    private fun seal(bytes:ByteArray,key:BackupKey=BackupKey.create(phrase,1000)):ByteArray=ByteArrayOutputStream().also{out->key.seal(out).use{it.write(bytes)}}.toByteArray()
    private fun open(file:ByteArray,with:String=phrase):ByteArray=BackupKey.of(with,ByteArrayInputStream(file)).open(ByteArrayInputStream(file)).use{it.readBytes()}
    private fun problem(work:()->Unit):BackupProblem?=try{work();null}catch(e:BackupException){e.problem}

    @Test fun everySizeComesBackWhole() {
        for(size in listOf(0,1,65535,65536,65537,131072,200_000)){val bytes=Random(size).nextBytes(size);assertArrayEquals("$size",bytes,open(seal(bytes)))}
    }
    @Test fun theFileShowsNothingOfItsContent() {
        val file=seal("resepi sambal nenek".repeat(50).toByteArray())
        assertFalse(String(file,Charsets.ISO_8859_1).contains("sambal"))
        assertFalse(seal(ByteArray(100)).contentEquals(seal(ByteArray(100))))
    }
    @Test fun aWrongPassphraseADamagedFileAndAnotherFileAreToldApart() {
        val file=seal(Random(1).nextBytes(150_000))
        assertEquals(BackupProblem.WRONG_PASSPHRASE,problem{open(file,"kucing oren suka hujaN")})
        assertEquals(BackupProblem.DAMAGED,problem{open(file.clone().also{it[100_000]=(it[100_000]+1).toByte()})})
        assertEquals(BackupProblem.NOT_A_BACKUP,problem{open("PK..not a backup, only some text here".toByteArray())})
        assertEquals(BackupProblem.NOT_A_BACKUP,problem{open(ByteArray(3))})
        assertEquals(BackupProblem.NEWER_VERSION,problem{open(file.clone().also{it[8]=2})})
        assertEquals(BackupProblem.DAMAGED,problem{open(file.clone().also{it[9]=127})})
    }
    @Test fun aCutLongerOrReorderedFileIsRefused() {
        val file=seal(Random(2).nextBytes(65536*3));val head=29;val piece=65536+16
        for(cut in listOf(file.size-1,head+piece,head+piece*2,head))assertNotNull("$cut",problem{open(file.copyOf(cut))})
        // What is left is shorter than a seal: nothing, one byte, and one byte less than a seal.
        for(cut in listOf(head,head+1,head+15,head+piece+1,head+piece+15))assertEquals("$cut",BackupProblem.DAMAGED,problem{open(file.copyOf(cut))})
        assertNotNull(problem{open(file+byteArrayOf(0))})
        val swapped=file.clone();System.arraycopy(file,head,swapped,head+piece,piece);System.arraycopy(file,head+piece,swapped,head,piece)
        assertNotNull(problem{open(swapped)})
    }
    @Test fun composedAndDecomposedLettersAreTheSamePassphrase() {
        assertArrayEquals(byteArrayOf(7),open(seal(byteArrayOf(7),BackupKey.create("caf\u00e9 pagi hari",1000)),"cafe\u0301 pagi hari"))
    }
    @Test fun aShortPassphraseIsRefused() {assertThrows(IllegalArgumentException::class.java){BackupKey.create("pendek",1000)}}

    private fun message(id:String,at:Long,text:String="teks $id")=Message(id,if(at%2==0L)"assistant" else "user",text,at)
    private fun document(title:String)=WritingDocument(UUID.randomUUID().toString(),title,listOf(WritingSheet("isi $title")),created=1,updated=2)
    private fun full():Pair<BackupContent,(String)->File> {
        val note=UUID.randomUUID().toString()
        val files=mapOf("voice/$note.json" to """{"createdAt":5,"transcript":"hai"}""".toByteArray(),"voice/$note.m4a" to Random(3).nextBytes(90_000),"files/avatar.jpg" to Random(4).nextBytes(500))
        files.forEach{(name,bytes)->File(folder.root,name.replace('/','_')).writeBytes(bytes)}
        return BackupContent(1234,BackupPart.entries.toSet(),listOf(listOf(message("a",1),message("b",2)),listOf(message("c",3))),
            SessionMarks(listOf("c"),mapOf("a" to "Nama")),listOf(PendingDraft("p","draf",9)),
            SavedConversationContext(memoryNotes="Fakta: suka => kopi",learning=LearningLedger(skills=listOf(SkillRecord("kod","tulis test")))),
            listOf(document("satu"),document("dua")),mapOf("aksara_appearance_v1" to mapOf("theme" to "dark","sound_effects" to false),BackupSettings.PUZZLES to mapOf("solved" to setOf("s1","m2"),"small.id" to "s3","small.moves" to "0,1,0,2;".repeat(80).dropLast(1))),files.keys) to {name->File(folder.root,name.replace('/','_'))}
    }
    private fun zip(content:BackupContent,file:(String)->File)=ByteArrayOutputStream().also{BackupArchive.write(content,it,file)}.toByteArray()

    @Test fun everythingInABackupComesBack() {
        val (content,file)=full();val restored=mutableMapOf<String,ByteArray>()
        val sealed=seal(zip(content,file))
        val again=BackupArchive.read(BackupKey.of(phrase,ByteArrayInputStream(sealed)).open(ByteArrayInputStream(sealed)),{name,input->restored[name]=input.readBytes()})
        assertEquals(content,again)
        content.files.forEach{assertArrayEquals(it,file(it).readBytes(),restored[it])}
        assertEquals(1,again.voiceNotes);assertEquals(1,again.notes)
    }
    @Test fun legacyArchiveRetiresVideoAndSwatchSettingsButPreservesSupportedContentAndMedia() {
        val (content,file)=full()
        val appearance=content.settings.getValue("aksara_appearance_v1")
        // An actual schema-1 archive with the old appearance keys and video media;
        // preserve the opaque media bytes, but never re-enable a retired in-app renderer.
        val video="files/wallpaper-video.mp4"
        val poster="files/wallpaper-video.jpg"
        val videoFile=folder.newFile("legacy-video").apply{writeBytes(Random(13).nextBytes(2048))}
        val posterFile=folder.newFile("legacy-poster").apply{writeBytes(Random(14).nextBytes(128))}
        val legacy=content.copy(settings=content.settings+("aksara_appearance_v1" to
            (appearance+mapOf("video_width" to 720,"video_height" to 1280,
                "custom_icon_ink" to true,"custom_font_ink" to true,"icon" to "F4F7FB","accent" to "79B9EF"))),
            files=content.files+video+poster)
        val source:(String)->File={name->when(name){video->videoFile;poster->posterFile;else->file(name)}}
        val sealed=seal(zip(legacy,source))
        val restored=mutableMapOf<String,ByteArray>()
        val read=BackupArchive.read(BackupKey.of(phrase,ByteArrayInputStream(sealed)).open(ByteArrayInputStream(sealed)),
            {name,input->restored[name]=input.readBytes()})
        assertEquals(legacy.copy(settings=content.settings),read)
        legacy.files.forEach{assertArrayEquals(it,source(it).readBytes(),restored[it])}
        val restoredAppearance=read.settings.getValue("aksara_appearance_v1")
        for(key in listOf("video_width","video_height","custom_icon_ink","custom_font_ink","icon","accent"))
            assertFalse("Retired setting restored: $key",restoredAppearance.containsKey(key))
        assertEquals("dark",restoredAppearance["theme"])
        assertEquals(false,restoredAppearance["sound_effects"])
    }

    @Test fun metadataPreviewAuthenticatesEveryPieceWithoutRetainingMessages() {
        val (content,file)=full()
        val long=content.copy(sessions=listOf(listOf(message("x",1,"escaped \" braces { } and \n Unicode 🐈".repeat(2000)))))
        val bytes=zip(long,file);val key=BackupKey.create(phrase,1000);val encrypted=seal(bytes,key)
        val fingerprint=BackupArchive.write(long,java.io.OutputStream.nullOutputStream(),file)
        assertEquals(long.preview().copy(fingerprint=fingerprint),BackupArchive.preview(key.open(ByteArrayInputStream(encrypted))))
        assertEquals(long,BackupArchive.read(key.open(ByteArrayInputStream(encrypted))))
        val changed=long.copy(sessions=listOf(listOf(message("x",1,"different payload"))))
        val altered=BackupArchive.preview(ByteArrayInputStream(zip(changed,file)))
        assertEquals(long.preview(),altered.copy(fingerprint=""))
        assertNotEquals(fingerprint,altered.fingerprint)
        assertNotNull(problem{BackupArchive.preview(key.open(ByteArrayInputStream(encrypted.copyOf(encrypted.size-1))))})
    }
    @Test fun stagingKeysAreIndependentAndAuthenticateTheirFile() {
        val bytes=Random(10).nextBytes(200_000)
        val first=BackupKey.ephemeral();val second=BackupKey.ephemeral()
        val sealed=seal(bytes,first)
        assertArrayEquals(bytes,first.open(ByteArrayInputStream(sealed)).use{it.readBytes()})
        assertNotNull(problem{second.open(ByteArrayInputStream(sealed))})
        assertNotNull(problem{first.open(ByteArrayInputStream(sealed.copyOf(sealed.size-1))).use{it.readBytes()}})
    }
    @Test fun streamingRowsRejectTruncationAndTrailingComma() {
        fun archive(rows:String):ByteArray=ByteArrayOutputStream().also{out->
            java.util.zip.ZipOutputStream(out).use{zip->
                for((name,value) in listOf("backup.json" to """{"schema":1,"created":1,"parts":["CHAT"]}""","chat/000000.json" to rows,"end.json" to "{}")){
                    zip.putNextEntry(java.util.zip.ZipEntry(name));zip.write(value.toByteArray());zip.closeEntry()
                }
            }
        }.toByteArray()
        val row=MessageCodec.encode(message("a",1)).toString()
        for(bad in listOf("[$row,]","[$row","[$row]x","[{}]")){
            assertEquals(BackupProblem.DAMAGED,problem{BackupArchive.preview(ByteArrayInputStream(archive(bad)))})
        }
        assertEquals(listOf(1),BackupArchive.preview(ByteArrayInputStream(archive("[$row]"))).sessionSizes)
    }

    @Test fun aBackupThatStoppedHalfWayIsRefusedEvenWithTheRightPassphrase() {
        val out=ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use{it.putNextEntry(java.util.zip.ZipEntry("backup.json"));it.write("""{"schema":1,"created":1,"parts":["CHAT"]}""".toByteArray());it.closeEntry()}
        assertEquals(BackupProblem.DAMAGED,problem{BackupArchive.read(ByteArrayInputStream(out.toByteArray()))})
        assertEquals(BackupProblem.DAMAGED,problem{BackupArchive.read(ByteArrayInputStream("bukan arkib".toByteArray()))})
    }
    @Test fun aNameThatLeavesItsFolderIsNeverAFile() {
        for(name in listOf("voice/../../x.json","voice/x.json","files/../databases/x","/etc/passwd","voice/"+UUID.randomUUID()+".exe","voice/"+UUID.randomUUID().toString().uppercase()+".json"))assertFalse(name,BackupArchive.isFile(name))
        assertTrue(BackupArchive.isFile("voice/"+UUID.randomUUID()+".m4a"))
    }
    @Test fun onlyKnownSettingsOfTheRightTypeAreTaken() {
        val json=org.json.JSONObject("""{"aksara_appearance_v1":{"theme":5,"language":"ms","secret":"x"},"aksara_vault":{"key":"y"},"aksara_writing":{"sound":"yes"}}""")
        assertEquals(mapOf("aksara_appearance_v1" to mapOf<String,Any>("language" to "ms")),BackupSettings.decode(json))
        val puzzles=org.json.JSONObject("""{"aksara_puzzles":{"solved":["a","b"],"small.id":"s","small.moves":7,"other":"x"}}""")
        assertEquals(mapOf(BackupSettings.PUZZLES to mapOf("solved" to setOf("a","b"),"small.id" to "s")),BackupSettings.decode(puzzles))
        for(damaged in listOf("\"a\"","[1]","[\"${"x".repeat(101)}\"]"))
            assertTrue(damaged,BackupSettings.decode(org.json.JSONObject("""{"aksara_puzzles":{"solved":$damaged}}""")).isEmpty())
        // Consent, credentials and connections are chosen again, never carried over.
        val names=BackupSettings.stores.flatMap{(store,keys)->listOf(store)+keys.keys}.joinToString(" ").replace("color_tokens_v2","").lowercase()
        for(word in listOf("vault","token","secret","consent","sharing","connector","provider","fallback"))assertFalse(word,names.contains(word))
    }

    @Test fun mergingAddsOnlyConversationsThisPhoneDoesNotHave() {
        val phone=listOf(listOf(message("b",20),message("b2",21)),listOf(message("d",40)))
        val backup=listOf(listOf(message("a",10)),listOf(message("b",20)),listOf(message("c",30)),listOf(message("x",35),message("d",40)),listOf(message("e",50)))
        assertEquals(listOf("a","b","c","x","d","e"),BackupMerge.sessions(phone,backup).map{it.first().id})
        assertEquals(phone[0],BackupMerge.sessions(phone,backup)[1])
        assertEquals(backup,BackupMerge.sessions(emptyList(),backup));assertEquals(phone,BackupMerge.sessions(phone,emptyList()))
    }
    @Test fun aConversationThatBothHaveIsCompletedInsteadOfSkipped() {
        val phone=listOf(listOf(message("a",10),message("b",20),message("z",90)),listOf(message("k",95)))
        val backup=listOf(listOf(message("a",10),message("b",20),message("c",30),message("d",40)),listOf(message("k",95),message("c",30)))
        val merged=BackupMerge.sessions(phone,backup).map{session->session.map{it.id}}
        assertEquals(listOf(listOf("a","b","c","d","z"),listOf("k")),merged)
        assertEquals("Merging again adds nothing",merged,BackupMerge.sessions(BackupMerge.sessions(phone,backup),backup).map{session->session.map{it.id}})
    }
    @Test fun namesAndPinsOfThisPhoneStay() {
        val merged=BackupMerge.marks(SessionMarks(listOf("b"),mapOf("b" to "sini")),SessionMarks(listOf("a","b","z"),mapOf("a" to "sana","b" to "lain")),setOf("a"))
        assertEquals(SessionMarks(listOf("b","a"),mapOf("a" to "sana","b" to "sini")),merged)
    }
    @Test fun chatDraftsStayWithinTheirLimitAndThisPhonesComeFirst() {
        val phone=(1..18).map{PendingDraft("p$it","teks $it",it.toLong())}
        val merged=BackupMerge.pending(phone,listOf(PendingDraft("p1","lain",1),PendingDraft("x","teks 2",1))+(1..5).map{PendingDraft("b$it","baharu $it",1)})
        assertEquals(OfflineDraftPolicy.MAX_COUNT,merged.size);assertTrue(merged.containsAll(phone))
    }
    @Test fun memoryKeepsWhatThisPhoneKnowsAndForgot() {
        fun line(topic:String,value:String)="[Pengetahuan pengguna] $topic => $value"
        val phone=SavedConversationContext(memoryNotes=line("kopi kegemaran","latte"),
            learning=LearningLedger(factStamps=listOf(FactStamp("nama kucing",2,5,forgotten=true))))
        val backup=SavedConversationContext(memoryNotes=listOf(line("kopi kegemaran","espresso"),line("nama kucing","Oren"),line("bandar kelahiran","Ipoh")).joinToString("\n"))
        val merged=BackupMerge.memory(phone,backup).memoryNotes
        assertTrue(merged,merged.contains("latte")&&merged.contains("Ipoh"));assertFalse(merged,merged.contains("espresso")||merged.contains("Oren"))
        val off=phone.copy(memoryEnabled=false);assertEquals(off,BackupMerge.memory(off,backup))
    }
    @Test fun aSummaryWithoutItsConversationIsDropped() {
        val saved=SavedConversationContext(sessionFirstId="a",summary="ringkasan",summarizedThrough=3)
        assertEquals("ringkasan",BackupMerge.replaced(saved,listOf(message("a",1))).summary)
        assertEquals("",BackupMerge.replaced(saved,listOf(message("b",1))).summary)
    }
}
