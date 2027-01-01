package my.aksara.nativeapp.feature.dashboard

import my.aksara.nativeapp.core.design.localizedUiStatus
import my.aksara.nativeapp.feature.update.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class IntegratedActivityTest {
    private fun read(channel:String,title:String="",ongoing:Boolean=true,playing:Boolean?=null,progress:Int=0,max:Int=0,indeterminate:Boolean=false)=
        integratedActivity(IntegratedStatus(channel,title,ongoing,playing,progress,max,indeterminate))

    @Test fun everyChannelBelongsToADashboardModule() {
        for(channel in integratedChannelIds) {
            val activity=read(channel,playing=true.takeIf{channel !in setOf("exports","status","mochy_download")})!!
            assertTrue(channel,DashboardModules.all.any{it.id==activity.module&&activity.label.startsWith(it.primary)})
        }
    }

    @Test fun playbackNamesTheTrackAndEndsWithIt() {
        val playing=read("mochy_playback","Song",playing=true)!!
        assertEquals("Mochy" to "Playing · Song",playing.label to playing.status)
        assertNull(playing.progress)
        assertNull(read("mochy_playback","Song",playing=false))
        assertNull("the player's service without a session is not playback",read("mochy_playback","Music player"))
        assertEquals("Playing · Video",read("newpipe","Video",playing=true)!!.status)
        assertEquals("Dimainkan · Song",localizedUiStatus(playing.status,true))
    }

    @Test fun lyricsAreAskedForOnceAndOnlyWhileTheSongPlays() {
        val words=SongLyrics();var asked=0
        fun read(song:String?,playing:Boolean,answeredFor:String?=null,lrc:String?=null)=words.of(song,playing,answeredFor,lrc){asked++}.map{it.text}
        assertTrue(read(null,true).isEmpty());assertTrue(read("a",false).isEmpty())
        assertEquals("not for a paused or unknown song",0,asked)
        read("a",true);read("a",true)
        assertEquals(1,asked)
        assertEquals(listOf("Hello"),read("a",true,"a","[00:01.00]Hello"))
        assertTrue("never the words of the song before",read("b",true,"a","[00:01.00]Hello").isEmpty())
        assertEquals(2,asked)
        assertTrue("a song without timed words",read("b",true,"b","").isEmpty())
        assertEquals(2,asked)
    }

    @Test fun theBeatOfASongIsAskedForOnceAndNeverLeftOverForTheNext() {
        val beats=SongBeats();var asked=0;var readings=0
        val beat=my.aksara.nativeapp.feature.sara.SongBeat(IntArray(0),IntArray(0),FloatArray(0),FloatArray(5))
        fun read(song:String?,playing:Boolean,answeredFor:String?=null,known:Boolean=true,seconds:Int=150)=beats.of(song,playing,answeredFor,seconds,{readings++;beat.takeIf{known}}){asked++}
        assertNull(read(null,true));assertNull(read("a",false));assertEquals(0,asked)
        read("a",true);read("a",true);assertEquals(1,asked)
        assertSame(beat,read("a",true,"a"));assertSame("a paused song keeps it",beat,read("a",false,"a"));assertEquals("read once",1,readings)
        read("a",true,"a",seconds=212);read("a",true,"a",seconds=212);assertEquals("all of the song, when Mochy has read it",2,readings)
        assertNull("never the beat of the song before",read("b",true,"a"));assertEquals(2,asked)
        assertNull("a song that could not be read",read("b",true,"b",false));assertEquals(2,asked)
    }

    @Test fun musicPausedAMomentAgoStaysSoItCanGoOn() {
        val paused=PausedMedia(20_000)
        assertFalse("never played here",paused.held("mochy_playback",false,1_000))
        assertFalse(paused.held("mochy_playback",true,2_000))
        assertTrue(paused.held("mochy_playback",false,3_000))
        assertFalse(paused.held("mochy_playback",false,22_001))
        val held=integratedActivity(IntegratedStatus("mochy_playback","Song",false,false),held=true)!!
        assertEquals("Paused · Song",held.status)
        assertFalse(held.media!!.playing)
    }

    @Test fun completionIsSaidOnlyWhenTheAppReportsIt() {
        val work=listOf(read("newpipe","Downloading")!!)
        val quiet=WorkCompletions(showMs=4_000,waitMs=3_000)
        assertTrue(quiet.apply(work,mapOf("Stream Downloads" to 500L),1_000,1_000).isEmpty())
        assertTrue("an older notice is not this download",quiet.apply(emptyList(),mapOf("Stream Downloads" to 500L),2_000,2_000).isEmpty())
        assertTrue(quiet.apply(emptyList(),emptyMap(),9_000,9_000).isEmpty())
        val done=WorkCompletions(showMs=4_000,waitMs=3_000)
        done.apply(work,emptyMap(),1_000,1_000)
        val message=done.apply(emptyList(),mapOf("Stream Downloads" to 1_800L),2_000,2_000).single()
        assertEquals("Download complete" to true,message.status to message.finished)
        assertEquals(1,done.apply(emptyList(),mapOf("Stream Downloads" to 1_800L),5_000,5_000).size)
        assertTrue(done.apply(emptyList(),mapOf("Stream Downloads" to 1_800L),6_000,6_000).isEmpty())
    }

    @Test fun measuredWorkShowsItsRealProgressAndUnmeasuredWorkShowsNone() {
        assertEquals(42,read("exports",progress=420,max=1000)!!.progress!!.percent)
        assertNull(read("exports",max=1000,indeterminate=true)!!.progress)
        val download=read("newpipe","Downloading")!!
        assertEquals("Stream Downloads" to "Downloading",download.label to download.status)
        assertNull(download.progress)
    }

    @Test fun aFinishedExportOrANoticeIsNotWork() {
        assertNull(read("exports","Done",ongoing=false))
        assertNull(read("newpipeNewStreams"))
        assertNull(read("mochy_playback_errors"))
    }

    @Test fun protectionIsAnnouncedAndThenStepsAside() {
        val on=listOf(read("status")!!)
        val announcements=BackgroundAnnouncements(6_000)
        assertFalse(announcements.apply(on,1_000).single().background)
        assertFalse(announcements.apply(on,6_999).single().background)
        assertTrue(announcements.apply(on,7_000).single().background)
        assertTrue(announcements.apply(emptyList(),8_000).isEmpty())
        assertFalse("switched on again",announcements.apply(on,9_000).single().background)
        assertFalse(announcements.apply(listOf(read("exports")!!),90_000).single().background)
    }

    @Test fun anUpdateShowsWorkAndOpensItsPage() {
        val release=UpdateMetadata.parse(org.json.JSONObject().put("schema",1).put("releaseName","Fixture Release").put("applicationId","fixture.package")
            .put("versionCode",2).put("versionName","fixture").put("certificateSha256","a".repeat(64))
            .put("apk",org.json.JSONObject().put("asset","Fixture.apk").put("bytes",200).put("sha256","b".repeat(64)))
            .put("abis",org.json.JSONArray(listOf("arm64-v8a"))).put("minSdk",31).put("notes",org.json.JSONArray()).put("commit","0".repeat(40)).toString(),
            "https://fixture.invalid/Fixture.apk".toHttpUrl())
        val downloading=updateActivity(UpdateState.Downloading(release,received=50))!!
        assertEquals(Triple("Update","Downloading","settings:Update"),Triple(downloading.label,downloading.status,downloading.page))
        assertEquals(25,downloading.progress!!.percent)
        for(state in listOf(UpdateState.Checking,UpdateState.Verifying(release),UpdateState.NeedsPermission(release),UpdateState.Installing(release),UpdateState.Installing(release,awaitingUser=true))) {
            val status=updateActivity(state)!!.status
            assertNotEquals("Malay: $status",status,localizedUiStatus(status,true))
        }
        for(state in listOf(UpdateState.Idle,UpdateState.NoRelease,UpdateState.UpToDate(release),UpdateState.Available(release),UpdateState.Installed(release),UpdateState.Failed(UpdateProblem.NETWORK,release)))
            assertNull(updateActivity(state))
    }

    @Test fun anAppShowsWhatGoesOnElsewhereAndNotItself() {
        assertTrue(shownInside("browser","mochy_playback"))
        assertFalse(shownInside("music","mochy_playback"))
        assertFalse(shownInside("music","mochy_download"))
        assertTrue(shownInside("music","newpipe"))
        // Aksara's answer and the book that is read aloud belong to none of the apps.
        assertTrue(shownInside("editor","aksara_chat_runtime"))
        assertTrue(shownInside("streaming","aksara_book"))
        // A firewall that is on, and a notice, are no work to show.
        assertFalse(shownInside("browser","status"))
        assertFalse(shownInside("browser","something_else"))
        assertFalse(shownInside("browser",null))
    }
    @Test fun theIslandStandsAboveTheTitle() {
        assertEquals(RoomAbove(120,0),roomAbove(80,true,120))
        assertEquals(RoomAbove(0,120),roomAbove(0,true,120))
        assertEquals(RoomAbove(0,0),roomAbove(0,false,120))
        assertEquals(RoomAbove(0,0),roomAbove(80,true,0))
    }
}
