package my.aksara.nativeapp.core.linux

import android.content.Context

/** Bundled, read-only training material; no command executes from this registry. */
internal object CortexAdvancedTutorials {
    private const val asset="cortex-advanced-tutorials.tsv"
    private val expertCategories=setOf("Native ELF & ARM64","CI/CD","MCP & Agent Workflows")
    fun load(context:Context,english:Boolean=true):List<CortexTutorial> = runCatching {
        val localized=if(english) emptyMap() else context.assets.open("cortex-advanced-tutorials-ms.tsv").bufferedReader().useLines { lines ->
            lines.filter(String::isNotBlank).map { it.split('\t') }.associate { fields ->
                require(fields.size==6)
                (fields[0] to fields[1]) to fields.drop(2)
            }
        }
        context.assets.open(asset).bufferedReader().useLines { lines ->
            lines.filter(String::isNotBlank).mapNotNull { line ->
                val tutorial=parse(line) ?: return@mapNotNull null
                if(english) tutorial else {
                    val translated=localized[tutorial.category to tutorial.title] ?: error("Missing tutorial localization")
                    malayCopy(tutorial,translated)
                }
            }.toList()
        }
    }.getOrDefault(emptyList())

    private fun malayCopy(t:CortexTutorial,fields:List<String>):CortexTutorial {
        val (category,title,expected,recovery)=fields
        val steps=t.steps
        return t.copy(category=category,title=title,level=if(t.level=="Expert")"Pakar" else "Lanjutan",introduction=expected,steps=listOf(
            steps[0].copy(title="Objektif",explanation=title+". "+expected),
            steps[1].copy(title="Prasyarat",explanation="Gunakan sesi Cortex Ubuntu yang telah dimulakan dan alat yang diperlukan. Sesetengah alat memerlukan pemasangan dan mungkin tidak tersedia pada peranti tertentu.",expected="Laluan yang diresolusi; jika tiada, semak Packages atau Doctor."),
            steps[2].copy(title="Skop",explanation="Sahkan direktori semasa. Gunakan projek sesuai atau fixture sementara; ganti laluan contoh sebelum menjalankan.",expected="Laluan ruang kerja sasaran dipaparkan."),
            steps[3].copy(title="Latihan",explanation="Semak arahan sebelum menampal. Arahan rangkaian memerlukan sambungan; alat build mungkin menggunakan CPU atau mengemas kini cache sendiri.",expected=expected),
            steps[4].copy(title="Pengesahan",explanation="Jalankan semakan bebas dan bandingkan hasil sebenar dengan latihan."),
            steps[5].copy(title="Tafsiran",explanation="Rekod output dan kod keluar yang diperhatikan; kejayaan tidak dijamin hanya kerana arahan disenaraikan. "+expected),
            steps[6].copy(title="Penyelesaian masalah & pemulihan",explanation=recovery)
        ))
    }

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
