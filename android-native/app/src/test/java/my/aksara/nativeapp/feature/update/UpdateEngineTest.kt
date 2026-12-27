package my.aksara.nativeapp.feature.update

import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import my.aksara.nativeapp.feature.update.UpdateFixtures.APK
import my.aksara.nativeapp.feature.update.UpdateFixtures.METADATA
import my.aksara.nativeapp.feature.update.UpdateFixtures.facts
import my.aksara.nativeapp.feature.update.UpdateFixtures.key
import my.aksara.nativeapp.feature.update.UpdateFixtures.listed
import my.aksara.nativeapp.feature.update.UpdateFixtures.metadata
import my.aksara.nativeapp.feature.update.UpdateFixtures.otherKey
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

/** The updater's production transport and state machine against a local server. The Android side is [FixtureDevice]. */
class UpdateEngineTest {
    @get:Rule val folder=TemporaryFolder()
    private val web=MockWebServer()
    private val bytes=Random(7).nextBytes(300_000)
    private val device=FixtureDevice()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private val http=OkHttpClient()
    @Volatile private var releases=listOf<org.json.JSONObject>()
    @Volatile private var description={_:String->metadata(2,bytes).toString()}
    @Volatile private var apk:(RecordedRequest)->MockResponse={request->serve(request)}
    @Volatile private var allowed:(okhttp3.HttpUrl)->Boolean={it.host==web.hostName}
    private val files by lazy{UpdateFiles(folder.root.resolve("aksara-update"),1)}
    private val base get()=web.url("/files").toString()
    private val downloads=java.util.concurrent.CopyOnWriteArrayList<String?>()

    @Before fun start(){
        web.dispatcher=object:Dispatcher(){
            override fun dispatch(request:RecordedRequest):MockResponse {
                val path=request.requestUrl!!.encodedPath
                return when{
                    path=="/releases/latest"->releases.firstOrNull{!it.getBoolean("draft")&&!it.getBoolean("prerelease")}?.let{MockResponse().setBody(it.toString())}?:MockResponse().setResponseCode(404)
                    path=="/releases"->MockResponse().setBody(JSONArray(releases).toString())
                    path.endsWith(METADATA)->MockResponse().setBody(description(path))
                    path.endsWith(APK)->{downloads+=request.getHeader("Range");apk(request)}
                    else->MockResponse().setResponseCode(404)
                }
            }
        }
        web.start()
    }
    @After fun stop(){scope.cancel();web.shutdown();http.dispatcher.executorService.shutdown()}

