package my.aksara.nativeapp.core.linux

import android.content.Context

/** Bundled, read-only training material; no command executes from this registry. */
internal object CortexAdvancedTutorials {
    private const val asset="cortex-advanced-tutorials.tsv"
    private val expertCategories=setOf("Native ELF & ARM64","CI/CD","MCP & Agent Workflows")
    fun load(context:Context):List<CortexTutorial> = runCatching {
        context.assets.open(asset).bufferedReader().useLines { lines ->
            lines.filter(String::isNotBlank).mapNotNull(::parse).toList()
        }
    }.getOrDefault(emptyList())

    internal fun parse(line:String):CortexTutorial? {
        val fields=line.split('\t')
        if(fields.size!=7||fields.any(String::isBlank))return null
        val category=fields[0];val title=fields[1];val tool=fields[2]
        val exercise=fields[3];val verification=fields[4];val expected=fields[5]
        val recovery=fields[6]
        if(!tool.matches(Regex("[A-Za-z0-9_+.-]+")))return null
        val level=if(category in expertCategories||title.contains("recovery",true)||title.contains("rollback",true))"Expert" else "Advanced"
        return CortexTutorial(category,title,level,expected,listOf(
            CortexTutorialStep("Objective",title+". "+expected),
            CortexTutorialStep("Prerequisites","Use an initialized Cortex Ubuntu session and the required tool. Some tools require installation and may be unavailable on a particular device.","command -v "+tool,"A resolved path; if missing, inspect Packages or Doctor."),
            CortexTutorialStep("Scope","Confirm the current directory. Use an appropriate project or disposable fixture; replace example paths before running.","pwd","The intended workspace path is shown."),
            CortexTutorialStep("Exercise","Review the command before pasting. Network commands need connectivity; build tools may consume CPU or update their own caches.",exercise,expected),
            CortexTutorialStep("Verify","Run the independent check and compare its actual result with the exercise.",verification),
            CortexTutorialStep("Interpretation","Record the observed output and exit status; success is not guaranteed merely because the command is listed. "+expected),
            CortexTutorialStep("Troubleshooting & recovery",recovery)
        ))
    }
}
