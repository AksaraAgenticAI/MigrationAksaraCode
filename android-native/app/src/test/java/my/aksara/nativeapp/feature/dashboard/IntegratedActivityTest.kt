package my.aksara.nativeapp.feature.dashboard

import my.aksara.nativeapp.core.design.localizedUiStatus
import my.aksara.nativeapp.feature.hikes.HikeSessionState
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

    @Test fun aHikeShowsWhatItIsDoing() {
        assertNull(hikeActivity(HikeSessionState()))
        assertNull(hikeActivity(HikeSessionState(recoverable=true)))
        assertEquals("Recording hike · 1.2 km",hikeActivity(HikeSessionState(recording=true,distance=1_200.0))!!.status)
        assertEquals("Hike paused · 900 m",hikeActivity(HikeSessionState(recording=true,paused=true,distance=900.0))!!.status)
        val following=hikeActivity(HikeSessionState(following=HikeSessionState.Following("a","Ridge",4_000.0,along=1_000.0)))!!
        assertEquals("Following trail · 3.0 km",following.status)
        assertEquals(25,following.progress!!.percent)
        assertEquals("maps",following.module)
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
}
