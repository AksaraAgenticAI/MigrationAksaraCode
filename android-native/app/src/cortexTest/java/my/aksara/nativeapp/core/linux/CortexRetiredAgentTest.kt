package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CortexRetiredAgentTest {
    @get:Rule val folder=TemporaryFolder()
    private val root by lazy{folder.newFolder("ubuntu")}
    private fun put(path:String,text:String="x")=File(root,path).apply{parentFile!!.mkdirs();writeText(text)}
    private fun link(path:String,target:String)=File(root,path).also{it.parentFile!!.mkdirs();Files.createSymbolicLink(it.toPath(),File(target).toPath())}

    @Test fun oldInstallationLosesTheAgentAndKeepsUvAndEverythingElse(){
        put("opt/aksara/hermes/tools/uv-1/uv","uv program");put("opt/aksara/hermes/tools/uv-1/uvx","uvx program");put("opt/aksara/hermes/bin/hermes")
        link("usr/local/bin/uv","../../../opt/aksara/hermes/tools/uv-1/uv");link("usr/local/bin/uvx","../../../opt/aksara/hermes/tools/uv-1/uvx")
        link("usr/local/bin/bun","../../../opt/aksara/hermes/tools/gone/bun")
        val gone=listOf("usr/local/bin/hermes","usr/local/bin/aksara_hermes_bridge.py","usr/local/bin/aksara-profile.py","home/.hermes/config.yaml","home/agents/hermes/note",
            "home/.local/state/aksara-agents/installed-hermes","home/.local/state/aksara-agents/jobs/hermes-1.json").onEach{put(it)}
        val kept=listOf("usr/local/bin/opencode","home/agents/opencode/note","home/.local/state/aksara-agents/installed-opencode","home/.local/state/aksara-agents/jobs/opencode-1.json",
            "home/projects/hermes/readme").onEach{put(it)}
        assertTrue(CortexRetiredAgent.removeFrom(root))
        assertFalse(File(root,"opt/aksara/hermes").exists())
        gone.forEach{assertFalse(it,File(root,it).exists())}
        kept.forEach{assertTrue(it,File(root,it).isFile)}
        for(name in listOf("uv","uvx")){
            val tool=File(root,"usr/local/bin/$name")
            assertFalse(Files.isSymbolicLink(tool.toPath()));assertEquals("$name program",tool.readText())
        }
        assertFalse(Files.isSymbolicLink(File(root,"usr/local/bin/bun").toPath()))
    }
    @Test fun aCopyInstalledLaterByThePersonIsNeverTouched(){
        File(root,"opt/aksara").mkdirs()
        assertTrue(CortexRetiredAgent.removeFrom(root))
        val own=put("home/.hermes/config.yaml")
        assertTrue(CortexRetiredAgent.removeFrom(root));assertTrue(own.isFile)
    }
    @Test fun linksAreRemovedWithoutFollowingThem(){
        val outside=folder.newFolder("outside");val keep=File(outside,"keep").apply{writeText("mine")}
        File(root,"opt/aksara").mkdirs();link("home/.hermes",outside.path);link("opt/aksara/hermes",outside.path)
        assertTrue(CortexRetiredAgent.removeFrom(root))
        assertTrue(keep.isFile);assertFalse(Files.isSymbolicLink(File(root,"home/.hermes").toPath()))
    }
}
