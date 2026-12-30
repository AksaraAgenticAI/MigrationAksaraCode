package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexExploreContentTest {
    @Test fun canonicalExploreRosterHasEveryDestinationInOrder(){
        assertEquals(cortexHubModules,CortexExploreContent.modules)
        assertEquals(listOf("cortex-ubuntu","cortex-opencode","cortex-github","cortex-projects","cortex-ssh",
            "cortex-keyboard","cortex-doctor","cortex-backup","cortex-packages","cortex-storage"),CortexExploreContent.modules.map{it.id})
    }
    @Test fun namedLookupPrefersAnExactNameAndRetainsAmbiguity(){
        val rows=listOf("Aksara","Aksara-old","Another Aksara")
        assertEquals(listOf("Aksara"),CortexExploreContent.matching(rows,"aksara"){it})
        assertEquals(listOf("Aksara","Aksara-old","Another Aksara"),CortexExploreContent.matching(rows,"ksar"){it})
        assertEquals(emptyList<String>(),CortexExploreContent.matching(rows,"missing"){it})
        assertEquals(rows,CortexExploreContent.matching(rows,""){it})
    }
    @Test fun sshProjectionDropsAddressesRevisionPathsSecretsAndMalformedRows(){
        val rows=listOf("""{"name":"project1","kind":"ssh","revision":"deadbeef","label":"project1 · root@internal:22 · /private","identity":"/home/.ssh/id_ed25519"}""",
            """{"name":"local-project","kind":"local"}""","""{"name":"project1","kind":"ssh"}""",
            """{"name":"-invalid","kind":"ssh"}""","""{"name":"sk-abcdefghijklmnopqrstuvwxyz123456","kind":"ssh"}""",
            """{"name":"other","kind":"network"}""","not-json")
        val result=CortexExploreContent.profileNames(rows)
        assertEquals(listOf(CortexExploreContent.ProfileName("project1",true),CortexExploreContent.ProfileName("local-project",false)),result)
        val projected=result.toString()
        for(secret in listOf("internal","deadbeef","id_ed25519","private","sk-"))assertFalse(projected.contains(secret))
    }
    @Test fun storageSelectionRejectsProtectedHiddenAndOutsidePaths(){
        for(valid in listOf("","/home","/home/","projects","projects/example.txt","/home/projects/example.txt"))assertNotNull(valid,CortexExploreContent.storageRelative(valid))
        for(invalid in listOf("/etc/passwd","../secret","projects/../secret","projects//file","projects/",".ssh","projects/.git/config","id_ed25519","projects/credentials.json","keys/private.pem","projects/./file"))assertNull(invalid,CortexExploreContent.storageRelative(invalid))
    }
    @Test fun labelsDoNotCarryControlCharactersOrProtectedValues(){
        assertEquals("Aksara Project",CortexExploreContent.label("Aksara Project"))
        for(bad in listOf("","foo\nbar","sk-abcdefghijklmnopqrstuvwxyz123456","owner@example.com","password: secret123"))assertNull(bad,CortexExploreContent.label(bad))
    }
}
