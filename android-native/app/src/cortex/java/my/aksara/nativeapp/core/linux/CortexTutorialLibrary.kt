package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

internal data class CortexTutorialStep(val title:String,val explanation:String,val command:String="",val expected:String="")
internal data class CortexTutorial(val category:String,val title:String,val level:String,val introduction:String,val steps:List<CortexTutorialStep>)
private val cortexTutorials=listOf(
    CortexTutorial("Git & GitHub","Connect GitHub","Beginner → Advanced","Sambungkan Ubuntu kepada GitHub menggunakan SSH. Jangan kongsi private key atau access token.",listOf(
        CortexTutorialStep("1 · Install Git","Semak Git dahulu. Jika tiada, gunakan package manager Cortex yang disokong.","git --version","Versi Git dipaparkan. Jika tiada, buka Packages dan semak Git."),
        CortexTutorialStep("2 · Set identity","Nama dan e-mel ini akan dipaparkan pada commit.","git config --global user.name \"Your Name\"\ngit config --global user.email \"you@example.com\"","Semak dengan git config --global --list."),
        CortexTutorialStep("3 · Create SSH key","Bina key pair. Tetapkan passphrase jika boleh.","ssh-keygen -t ed25519 -C \"you@example.com\"","Private key kekal dalam id_ed25519; public key berakhir dengan .pub."),
        CortexTutorialStep("4 · Add public key","Salin public key sahaja dan tambah di GitHub → Settings → SSH and GPG keys.","cat ~/.ssh/id_ed25519.pub","Jangan upload private key."),
        CortexTutorialStep("5 · Verify connection","Uji authentication selepas public key ditambah.","ssh -T git@github.com","GitHub mengesahkan akaun. Mesej shell access disabled adalah normal."),
        CortexTutorialStep("6 · Clone repository","Gantikan USER dan REPOSITORY dengan nama sebenar.","git clone git@github.com:USER/REPOSITORY.git","Folder repository dimuat turun."),
        CortexTutorialStep("7 · First push","Commit perubahan dan push ke branch yang betul.","git add . && git commit -m \"Initial commit\" && git push -u origin main","Commit muncul pada GitHub jika push berjaya."),
        CortexTutorialStep("8 · Advanced: inspect remote","Semak URL remote dan branch sebelum operasi yang mengubah repo.","git remote -v && git branch --show-current","Pastikan remote dan branch betul.")
    )),
    CortexTutorial("Linux Fundamentals","Linux Fundamentals","Beginner → Intermediate","Kenali filesystem, direktori, permission dan package management.",listOf(
        CortexTutorialStep("Navigate folders","Lihat lokasi dan kandungan folder.","pwd && ls -lah","Path dan hidden files dipaparkan."),
        CortexTutorialStep("Create and move","Cipta folder projek dan masuk ke dalamnya.","mkdir -p ~/projects/demo && cd ~/projects/demo","Folder demo tersedia."),
        CortexTutorialStep("Inspect permissions","Lihat permission dan owner fail.","ls -l","Permission dipaparkan dalam bentuk rwx."),
        CortexTutorialStep("Preview package changes","Simulasikan pemasangan sebelum membuat perubahan pakej.","apt-get -s install git","Cadangan operasi dipaparkan; tiada perubahan pakej.")
    )),
    CortexTutorial("Python Development","Build with Python","Beginner → Advanced","Sediakan virtual environment supaya dependency projek tidak bercampur dengan sistem.",listOf(
        CortexTutorialStep("Check Python","Semak Python 3 dan pip.","python3 --version && python3 -m pip --version","Versi dipaparkan."),
        CortexTutorialStep("Create environment","Bina projek dan virtual environment.","mkdir -p ~/projects/python-demo && cd ~/projects/python-demo && python3 -m venv .venv","Folder .venv menyimpan dependency."),
        CortexTutorialStep("Activate","Aktifkan environment sebelum install package.","source .venv/bin/activate","Prompt shell biasanya menunjukkan (.venv)."),
        CortexTutorialStep("Install and freeze","Pasang dependency dan simpan versi.","python -m pip install requests && python -m pip freeze > requirements.txt","requirements.txt boleh digunakan semula.")
    )),
    CortexTutorial("Node.js Development","Build with Node.js","Beginner → Advanced","Bina projek JavaScript dengan package manifest dan dependency tempatan.",listOf(
        CortexTutorialStep("Check runtime","Semak Node.js dan npm.","node --version && npm --version","Versi dipaparkan."),
        CortexTutorialStep("Initialize project","Cipta folder dan package.json.","mkdir -p ~/projects/node-demo && cd ~/projects/node-demo && npm init -y","package.json menjadi manifest projek."),
        CortexTutorialStep("Install dependency","Pasang dependency tempatan.","npm install express","Dependency direkodkan dalam package.json."),
        CortexTutorialStep("Inspect scripts","Lihat scripts yang tersedia.","npm run","npm memaparkan scripts projek.")
    )),
    CortexTutorial("Android Development","Android Project Basics","Beginner → Advanced","Fahami struktur projek Android, Gradle dan pemeriksaan build.",listOf(
        CortexTutorialStep("Inspect project","Kenal pasti root project dan fail Gradle.","find . -maxdepth 2 -name 'settings.gradle*' -o -name 'build.gradle*'","Struktur Gradle dipaparkan."),
        CortexTutorialStep("Check Java","Semak JDK.","java -version","Versi Java dipaparkan."),
        CortexTutorialStep("List tasks","Semak task sebelum build.","./gradlew tasks","Senarai task projek dipaparkan."),
        CortexTutorialStep("Run tests","Jalankan unit tests.","./gradlew test","Build melaporkan test lulus atau gagal.")
    )),
    CortexTutorial("OpenCode","OpenCode Workflow","Beginner → Advanced","Rancang perubahan, semak diff dan kekalkan kawalan repository.",listOf(
        CortexTutorialStep("Open repository","Pastikan terminal berada di root repo.","pwd && git status --short","Lokasi dan working tree dapat dikenal pasti."),
        CortexTutorialStep("Launch OpenCode","Buka OpenCode dalam terminal semasa.","opencode","OpenCode bermula dalam direktori semasa."),
        CortexTutorialStep("Plan before edit","Minta pelan, fail terlibat, risiko dan ujian.","git status --short","Simpan baseline working tree."),
        CortexTutorialStep("Review changes","Audit diff dan whitespace.","git diff --check && git diff --stat","Skop perubahan dapat diaudit.")
    )),
    CortexTutorial("Hermes Agent","Hermes Agent Workflow","Beginner → Advanced","Mulakan Hermes dengan objektif jelas dan semak hasil sebelum menerimanya.",listOf(
        CortexTutorialStep("Check installation","Semak launcher Aksara.","aksara-agents status","Status launcher dipaparkan."),
        CortexTutorialStep("Run diagnostics","Semak integrasi sebelum tugasan.","aksara-agents doctor","Laporan readiness dipaparkan."),
        CortexTutorialStep("Define task","Nyatakan hasil, skop fail, larangan dan kriteria selesai.","git status --short","Working tree awal boleh dibandingkan."),
        CortexTutorialStep("Verify result","Semak diff dan ujian.","git diff --check && git status --short","Perubahan dapat diaudit.")
    )),
    CortexTutorial("AI & API Integration","Connect an AI API","Beginner → Advanced","Simpan API key dalam environment atau secret store. Jangan letak credential dalam source code atau log.",listOf(
        CortexTutorialStep("Prepare environment","Masukkan key melalui input shell yang tidak menulis nilai ke history.","read -rs AI_API_KEY; export AI_API_KEY","Input tidak dipaparkan. Jangan salin nilai sebenar ke clipboard."),
        CortexTutorialStep("Verify presence","Semak variable tanpa mencetak kandungannya.","test -n \"\$AI_API_KEY\" && echo 'API key configured'","Hanya status konfigurasi dipaparkan."),
        CortexTutorialStep("Provider request","Gunakan endpoint dan model rasmi provider.","","Rujuk dokumentasi provider untuk URL, headers dan schema."),
        CortexTutorialStep("Rotate exposed keys","Jika key terdedah, revoke dan cipta key baharu.","unset AI_API_KEY","Variable dibuang daripada shell semasa.")
    )),
    CortexTutorial("Server & Networking","Server & Networking Basics","Intermediate → Advanced","Periksa sambungan dan servis secara berperingkat.",listOf(
        CortexTutorialStep("Inspect interfaces","Lihat interface dan alamat IP.","ip addr","Interface aktif dipaparkan."),
        CortexTutorialStep("Check DNS","Semak resolusi domain.","getent hosts github.com","Alamat hasil resolusi dipaparkan."),
        CortexTutorialStep("Inspect ports","Semak servis yang sedang listen.","ss -tulpn","Port dan proses berkaitan dipaparkan."),
        CortexTutorialStep("Check services","Periksa proses tanpa mengandaikan systemd tersedia.","ps -eo pid,ppid,comm","Senarai proses yang boleh dilihat dipaparkan.")
    ))
)