    private fun serve(request:RecordedRequest,tag:String="\"v1\"",body:ByteArray=bytes):MockResponse {
        val from=request.getHeader("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()?:return whole(body,tag)
        return MockResponse().setResponseCode(206).setHeader("ETag",tag).setHeader("Content-Range","bytes $from-${body.size-1}/${body.size}")
            .setBody(okio.Buffer().write(body,from,body.size-from))
    }
    private fun whole(body:ByteArray=bytes,tag:String?="\"v1\"")=MockResponse().setBody(okio.Buffer().write(body)).apply{if(tag!=null)setHeader("ETag",tag)}
    private fun engine(files:UpdateFiles=this.files)=UpdateEngine(UpdateTransport(http,web.url("/releases"),METADATA,UpdateFixtures.PACKAGE,{allowed(it)}),files,device,UpdateFixtures.PACKAGE,key,scope)
    private suspend inline fun <reified T:UpdateState> UpdateEngine.await():T=withTimeout(10_000){state.first{it is T} as T}
    private suspend fun UpdateEngine.offered():UpdateState.Available{releases=listOf(listed(1,base,bytes));check();return await()}
    private fun run(block:suspend CoroutineScope.()->Unit)=runBlocking(block=block)

    @Test fun noStableReleaseIsSaidPlainly()=run{
        releases=listOf(listed(1,base,bytes,prerelease=true),listed(2,base,bytes,draft=true))
        val engine=engine();engine.check();engine.await<UpdateState.NoRelease>()
        assertTrue(downloads.isEmpty())
    }
    @Test fun theHighestVersionCodeIsOfferedWhateverItsPosition()=run{
        releases=listOf(listed(1,base,bytes),listed(2,base,bytes),listed(3,base,bytes,prerelease=true))
        description={path->metadata(mapOf("1" to 4,"2" to 9,"3" to 99).getValue(path.split("/").dropLast(1).last()),bytes).toString()}
        val engine=engine();engine.check()
        val offer=engine.await<UpdateState.Available>()
        assertEquals(9L,offer.release.versionCode);assertEquals("$base/2/$APK",offer.release.url.toString())
    }
    /** GitHub orders one day's releases by tag, not by time, so the sixth of a day can stand sixth in the list. */
    @Test fun theLatestReleaseIsReadWhereverTheListPutsIt()=run{
        val listed=listOf(6,5,4,3,2,7).map{listed(it,base,bytes)}
        val answer=web.dispatcher
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest)=
            if(request.requestUrl!!.encodedPath=="/releases/latest")MockResponse().setBody(listed.last().toString()) else answer.dispatch(request)}
        releases=listed
        description={path->metadata(path.split("/").dropLast(1).last().toInt(),bytes).toString()}
        device.installed=facts(6)
        val engine=engine();engine.check()
        assertEquals(7L,engine.await<UpdateState.Available>().release.versionCode)
    }
    @Test fun theInstalledVersionIsUpToDateAndItsDownloadIsRemoved()=run{
        val engine=engine();val offer=engine.offered()
        files.remember(offer.release,"\"v1\"");files.apk.writeBytes(bytes)
        device.installed=facts(2)
        engine.check();engine.await<UpdateState.UpToDate>()
        assertEquals(0L,files.downloaded);assertNull(files.pending())
    }
    @Test fun aRateLimitCarriesItsResetTime()=run{
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest)=MockResponse().setResponseCode(403).setHeader("X-RateLimit-Remaining","0").setHeader("X-RateLimit-Reset","1900000000")}
        val engine=engine();engine.check()
        val failed=engine.await<UpdateState.Failed>()
        assertEquals(UpdateProblem.RATE_LIMITED to 1_900_000_000_000L,failed.problem to failed.retryAtMillis)
        assertTrue(UpdateTransport.rateLimited(429,null,null));assertFalse(UpdateTransport.rateLimited(403,"12",null))
        assertEquals(61_000L,UpdateTransport.retryAt("60",null,null,1_000));assertNull(UpdateTransport.retryAt(null,"5","99",0))
    }
    @Test fun aFailedCheckIsNeverUpToDate()=run{
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest)=MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)}
        val engine=engine();engine.check()
        assertEquals(UpdateProblem.NETWORK,engine.await<UpdateState.Failed>().problem)
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest)=MockResponse().setBody("<html>")}
        engine.check()
        withTimeout(10_000){engine.state.first{it is UpdateState.Failed&&it.problem==UpdateProblem.MALFORMED}}
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest)=MockResponse().setResponseCode(500)}
        engine.check()
        withTimeout(10_000){engine.state.first{it is UpdateState.Failed&&it.problem==UpdateProblem.SERVER}}
    }
    @Test fun aReleaseWithoutMetadataIsIncomplete()=run{
        releases=listOf(listed(1,base,bytes,assets=arrayOf(APK)))
        val engine=engine();engine.check()
        assertEquals(UpdateProblem.MISSING_ASSET,engine.await<UpdateState.Failed>().problem)
    }

    @Test fun aVerifiedDownloadReachesTheInstallerByteForByte()=run{
        val engine=engine();engine.offered();engine.downloadAndInstall()
        withTimeout(10_000){while(device.committed==0)delay(5)}
        assertArrayEquals(bytes,device.written.toByteArray())
        engine.installResult(InstallOutcome.CONFIRM);assertTrue(engine.await<UpdateState.Installing>().let{(engine.state.value as UpdateState.Installing).awaitingUser})
        engine.installResult(InstallOutcome.ABORTED)
        assertTrue(engine.await<UpdateState.Available>().cancelled)
        // The verified file is still there, so nothing is downloaded a second time.
        engine.downloadAndInstall();withTimeout(10_000){while(device.committed<2)delay(5)}
        assertEquals(1,downloads.size)
        engine.installResult(InstallOutcome.SUCCESS);engine.await<UpdateState.Installed>()
        assertEquals(0L,files.downloaded)
    }
    @Test fun redirectsAreCheckedAtEveryHop()=run{
        apk={request->if(request.path!!.startsWith("/files"))MockResponse().setResponseCode(302).setHeader("Location","/storage/$APK") else serve(request)}
        val engine=engine();engine.offered();engine.downloadAndInstall()
        withTimeout(10_000){while(device.committed==0)delay(5)}
        files.clear();allowed={it.host==web.hostName&&!it.encodedPath.startsWith("/storage")}
        engine.installResult(InstallOutcome.ABORTED);engine.downloadAndInstall()
        assertEquals(UpdateProblem.UNSAFE_SOURCE,engine.await<UpdateState.Failed>().problem)
        assertEquals(1,device.committed)
    }
    @Test fun onlyOfficialHttpsHostsAreAllowed(){
        for(url in listOf("https://api.github.com/a","https://github.com/a","https://objects.githubusercontent.com/a","https://release-assets.githubusercontent.com/a"))assertTrue(url,UpdateTransport.officialHost(url.toHttpUrl()))
        for(url in listOf("http://github.com/a","https://github.com.fixture.invalid/a","https://raw.githubusercontent.com/a","https://github.com:8443/a","https://user@github.com/a","https://fixture.invalid/github.com"))assertFalse(url,UpdateTransport.officialHost(url.toHttpUrl()))
    }
    @Test fun anInterruptedDownloadContinuesAfterARestart()=run{
        apk={whole().setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)}
        val first=engine();first.offered();first.downloadAndInstall()
        val failed=first.await<UpdateState.Failed>()
        assertEquals(UpdateProblem.NETWORK,failed.problem);assertNotNull(failed.release)
        val kept=files.downloaded;assertTrue("$kept",kept in 1 until bytes.size)
        // A new process knows the release and the partial file without contacting GitHub.
        apk={request->serve(request)}
        val requests=web.requestCount
        val second=engine();second.open()
        assertEquals(kept,second.await<UpdateState.Available>().downloaded);assertEquals(requests,web.requestCount)
        second.downloadAndInstall();withTimeout(10_000){while(device.committed==0)delay(5)}
        assertEquals("bytes=$kept-",downloads.last());assertArrayEquals(bytes,device.written.toByteArray())
    }
    @Test fun aChangedFileOnTheServerStartsAgain()=run{
        val engine=engine();val offer=engine.offered()
        files.remember(offer.release,"\"old\"");files.apk.writeBytes(ByteArray(1000))
        // Like GitHub's asset storage, the server ignores If-Range and answers 206 with the ETag of another file.
        engine.downloadAndInstall();withTimeout(10_000){while(device.committed==0)delay(5)}
        assertEquals(listOf("bytes=1000-",null),downloads.toList());assertArrayEquals(bytes,device.written.toByteArray())
    }
    @Test fun withoutAStrongETagNothingIsResumed()=run{
        val engine=engine();val offer=engine.offered()
        files.remember(offer.release,null);files.apk.writeBytes(ByteArray(1000))
        engine.downloadAndInstall();withTimeout(10_000){while(device.committed==0)delay(5)}
        assertEquals(listOf<String?>(null),downloads.toList())
        assertTrue(UpdateTransport.validRange("bytes 5-9/10",5,10))
        for(range in listOf(null,"bytes 4-9/10","bytes 5-9/11","bytes 5-8/10","bytes 5-9/*"))assertFalse(UpdateTransport.validRange(range,5,10))
    }
    @Test fun cancelStopsAtOnceAndRetryContinues()=run{
        apk={request->serve(request).throttleBody(30_000,100,TimeUnit.MILLISECONDS)}
        val engine=engine();engine.offered();engine.downloadAndInstall()
        withTimeout(10_000){while(files.downloaded<30_000)delay(5)}
        engine.cancel()
        assertTrue((engine.state.value as UpdateState.Available).cancelled)
        delay(300);val kept=files.downloaded;delay(300);assertEquals(kept,files.downloaded)
        assertEquals(0,device.committed)
        apk={request->serve(request)}
        engine.downloadAndInstall();withTimeout(10_000){while(device.committed==0)delay(5)}
        assertEquals("bytes=$kept-",downloads.last());assertArrayEquals(bytes,device.written.toByteArray())
    }
    @Test fun aSecondTapDoesNotStartASecondDownload()=run{
        apk={request->serve(request).throttleBody(100_000,100,TimeUnit.MILLISECONDS)}
        val engine=engine();engine.offered()
        engine.downloadAndInstall();engine.downloadAndInstall();engine.check()
        withTimeout(10_000){while(device.committed==0)delay(5)}
        assertEquals(1,downloads.size);assertEquals(1,device.committed)
    }
    @Test fun damagedBytesAreRemovedAndNeverInstalled()=run{
        apk={whole(bytes.copyOf().also{it[5]=(it[5]+1).toByte()})}
        val engine=engine();engine.offered();engine.downloadAndInstall()
        assertEquals(UpdateProblem.DAMAGED,engine.await<UpdateState.Failed>().problem)
        assertEquals(0L,files.downloaded);assertEquals(0,device.committed)
        apk={whole(ByteArray(10))}
        engine.downloadAndInstall()
        withTimeout(10_000){while(downloads.size<2||engine.state.value !is UpdateState.Failed)delay(5)}
        assertEquals(UpdateProblem.DAMAGED,(engine.state.value as UpdateState.Failed).problem)
    }
    @Test fun aMatchingChecksumIsNotEnough()=run{
        for((candidate,problem) in listOf(facts(2,UpdateFixtures.signers(otherKey)) to UpdateProblem.WRONG_CERTIFICATE,facts(2,name="another.package") to UpdateProblem.WRONG_PACKAGE,
            facts(3) to UpdateProblem.VERSION_MISMATCH,null to UpdateProblem.DAMAGED)){
            device.candidate=candidate
            val engine=engine();engine.offered();engine.downloadAndInstall()
            assertEquals(problem,engine.await<UpdateState.Failed>().problem)
            assertEquals(0L,files.downloaded)
        }
        assertEquals(0,device.committed)
    }
    @Test fun aFileChangedAfterVerificationIsNotCommitted()=run{
        device.tamper=true
        val engine=engine();engine.offered();engine.downloadAndInstall()
        assertEquals(UpdateProblem.DAMAGED,engine.await<UpdateState.Failed>().problem);assertEquals(0,device.committed)
    }
    @Test fun aNewerInstallationIsNeverDowngraded()=run{
        val engine=engine();engine.offered()
        device.installed=facts(3)
        engine.downloadAndInstall()
        assertEquals(UpdateProblem.NOT_NEWER,engine.await<UpdateState.Failed>().problem);assertEquals(0,device.committed)
    }
    @Test fun permissionIsAskedOnlyAfterVerificationAndThenContinues()=run{
        device.permitted=false
        val engine=engine();engine.offered();engine.downloadAndInstall()
        engine.await<UpdateState.NeedsPermission>();assertEquals(bytes.size.toLong(),files.downloaded)
        engine.resumed();delay(100);assertTrue(engine.state.value is UpdateState.NeedsPermission)
        device.permitted=true
        engine.resumed();withTimeout(10_000){while(device.committed==0)delay(5)}
        assertEquals(1,downloads.size)
    }
    @Test fun aRefusedPermissionCanBeCancelled()=run{
        device.permitted=false
        val engine=engine();engine.offered();engine.downloadAndInstall();engine.await<UpdateState.NeedsPermission>()
        engine.cancel();assertTrue(engine.await<UpdateState.Available>().cancelled);assertEquals(0,device.committed)
    }
    @Test fun unsupportedBuildsNeverContactGitHub()=run{
        for((installed,development) in listOf(facts(1,name="fixture.package.dev") to true,facts(1,UpdateFixtures.signers(otherKey)) to false)){
            device.installed=installed
            val engine=engine();engine.open();assertEquals(development,engine.await<UpdateState.Unsupported>().development)
            engine.check();engine.await<UpdateState.Unsupported>()
        }
        assertEquals(0,web.requestCount)
    }
    @Test fun aQuietInstallationThatThePhoneRefusesIsAskedForInstead()=run{
        for(refusal in listOf(InstallOutcome.ABORTED,InstallOutcome.BLOCKED,InstallOutcome.FAILED)){
            device.committed=0;device.asks.clear();val downloaded=downloads.size
            val engine=engine();engine.offered();engine.downloadAndInstall()
            withTimeout(10_000){while(device.committed==0)delay(5)}
            assertTrue(engine.installResult(files.session!!,refusal,"INSTALL_FAILED_ABORTED"))
            assertFalse("Nobody was asked, so nothing was cancelled",engine.state.value is UpdateState.Available)
            withTimeout(10_000){while(device.committed<2)delay(5)}
            assertEquals(listOf(false,true),device.asks.toList());assertTrue("The APK is not downloaded again",downloads.size<=downloaded+1)
            // Android now asks, and this time a cancellation is the person's own.
            engine.installResult(files.session!!,InstallOutcome.CONFIRM);engine.installResult(files.session!!,InstallOutcome.ABORTED)
            assertTrue((engine.state.value as UpdateState.Available).cancelled)
            // It is remembered, and a refusal without a question is told with its reason instead of being repeated.
            engine.downloadAndInstall();withTimeout(10_000){while(device.committed<3)delay(5)}
            assertTrue(device.asks.last());engine.installResult(files.session!!,InstallOutcome.ABORTED,"Not allowed here")
            val failed=engine.state.value as UpdateState.Failed
            assertEquals(UpdateProblem.INSTALL_BLOCKED,failed.problem);assertEquals("Not allowed here",failed.reason);assertNotNull(failed.release)
            delay(50);assertEquals(3,device.committed)
        }
    }

    /** Everything up to Android's question, and then a new process that has only the files. */
    private suspend fun recreated():Pair<UpdateEngine,Int> {
        val first=engine();first.offered();first.downloadAndInstall()
        withTimeout(10_000){while(device.committed==0)delay(5)}
        val session=files.session!!;first.installResult(session,InstallOutcome.CONFIRM)
        return engine() to session
    }
    @Test fun anAnswerThatArrivesInANewProcessIsKept()=run{
        val expected=mapOf(InstallOutcome.ABORTED to null,InstallOutcome.BLOCKED to UpdateProblem.INSTALL_BLOCKED,
            InstallOutcome.STORAGE to UpdateProblem.STORAGE,InstallOutcome.DAMAGED to UpdateProblem.DAMAGED)
        for((outcome,problem) in expected){
            device.committed=0
            val (engine,session)=recreated()
            assertFalse("Another session is not ours",engine.installResult(session+1,outcome));assertEquals(UpdateState.Idle,engine.state.value)
            assertTrue(engine.installResult(session,outcome))
            val now=engine.state.value
            if(problem==null)assertTrue((now as UpdateState.Available).cancelled) else assertEquals(problem,(now as UpdateState.Failed).problem)
            assertFalse("It is answered once",engine.installResult(session,outcome));assertNull(files.session)
        }
    }
    /** The process ends after Android was given the session and before it said anything. */
    private suspend fun recreatedUnasked():Pair<UpdateEngine,Int> {
        val first=engine();first.offered();first.downloadAndInstall()
        withTimeout(10_000){while(device.committed==0)delay(5)}
        return engine() to files.session!!
    }
    @Test fun aRefusalWithoutAQuestionIsNotACancellationInANewProcess()=run{
        // The answer itself starts the new process.
        for(refusal in listOf(InstallOutcome.ABORTED,InstallOutcome.BLOCKED,InstallOutcome.FAILED)){
            device.committed=0;device.asks.clear()
            val (engine,session)=recreatedUnasked()
            assertTrue(engine.installResult(session,refusal,"Not allowed here"))
            val failed=engine.state.value as UpdateState.Failed
            assertEquals("Not allowed here",failed.reason);assertNotNull(failed.release);delay(50);assertEquals("Nothing starts by itself",1,device.committed)
            engine.downloadAndInstall();withTimeout(10_000){while(device.committed<2)delay(5)}
            assertEquals("The next press goes through Android's question",listOf(false,true),device.asks.toList())
            engine.installResult(files.session!!,InstallOutcome.CONFIRM);engine.installResult(files.session!!,InstallOutcome.ABORTED)
            assertTrue((engine.state.value as UpdateState.Available).cancelled)
        }
        // The app was opened first and waits for the answer.
        device.committed=0;device.asks.clear()
        val (opened,session)=recreatedUnasked()
        opened.open();withTimeout(10_000){opened.state.first{it is UpdateState.Installing}}
        assertTrue(opened.installResult(session,InstallOutcome.ABORTED));assertFalse(opened.state.value is UpdateState.Available)
        withTimeout(10_000){while(device.committed<2)delay(5)};assertEquals(listOf(false,true),device.asks.toList())
        // Android's question can also reach the new process first.
        device.committed=0;device.held.clear() // Android has ended the earlier session.
        val (late,asked)=recreatedUnasked()
        assertTrue(late.installResult(asked,InstallOutcome.CONFIRM));assertTrue((late.state.value as UpdateState.Installing).awaitingUser)
        assertTrue(late.installResult(asked,InstallOutcome.ABORTED));assertTrue((late.state.value as UpdateState.Available).cancelled)
    }
    @Test fun openingTheAppDoesNotTakeAndroidsQuestionAway()=run{
        val (engine,session)=recreated();val abandoned=device.abandoned
        engine.open();assertTrue(withTimeout(10_000){engine.state.first{it is UpdateState.Installing}}.let{(it as UpdateState.Installing).awaitingUser})
        assertEquals(abandoned,device.abandoned);assertEquals(session,files.session)
        // The first question went with its process, so it is asked anew without another download.
        engine.askAgain();withTimeout(10_000){while(device.committed<2)delay(5)}
        assertEquals(1,downloads.size)
        engine.cancel();engine.await<UpdateState.Available>();withTimeout(10_000){while(files.session!=null)delay(5)}
        // A session that Android has already dropped is not waited for.
        files.session=77;val later=engine();later.open();later.await<UpdateState.Available>()
    }
    @Test fun theNewVersionThatHearsOfItsOwnInstallationOffersTheNextCheck()=run{
        val (_,session)=recreated()
        device.installed=facts(2)
        val new=UpdateFiles(folder.root.resolve("aksara-update"),2)
        val updated=engine(new)
        assertTrue(updated.installResult(session,InstallOutcome.SUCCESS))
        assertEquals("Nothing asks for a restart that has already happened",UpdateState.Idle,updated.state.value)
        assertEquals(0L,files.downloaded)
        assertEquals("What's New stays",listOf("Fixture note"),updated.current.value!!.notes)
        updated.check();updated.await<UpdateState.UpToDate>()
        // It is still there after a restart, and gone once another version runs.
        val later=engine(new);later.open();withTimeout(10_000){later.current.first{it!=null}}
        assertNull(UpdateFiles(folder.root.resolve("aksara-update"),3).current)
    }
    @Test fun aReleaseInstalledByHandGetsItsNotesWithTheFirstCheck()=run{
        releases=listOf(listed(1,base,bytes));device.installed=facts(2)
        val engine=engine(UpdateFiles(folder.root.resolve("aksara-update"),2))
        engine.open();assertNull(engine.current.value)
        engine.check();engine.await<UpdateState.UpToDate>()
        assertEquals(listOf("Fixture note"),engine.current.value!!.notes)
    }
    @Test fun anAnswerThatIsStillOnItsWayWhenTheAppOpensIsKept()=run{
        // Android has ended the session and its broadcast comes after the page has opened.
        val (engine,session)=recreated();device.held.clear()
        engine.open();engine.await<UpdateState.Available>()
        assertTrue(engine.installResult(session,InstallOutcome.BLOCKED))
        assertEquals(UpdateProblem.INSTALL_BLOCKED,(engine.state.value as UpdateState.Failed).problem);assertNull(files.session)
        // The broadcast comes while the page is opening.
        device.committed=0
        val (second,answered)=recreated();device.held.clear()
        device.asked={device.asked={};assertTrue(second.installResult(answered,InstallOutcome.STORAGE))}
        val abandoned=device.abandoned
        second.open();withTimeout(10_000){while(device.abandoned==abandoned)delay(5)};delay(50)
        assertEquals("Opening does not cover the answer",UpdateProblem.STORAGE,(second.state.value as UpdateState.Failed).problem)
    }
    @Test fun aCheckNeverTakesAndroidsQuestionOrAnswerAway()=run{
        // Pressed before the restoration has finished.
        val (engine,session)=recreated();val abandoned=device.abandoned
        engine.open();engine.check()
        assertTrue(withTimeout(10_000){engine.state.first{it is UpdateState.Installing}}.let{(it as UpdateState.Installing).awaitingUser})
        assertEquals(session,files.session);assertEquals(abandoned,device.abandoned)
        engine.cancel();withTimeout(10_000){while(files.session!=null)delay(5)}
        // The answer arrives while GitHub is being asked.
        device.committed=0
        val (second,answered)=recreated();device.held.clear()
        val reached=CompletableDeferred<Unit>()
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest):MockResponse{reached.complete(Unit);return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)}}
        second.check();withTimeout(10_000){reached.await()};assertEquals(UpdateState.Checking,second.state.value)
        assertTrue(second.installResult(answered,InstallOutcome.STORAGE))
        delay(50);assertEquals(UpdateProblem.STORAGE,(second.state.value as UpdateState.Failed).problem)
    }
    @Test fun aLateInstallResultChangesNothing()=run{
        val engine=engine();engine.offered()
        engine.installResult(InstallOutcome.FAILED);assertTrue(engine.state.value is UpdateState.Available)
    }
    @Test fun storageIsCheckedForTheDownloadAndAndroidsCopy(){
        val release=UpdateFixtures.release(2,ByteArray(100))
        assertEquals(200+UpdateEngine.MARGIN,UpdateEngine.requiredBytes(release,0))
        assertEquals(140+UpdateEngine.MARGIN,UpdateEngine.requiredBytes(release,60))
    }
}
