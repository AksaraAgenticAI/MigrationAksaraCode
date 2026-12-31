package my.aksara.nativeapp.core.linux

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** A tutorial may only name what the app has: a renamed button or a removed page or command fails here. */
class CortexTutorialsTest {
    private val source=listOf("src","app/src","android-native/app/src").map(::File).first{File(it,"cortex/java").isDirectory}
    private val text=File(source,"cortex/java").walk().filter{it.extension=="kt"&&it.name!="CortexTutorials.kt"}.joinToString("\n"){it.readText()}
    private fun words(tutorial:CortexTutorial)=listOf(tutorial.category,tutorial.title,tutorial.introduction,tutorial.trouble)+tutorial.steps.map{it.text}

    @Test fun everyTutorialIsCompleteInBothLanguages() {
        val all=CortexTutorials.all
        assertEquals(all.size,all.map{it.id}.distinct().size)
        for(tutorial in all) {
            assertTrue(tutorial.id,tutorial.steps.size in 3..5)
            assertTrue(tutorial.id,words(tutorial).all{it.en.isNotBlank()&&it.ms.isNotBlank()})
        }
        assertEquals(all.map{it.category.en}.distinct().size,all.map{it.category.ms}.distinct().size)
    }
    @Test fun everyCardHasATutorialAndEveryPlaceAPage() {
        val places=CortexTutorials.all.map{it.place}
        for(module in cortexHubModules)assertTrue(module.primary,places.any{it.route==module.route})
        for(place in CortexTutorialPlace.entries.filter{it.route.isNotEmpty()})
            assertTrue(place.name,text.contains(Regex("\""+place.route.removePrefix("Settings:")+"\"(,\"[^\"]+\")* ->")))
    }
    @Test fun everyNamedLabelIsOnAScreen() {
        // "Open OpenCode" is written as "Open "+slot.label.
        val built=CortexSlot.entries.map{"Open "+it.label}
        for(tutorial in CortexTutorials.all)for(line in words(tutorial))for((language,value) in listOf("en" to line.en,"ms" to line.ms))
            for(label in Regex("“([^”]+)”").findAll(value).map{it.groupValues[1]})
                assertTrue("${tutorial.id} ($language): $label",label in built||text.contains("\"$label\""))
        for(tutorial in CortexTutorials.all)for(line in words(tutorial))
            assertEquals(tutorial.id,line.en.count{it=='“'},line.ms.count{it=='“'})
    }
    @Test fun everyAksaraCommandIsPackaged() {
        val packaged=File(source,"cortex/assets/cortex-foundation").list().orEmpty().toSet()
        val lines=CortexTutorials.all.flatMap{tutorial->tutorial.steps.map{it.command}+words(tutorial).map{it.en}}
        val named=lines.flatMap{Regex("\\baksara-[a-z-]+").findAll(it).map{m->m.value}}.toSet()
        assertTrue(named.isNotEmpty())
        for(command in named)assertTrue(command,command in packaged)
        val pkg=File(source,"cortex/assets/cortex-foundation/aksara-pkg").readText()
        for(verb in lines.flatMap{Regex("\\bpkg ([a-z-]+)").findAll(it).map{m->m.groupValues[1]}}.toSet()-"is")
            assertTrue(verb,pkg.contains("pkg $verb "))
    }
    @Test fun documentationIndexKeepsEverySubjectInOwnerOrder() {
        val groups=CortexTutorials.index
        assertEquals(listOf("Getting Started","Development","System"),groups.map{it.heading.en})
        val links=groups.flatMap{it.links}
        assertEquals(listOf("Introduction","Terminal","GitHub","SSH","OpenCode","Projects","Packages","Storage","Troubleshooting"),links.map{it.label.en})
        assertEquals(CortexTutorials.all.map{it.category}.toSet(),links.map{it.subject}.toSet())
        assertEquals(links.size,links.map{it.subject}.distinct().size)
        assertTrue(links.all{it.label.ms.isNotBlank()})
        assertTrue(CortexTutorials.search("Introduction",true).any{it.id=="install-ubuntu"})
        assertTrue(CortexTutorials.search("Troubleshooting",true).any{it.id=="doctor"})
    }
    @Test fun searchReadsTitlesStepsAndCommands() {
        assertEquals("edit-file",CortexTutorials.search("nano ctrl",true).first().id)
        assertTrue(CortexTutorials.search("kata laluan",false).isNotEmpty())
        assertTrue(CortexTutorials.search("GH REPO CLONE",true).any{it.id=="github-clone"})
        assertTrue(CortexTutorials.search("zxqwv",true).isEmpty())
        assertEquals(CortexTutorials.all.size,CortexTutorials.search(" ",true).size)
    }
}
