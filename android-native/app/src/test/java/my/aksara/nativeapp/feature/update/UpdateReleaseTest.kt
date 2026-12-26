package my.aksara.nativeapp.feature.update

import my.aksara.nativeapp.feature.update.UpdateFixtures.facts
import my.aksara.nativeapp.feature.update.UpdateFixtures.key
import my.aksara.nativeapp.feature.update.UpdateFixtures.metadata
import my.aksara.nativeapp.feature.update.UpdateFixtures.otherKey
import my.aksara.nativeapp.feature.update.UpdateFixtures.release
import my.aksara.nativeapp.feature.update.UpdateFixtures.signers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateReleaseTest {
    private val abis=listOf("arm64-v8a")
    private fun problem(block:()->Any?)=assertThrows(UpdateException::class.java){block()}.problem
    /** Newest first; a problem stands for a release that could not be read. */
    private fun choose(vararg results:Any,installed:Long=1)=UpdateMetadata.choose(results.map{
        if(it is UpdateRelease)Result.success(it) else Result.failure(UpdateException(it as UpdateProblem))},installed,34,abis)

    @Test fun draftsAndPrereleasesAreNeverOffered(){
        val list=JSONArray(listOf(
            UpdateFixtures.listed(1,"https://fixture.invalid",ByteArray(8),prerelease=true),
            UpdateFixtures.listed(2,"https://fixture.invalid",ByteArray(8),draft=true),
            UpdateFixtures.listed(3,"https://fixture.invalid",ByteArray(8))))
        assertEquals(listOf(3L),UpdateMetadata.stable(list).map{it.id})
        assertEquals(UpdateProblem.MALFORMED,problem{UpdateMetadata.stable(JSONArray("[{\"id\":1}]"))})
    }
    @Test fun versionCodeAloneDecidesTheOrder(){
        assertEquals(12L,choose(release(9),release(12),release(10))!!.versionCode)
        assertNull(choose())
    }
    @Test fun aSecondReleaseWithTheSameNameIsAnUpdate(){
        val first=release(5);val second=release(6)
        assertEquals(first.name,second.name)
        assertEquals(6L,choose(second,first,installed=5)!!.versionCode)
        assertEquals(6L,choose(second,first,installed=6)!!.versionCode)
    }
    @Test fun theBuildNumberTellsReleasesWithTheSameNameApart(){
        assertEquals(listOf(781L,782L,782L),listOf(88_101L,88_201L,88_202L).map{release(it).build})
        assertEquals(listOf(null,null,1L),listOf(5L,10_001L,10_101L).map{release(it).build})
    }
    @Test fun aBrokenReleaseNeverHidesAnUpdateOrPretendsToBeUpToDate(){
        assertEquals(3L,choose(UpdateProblem.MALFORMED,release(3))!!.versionCode)
        assertEquals(UpdateProblem.MALFORMED,problem{choose(UpdateProblem.MALFORMED,release(1))})
        assertEquals(UpdateProblem.MISSING_ASSET,problem{choose(UpdateProblem.MISSING_ASSET)})
        assertEquals(1L,choose(release(1),UpdateProblem.MALFORMED)!!.versionCode)
    }
    @Test fun anotherAbiOrANewerAndroidIsIncompatible(){
        val x86=UpdateMetadata.parse(metadata(3){put("abis",JSONArray(listOf("x86_64")))}.toString(),UpdateFixtures.url)
        val future=UpdateMetadata.parse(metadata(3){put("minSdk",99)}.toString(),UpdateFixtures.url)
        for(unfit in listOf(x86,future)){
            assertEquals(UpdateProblem.INCOMPATIBLE,problem{choose(unfit)})
            assertEquals(UpdateProblem.INCOMPATIBLE,problem{choose(unfit,release(1))})
        }
    }
    @Test fun metadataIsReadExactly(){
        val parsed=release(7,byteArrayOf(1,2,3))
        assertEquals(listOf(7L,3L,31L),listOf(parsed.versionCode,parsed.bytes,parsed.minSdk.toLong()))
        assertEquals(listOf("Fixture note"),parsed.notes)
        assertEquals(listOf("What's New" to listOf("New"),"Fix" to listOf("Idle close")),releaseNoteSections(listOf("New","Fixed: Idle close")))
        assertEquals(listOf("Fix" to listOf("Only a fix")),releaseNoteSections(listOf("fixed:Only a fix")))
        assertEquals(listOf("What's New" to emptyList<String>()),releaseNoteSections(emptyList()))
        assertTrue(UpdateMetadata.parse(metadata{put("notes",JSONArray())}.toString(),UpdateFixtures.url).notes.isEmpty())
    }
    @Test fun malformedMetadataIsRefused(){
        val edits=listOf<JSONObject.()->Unit>({put("schema",2)},{remove("schema")},{put("versionCode","2")},{put("versionCode",2.5)},{put("versionCode",0)},{put("versionCode",3_000_000_000L)},
            {put("releaseName","")},{put("releaseName","a\nb")},{put("certificateSha256","AA")},{put("abis",JSONArray())},{put("abis","arm64-v8a")},{put("minSdk",true)},
            {put("notes",JSONArray(listOf(1)))},{put("notes",JSONArray(List(13){"x"}))},{put("notes",JSONArray(listOf("x".repeat(201))))},{put("commit","main")},
            {getJSONObject("apk").put("sha256","0")},{getJSONObject("apk").put("bytes",-1)},{getJSONObject("apk").put("bytes",Long.MAX_VALUE)},{remove("apk")})
        edits.forEachIndexed{index,edit->assertEquals("edit $index",UpdateProblem.MALFORMED,problem{UpdateMetadata.parse(metadata(edit=edit).toString(),UpdateFixtures.url)})}
        for(text in listOf("","[]","<html>","{"))assertEquals(text,UpdateProblem.MALFORMED,problem{UpdateMetadata.parse(text,UpdateFixtures.url)})
    }
    @Test fun metadataMustDescribeTheListedFile(){
        val bytes=ByteArray(8)
        fun listed(edit:JSONObject.()->Unit={})=UpdateMetadata.stable(JSONArray(listOf(UpdateFixtures.listed(1,"https://fixture.invalid",bytes).apply(edit)))).single()
        fun JSONObject.apk()=getJSONArray("assets").getJSONObject(1)
        val text=metadata(2,bytes).toString()
        assertEquals("https://fixture.invalid/1/Fixture.apk",UpdateMetadata.bind(text,listed(),UpdateFixtures.PACKAGE).url.toString())
        assertEquals(2L,UpdateMetadata.bind(text,listed{apk().put("digest","sha256:"+UpdateFixtures.sha(bytes))},UpdateFixtures.PACKAGE).versionCode)
        assertEquals(UpdateProblem.MALFORMED,problem{UpdateMetadata.bind(text,listed{apk().put("size",9)},UpdateFixtures.PACKAGE)})
        assertEquals(UpdateProblem.MALFORMED,problem{UpdateMetadata.bind(text,listed{apk().put("digest","sha256:"+"0".repeat(64))},UpdateFixtures.PACKAGE)})
        assertEquals(UpdateProblem.MALFORMED,problem{UpdateMetadata.bind(text,listed(),"another.package")})
        assertEquals(UpdateProblem.MISSING_ASSET,problem{UpdateMetadata.bind(text,listed{apk().put("name","Else.apk")},UpdateFixtures.PACKAGE)})
        assertEquals(UpdateProblem.MISSING_ASSET,problem{UpdateMetadata.bind(text,listed{apk().put("state","starter")},UpdateFixtures.PACKAGE)})
    }

    private fun rejection(apk:PackageFacts?,installed:PackageFacts=facts(1),release:UpdateRelease=release(2),certificate:String=key)=
        UpdateTrust.rejection(apk,release,installed,certificate,34)
    @Test fun onlyTheOfficialNewerPackageIsAccepted(){
        assertNull(rejection(facts(2)))
        assertEquals(UpdateProblem.DAMAGED,rejection(null))
        assertEquals(UpdateProblem.WRONG_PACKAGE,rejection(facts(2,name="another.package")))
        assertEquals(UpdateProblem.WRONG_PACKAGE,rejection(facts(2),installed=facts(1,name="fixture.package.dev")))
        assertEquals(UpdateProblem.WRONG_PACKAGE,rejection(facts(2).copy(debuggable=true)))
        assertEquals(UpdateProblem.VERSION_MISMATCH,rejection(facts(3)))
        assertEquals(UpdateProblem.NOT_NEWER,rejection(facts(2),installed=facts(2)))
        assertEquals(UpdateProblem.NOT_NEWER,rejection(facts(2),installed=facts(3)))
        assertEquals(UpdateProblem.INCOMPATIBLE,rejection(facts(2).copy(minSdk=35)))
    }
    @Test fun anotherCertificateIsRefusedWhateverTheChecksumSays(){
        assertEquals(UpdateProblem.WRONG_CERTIFICATE,rejection(facts(2,signers(otherKey))))
        assertEquals(UpdateProblem.WRONG_CERTIFICATE,rejection(facts(2),installed=facts(1,signers(otherKey))))
        assertEquals(UpdateProblem.WRONG_CERTIFICATE,rejection(facts(2),certificate=otherKey))
        // Two signers at once, one of them official.
        assertEquals(UpdateProblem.WRONG_CERTIFICATE,rejection(facts(2,signers(key,otherKey,current=setOf(key,otherKey)))))
    }
    @Test fun aRotatedKeyIsAcceptedForwardsOnly(){
        val rotated=signers(key,otherKey)
        val next=UpdateMetadata.parse(metadata(2){put("certificateSha256",otherKey)}.toString(),UpdateFixtures.url)
        assertNull(rejection(facts(2,rotated),release=next))
        assertNull(rejection(facts(2,rotated),installed=facts(1,rotated),release=next))
        // The old key cannot sign for an installation that already moved to the new one.
        assertEquals(UpdateProblem.WRONG_CERTIFICATE,rejection(facts(2),installed=facts(1,rotated)))
    }
    @Test fun developmentAndTestBuildsCannotBeUpdated(){
        assertTrue(UpdateTrust.updatable(facts(1),UpdateFixtures.PACKAGE,key))
        assertFalse(UpdateTrust.updatable(facts(1,name="fixture.package.dev"),UpdateFixtures.PACKAGE,key))
        assertFalse(UpdateTrust.updatable(facts(1,signers(otherKey)),UpdateFixtures.PACKAGE,key))
    }
    @Test fun androidResultsKeepTheirMeaning(){
        assertEquals(listOf(InstallOutcome.CONFIRM,InstallOutcome.SUCCESS,InstallOutcome.FAILED,InstallOutcome.BLOCKED,InstallOutcome.ABORTED,InstallOutcome.DAMAGED,
            InstallOutcome.CERTIFICATE,InstallOutcome.STORAGE,InstallOutcome.INCOMPATIBLE,InstallOutcome.FAILED),(-1..8).map{installOutcome(it)})
        assertEquals("Play Protect is not the person",InstallOutcome.BLOCKED,installOutcome(3,"INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed"))
        assertEquals(InstallOutcome.ABORTED,installOutcome(3,"INSTALL_FAILED_ABORTED: User rejected permissions"));assertNull(installReason(" "))
    }
}
