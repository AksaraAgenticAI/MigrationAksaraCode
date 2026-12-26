package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.test.runTest
import my.aksara.nativeapp.core.network.NativeActionSchema
import my.aksara.nativeapp.feature.dashboard.queueHas
import org.junit.Assert.*
import org.junit.Test

class MediaRemoteTest {
    private val english:(String,String)->String={en,_->en}
    private fun player(name:String,start:IslandMedia,answers:Boolean=true):Pair<RemotePlayer,()->IslandMedia> {
        var media=start
        fun set(next:IslandMedia){if(answers)media=next}
        val controls=IslandMediaControls(null,{set(media.copy(playing=!media.playing))},{set(media.copy(title="Before"))},
            {set(media.copy(title="After"))},{set(media.movedTo(it,0))})
        return RemotePlayer(name,controls){media} to {media}
    }
    private val song=IslandMedia("Song","Singer",playing=true,durationMs=200_000,positionMs=60_000,canPrevious=true,canNext=true,canSeek=true)
    private suspend fun run(command:String,vararg players:RemotePlayer)=MediaRemote.run(command,players.toList(),english,{0L})

    @Test fun itPressesTheButtonsOfThePlayerThatPlays()=runTest {
        val (paused,pausedNow)=player("Stream",song.copy(title="Video",playing=false));val (playing,now)=player("Mochy",song)
        assertEquals("**Song**\nSinger\n\nPlaying · Mochy · 03:20",run("now",paused,playing).text)
        assertTrue(run("pause",paused,playing).text.contains("Paused · Mochy"));assertFalse(now().playing)
        assertTrue(run("play",playing).done);assertTrue(now().playing)
        assertTrue(run("next",paused,playing).text.startsWith("**After**"));assertTrue(run("previous",playing).text.startsWith("**Before**"))
        assertTrue("a jump says where it went",run("+30",playing).text.endsWith(" · 01:30 / 03:20"));assertEquals(90_000L,now().position(0));run("-500",playing);assertEquals(0L,now().position(0))
        assertEquals("the other player is left alone","Video",pausedNow().title)
    }
    @Test fun itNeverClaimsWhatThePlayerDidNotDo()=runTest {
        assertFalse(run("pause").done)
        val (silent,_)=player("Mochy",song,answers=false)
        for(command in listOf("pause","next","previous","+30")){val out=run(command,silent);assertFalse(command,out.done);assertTrue(out.text.contains("did not confirm"))}
        val (single,_)=player("Stream",song.copy(canNext=false,canPrevious=false,canSeek=false))
        for(command in listOf("next","previous","-10"))assertFalse(command,run(command,single).done)
    }
    @Test fun aTitleCannotBringMarkup() {
        val text=MediaRemote.described("Mochy",song.copy(title="[tap](https://x.example)\n# Big"),english)
        assertFalse(text.contains("](")||text.contains("\n#"))
    }
    @Test fun aSingleVideoHasNoNext() {
        assertEquals(false,queueHas(listOf(0L),0,true));assertEquals(true,queueHas(listOf(3L,4L),3,true))
        assertEquals(false,queueHas(listOf(3L,4L),3,false));assertNull(queueHas(null,0,true));assertNull(queueHas(listOf(1L),9,true))
    }
    @Test fun onlyTheClosedSetOfCommandsIsAccepted() {
        for(ok in listOf("now","play","pause","next","previous","+30","-10"))assertTrue(ok,NativeActionSchema.validPrompt("media.control",ok))
        for(no in listOf("","30","+0","+99999","play Hotel California","next\n"))assertFalse(no,NativeActionSchema.validPrompt("media.control",no))
        assertFalse("media.control" in SemanticNativeActions.allowedHandoffActions("jeda lagu"))
        assertTrue("media.control" in SemanticNativeActions.allowedHandoffActions("jeda lagu",SemanticNativeActions.Offer(player=true)))
    }
    private fun said(words:String?)=object:MediaRemote.Refusal{override fun words()=words}
    @Test fun aSongCountsOnlyOnceMochyPlaysIt()=runTest {
        var now:IslandMedia?=null
        val closed=RemotePlayer("Mochy",IslandMediaControls(null,{},{},{},{})){now}
        val started=MediaRemote.start(closed,said(null),english,{0L}){now=song}
        assertTrue(started.done);assertEquals("**Song**\nSinger\n\nPlaying · Mochy · 03:20",started.text)
        // The song that already played goes on while Mochy looks: that is not an answer.
        val late=MediaRemote.start(closed,said(null),english,{0L}){}
        assertFalse(late.done);assertTrue(late.text.contains("did not start"))
        val none=MediaRemote.start(closed,said("Nothing found for *that*"),english,{0L}){}
        assertFalse(none.done);assertEquals("Nothing found for  that",none.text)
    }
    @Test fun aPlayerThatStillLoadsHasNotStarted()=runTest {
        var now:IslandMedia?=null
        val mochy=RemotePlayer("Mochy",IslandMediaControls(null,{now=song.copy(loading=true)},{},{},{})){now}
        assertFalse(MediaRemote.start(mochy,said(null),english,{0L}){now=song.copy(loading=true)}.done)
        assertEquals("It gave up while loading","No network",MediaRemote.start(mochy,said("No network"),english,{0L}){now=song.copy(loading=true)}.text)
        now=song.copy(playing=false)
        val pressed=run("play",mochy);assertFalse(pressed.done);assertEquals("Mochy is still loading",pressed.text)
        assertTrue(run("now",mochy).text.contains("Loading · Mochy"))
        val moving=IslandMedia("Song",durationMs=200_000,positionMs=1_000,updatedAtMs=1_000)
        assertEquals(6_000L,moving.position(6_000));assertEquals("Its time stands still",1_000L,moving.copy(loading=true).position(6_000))
        assertNull(moving.copy(loading=true).millisUntil(9_000,6_000))
    }
    @Test fun aSongIsAskedForByItsWords() {
        for(ok in listOf("Hotel California","Siti Nurhaliza Cindai"))assertTrue(NativeActionSchema.validPrompt("media.play",ok))
        for(no in listOf(""," ","a\nb","x".repeat(201)))assertFalse(NativeActionSchema.validPrompt("media.play",no))
        fun proposed(vararg extra:Pair<String,Any>)=NativeActionSchema.args("media.play",org.json.JSONObject().put("prompt","Cindai").apply{extra.forEach{put(it.first,it.second)}})
        assertNotNull("an empty field says nothing",proposed("prayer" to "","reference" to ""))
        assertNull(proposed("voice" to "loud"))
        assertFalse("media.play" in SemanticNativeActions.allowedHandoffActions("mainkan Cindai"))
        assertTrue("media.play" in SemanticNativeActions.allowedHandoffActions("mainkan Cindai",SemanticNativeActions.Offer(songs=true)))
    }
}