/** Every bundled tutorial in one language: the guided ones first, then the advanced exercises. */
internal fun cortexTutorialCatalogue(context:android.content.Context,english:Boolean):List<CortexTutorial> =
    cortexTutorials.map{if(english)it.englishCopy() else it.malayCopy()}+CortexAdvancedTutorials.load(context,english)

@Composable
internal fun CortexTutorialLibrary(initialQuery:String="") {
    val context=LocalContext.current
    val english=uiLabel("en","ms")=="en"
    val tutorials=remember(context,english){cortexTutorialCatalogue(context,english)}
    var query by remember { mutableStateOf(initialQuery) }
    var selected by remember(english) { mutableStateOf<CortexTutorial?>(null) }
    var copied by remember { mutableStateOf("") }
    val matches=remember(query,tutorials){tutorials.filter{query.isBlank() || it.title.contains(query,true) || it.category.contains(query,true) || it.level.contains(query,true) || it.introduction.contains(query,true) || it.steps.any{step->step.command.contains(query,true)}}}
    if(selected==null) {
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            CortexSearchField(query,{query=it})
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                items(matches,key={it.category+":"+it.title}) { tutorial ->
                    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick { selected=tutorial },radius=14.dp,blur=3.dp,brush=GlassGradient,border=Color.Transparent) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text(tutorial.category,color=uiAccent(),fontSize=10.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
                            Text(tutorial.title,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=13.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
                            Text(tutorial.introduction,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=10.sp,lineHeight=15.sp,maxLines=3,overflow=TextOverflow.Ellipsis)

                        }
                    }
                }
                if(matches.isEmpty()) item { Text(uiLabel("No matching tutorials.","Tiada tutorial sepadan."),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp,modifier=Modifier.padding(12.dp)) }
            }
        }
    } else {
        val tutorial=selected!!
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Text(tutorial.title,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=16.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
            Text(tutorial.introduction,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=11.sp,lineHeight=17.sp)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                items(tutorial.steps) { step ->
                    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,blur=3.dp,brush=GlassGradient,border=Color.Transparent) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(step.title,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
                            Text(step.explanation,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=10.sp,lineHeight=15.sp)
                            if(step.command.isNotBlank()) {
                                Text(step.command,color=uiTextColor(AksaraUnifiedGlass.primary),fontFamily=FluidityTypography.mono,fontSize=10.sp,lineHeight=15.sp)
                                TextButton(onClick={CortexClipboardHistory.copy(context,step.title,step.command,persist=true);copied=step.title}) {
                                    Text(if(copied==step.title)uiLabel("Copied","Disalin") else uiLabel("Copy command","Salin arahan"),color=uiAccent())
                                }
                            }
                            if(step.expected.isNotBlank()) Text(uiLabel("Expected: ","Jangkaan: ") + step.expected,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=10.sp,lineHeight=14.sp)
                        }
                    }
                }
            }
        }
    }
}
