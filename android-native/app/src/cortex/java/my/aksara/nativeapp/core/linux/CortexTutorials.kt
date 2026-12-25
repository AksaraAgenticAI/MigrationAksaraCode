package my.aksara.nativeapp.core.linux

/** One text in both languages. */
internal data class Bilingual(val en:String,val ms:String) { fun text(english:Boolean)=if(english)en else ms }
internal data class CortexTutorialStep(val text:Bilingual,val command:String="")
/** A place a tutorial opens: [route] is a workspace page, or the terminal itself. */
internal enum class CortexTutorialPlace(val label:String,val route:String) {
    TERMINAL("Terminal",""),SSH("SSH","SSH"),GITHUB("GitHub","GitHub"),UBUNTU("Ubuntu","Settings:Ubuntu"),
    OPENCODE("OpenCode","Settings:OpenCode"),HERMES("Hermes","Settings:Hermes"),PACKAGES("Packages","Packages"),
    DOCTOR("Doctor","Doctor"),KEYBOARD("Keyboard","Settings:Keyboard"),STORAGE("Storage","Storage"),
    MONITOR("System Monitor","Settings:Runtime"),PROJECTS("Projects","Projects"),BACKUP("Backup","Backup")
}
internal data class CortexTutorial(
    val id:String,val category:Bilingual,val title:Bilingual,val introduction:Bilingual,
    val steps:List<CortexTutorialStep>,val trouble:Bilingual,val place:CortexTutorialPlace
) {
    fun matches(query:String,english:Boolean):Boolean {
        val words=query.trim().split(Regex("\\s+")).filter{it.isNotEmpty()}
        val content=(listOf(category,title,introduction,trouble)+steps.map{it.text}).joinToString("\n"){it.text(english)}+
            "\n"+steps.joinToString("\n"){it.command}+"\n"+place.label
        return words.all{content.contains(it,ignoreCase=true)}
    }
}

private fun b(en:String,ms:String)=Bilingual(en,ms)
private fun s(en:String,ms:String,command:String="")=CortexTutorialStep(Bilingual(en,ms),command)

/**
 * How to use Cortex, in the order a new person needs it. No command here runs by itself. A name in “ ” is a label on
 * the screen: CortexTutorialsTest checks that every one of them, every place and every Aksara command still exists.
 */
internal object CortexTutorials {
    private val start=b("Getting Started","Mula Di Sini")
    private val terminal=b("Terminal","Terminal")
    private val github=b("GitHub","GitHub")
    private val ssh=b("SSH","SSH")
    private val opencode=b("OpenCode","OpenCode")
    private val hermes=b("Hermes","Hermes")
    private val packages=b("Packages","Pakej")
    private val projects=b("Projects","Projek")
    private val storage=b("Storage","Storan")
    private val repair=b("When Something Fails","Bila Ada Masalah")

    val all=listOf(
        CortexTutorial("install-ubuntu",start,b("Install Ubuntu","Pasang Ubuntu"),
            b("Cortex runs a real Ubuntu on the phone. It is installed once.","Cortex menjalankan Ubuntu sebenar dalam telefon. Pasang sekali sahaja."),listOf(
                s("Open Code at the top of the screen.","Buka Code di bahagian atas skrin."),
                s("Tap “Install Ubuntu” and keep the internet on. Each stage shows its own progress.","Tekan “Pasang Ubuntu” dan biar internet hidup. Setiap peringkat tunjuk kemajuannya sendiri."),
                s("When it is ready, type this to see the system.","Bila siap, taip ini untuk lihat sistemnya.","uname -a && cat /etc/os-release")),
            b("Tap “Retry”. If it stops at the download, check the internet and the free space.","Tekan “Cuba semula”. Kalau berhenti masa muat turun, semak internet dan ruang kosong."),CortexTutorialPlace.TERMINAL),
        CortexTutorial("find-your-way",start,b("Find your way in Cortex","Kenal ruang Cortex"),
            b("Two buttons and one line are enough.","Dua butang dan satu baris sudah cukup."),listOf(
                s("The button at the top left opens the Dashboard: SSH, GitHub, Ubuntu, OpenCode, Projects, Backup, Packages, Doctor, Keyboard and Storage.","Butang kiri atas buka Dashboard: SSH, GitHub, Ubuntu, OpenCode, Projects, Backup, Packages, Doctor, Keyboard dan Storage."),
                s("The button at the top right opens Settings, where Hermes and “System Monitor” are.","Butang kanan atas buka Settings, tempat Hermes dan “System Monitor”."),
                s("The line at the bottom takes a command, or a task in your own words.","Baris di bawah menerima arahan, atau tugasan dengan ayat sendiri.")),
            b("If the line cannot be used, Ubuntu is not ready yet. Wait, or open Doctor.","Kalau baris itu tidak boleh digunakan, Ubuntu belum sedia. Tunggu, atau buka Doctor."),CortexTutorialPlace.TERMINAL),
        CortexTutorial("command-or-task",start,b("Command or task","Arahan atau tugasan"),
            b("Cortex runs commands in the terminal and gives tasks to an agent.","Cortex jalankan arahan di terminal dan beri tugasan kepada agent."),listOf(
                s("A command runs at once.","Arahan terus dijalankan.","ls -lah"),
                s("A task is written as you would say it, for example: make a small web page about cats. Read the approval, then allow it.","Tugasan ditulis macam bercakap, contohnya: buat laman web kecil tentang kucing. Baca kelulusan, kemudian benarkan."),
                s("When Cortex is not sure, it keeps your line and asks. Choose “Run in Terminal” or “Send to Agent”.","Bila Cortex tidak pasti, ia simpan ayat anda dan bertanya. Pilih “Jalankan di Terminal” atau “Hantar kepada Agent”.")),
            b("If it says the agent is not ready, install OpenCode or Hermes first.","Kalau ia kata agen belum sedia, pasang OpenCode atau Hermes dahulu."),CortexTutorialPlace.TERMINAL),

        CortexTutorial("folders",terminal,b("Move between folders","Bergerak antara folder"),
            b("Know where you are before you change anything.","Tahu di mana anda berada sebelum ubah apa-apa."),listOf(
                s("Show the current folder and what is in it.","Lihat folder sekarang dan isinya.","pwd && ls -lah"),
                s("Make a project folder and go in.","Buat folder projek dan masuk.","mkdir -p ~/projects/demo && cd ~/projects/demo"),
                s("Go one folder up, or back home.","Naik satu folder, atau balik ke rumah.","cd ..\ncd ~")),
            b("No such file or directory means the name is different. Run ls and copy the name exactly.","No such file or directory bermaksud nama tidak sama. Jalankan ls dan ikut nama yang tepat."),CortexTutorialPlace.TERMINAL),
        CortexTutorial("files",terminal,b("Copy, rename and delete files","Salin, tukar nama dan padam fail"),
            b("Linux has no recycle bin. Look before you delete.","Linux tiada tong kitar semula. Tengok dulu sebelum padam."),listOf(
                s("Make a file and read it.","Buat fail dan baca isinya.","echo 'hello' > note.txt && cat note.txt"),
                s("Copy it, then rename the copy.","Salin, kemudian tukar nama salinan.","cp note.txt copy.txt && mv copy.txt old-note.txt"),
                s("Delete one file. -i asks first.","Padam satu fail. -i akan tanya dulu.","rm -i old-note.txt")),
            b("Permission denied: the file belongs to the system. Do not force it unless you know the file.","Permission denied: fail itu milik sistem. Jangan paksa kecuali anda kenal fail itu."),CortexTutorialPlace.TERMINAL),
        CortexTutorial("edit-file",terminal,b("Edit a file with nano","Edit fail dengan nano"),
            b("nano needs the Ctrl key, which is in the extra keys.","nano perlukan kekunci Ctrl, yang ada dalam extra keys."),listOf(
                s("Turn on “Terminal Extra Keys” in Keyboard.","Hidupkan “Terminal Extra Keys” dalam Keyboard."),
                s("Open the file.","Buka fail.","nano note.txt"),
                s("Write, then tap Ctrl and O to save, and Enter to agree.","Tulis, kemudian tekan Ctrl dan O untuk simpan, dan Enter untuk setuju."),
                s("Tap Ctrl and X to leave.","Tekan Ctrl dan X untuk keluar.")),
            b("If nano is not found, install it from Packages, group Git & Essential.","Kalau nano tiada, pasang dari Packages, kumpulan Git & Essential."),CortexTutorialPlace.KEYBOARD),
        CortexTutorial("stop-command",terminal,b("Stop a command that does not end","Hentikan arahan yang tidak habis"),
            b("Some programs keep running until they are stopped.","Sesetengah program terus berjalan sampai dihentikan."),listOf(
                s("Try it with a harmless one.","Cuba dengan yang selamat.","ping github.com"),
                s("Hold the send button to interrupt it. With extra keys on, Ctrl then C does the same.","Tekan lama butang hantar untuk hentikan. Kalau extra keys hidup, Ctrl kemudian C sama kesannya."),
                s("Inside less or a manual page, tap q.","Dalam less atau halaman manual, tekan q.")),
            b("If it still runs, find its number with this list and use kill with that number: ps -eo pid,comm","Kalau masih berjalan, cari nombornya dalam senarai ini dan guna kill dengan nombor itu: ps -eo pid,comm"),CortexTutorialPlace.TERMINAL),
        CortexTutorial("extra-keys",terminal,b("Esc, Tab, Ctrl and arrow keys","Kekunci Esc, Tab, Ctrl dan anak panah"),
            b("Two rows of keys that a phone keyboard does not have.","Dua baris kekunci yang tiada pada papan kekunci telefon."),listOf(
                s("Open Keyboard in the Dashboard and turn on “Terminal Extra Keys”.","Buka Keyboard dalam Dashboard dan hidupkan “Terminal Extra Keys”."),
                s("Tap Ctrl or Alt once: it stays lit for the next key only.","Tekan Ctrl atau Alt sekali: ia menyala untuk satu kekunci seterusnya sahaja."),
                s("The last key opens the keyboard for typing straight into the terminal.","Kekunci terakhir membuka papan kekunci untuk menaip terus ke terminal.")),
            b("The rows show only while a terminal is running.","Baris itu muncul hanya semasa terminal berjalan."),CortexTutorialPlace.KEYBOARD),
        CortexTutorial("save-output",terminal,b("Keep what the terminal showed","Simpan apa yang terminal paparkan"),
            b("One saved copy for each session, on this phone.","Satu salinan bagi setiap sesi, dalam telefon ini."),listOf(
                s("Open “System Monitor” in Settings.","Buka “System Monitor” dalam Settings."),
                s("Tap “Save Output”.","Tekan “Save Output”."),
                s("Read it later with “Saved Output”.","Baca kemudian dengan “Saved Output”.")),
            b("Only the latest part of a very long output is kept. Write a long result into a file instead: command > result.txt","Hanya bahagian terakhir output yang sangat panjang disimpan. Untuk hasil panjang, tulis ke fail: command > result.txt"),CortexTutorialPlace.MONITOR),

        CortexTutorial("github-connect",github,b("Connect GitHub","Sambung GitHub"),
            b("You sign in on GitHub's own page. Aksara never asks for your password.","Anda log masuk di halaman GitHub sendiri. Aksara tidak pernah minta kata laluan."),listOf(
                s("Open GitHub in the Dashboard. If GitHub CLI is missing, tap “Install GitHub CLI”.","Buka GitHub dalam Dashboard. Kalau GitHub CLI tiada, tekan “Install GitHub CLI”."),
                s("Tap “Connect GitHub” and send the command it prepares.","Tekan “Connect GitHub” dan hantar arahan yang disediakan."),
                s("Copy the one-time code, open the page and enter the code there.","Salin kod sekali guna, buka halamannya dan masukkan kod di situ."),
                s("Return to GitHub and tap “Verify Connection”. Your account name appears.","Balik ke GitHub dan tekan “Verify Connection”. Nama akaun anda dipaparkan.")),
            b("If git still asks for a password, tap “Setup Git Credentials”.","Kalau git masih minta kata laluan, tekan “Setup Git Credentials”."),CortexTutorialPlace.GITHUB),
        CortexTutorial("github-identity",github,b("Your name on commits","Nama anda pada commit"),
            b("Git refuses to commit until it knows your name. Needed once.","Git tidak mahu commit selagi tidak tahu nama anda. Sekali sahaja."),listOf(
                s("Put in your own name and e-mail.","Masukkan nama dan e-mel anda sendiri.","git config --global user.name \"Your Name\"\ngit config --global user.email \"you@example.com\""),
                s("Check it.","Semak.","git config --global --list"),
                s("To keep your e-mail private, use the noreply address in GitHub, Settings, Emails.","Kalau tidak mahu e-mel didedahkan, guna alamat noreply di GitHub, Settings, Emails.")),
            b("Commits already made keep their old name.","Commit yang sudah dibuat kekal dengan nama lama."),CortexTutorialPlace.TERMINAL),
        CortexTutorial("github-clone",github,b("Get a repository","Ambil repository"),
            b("Works after GitHub is connected, also for private repositories.","Boleh selepas GitHub bersambung, termasuk repository peribadi."),listOf(
                s("Go to the projects folder. “Open Projects Folder” in GitHub does the same.","Masuk folder projek. “Open Projects Folder” dalam GitHub sama kesannya.","mkdir -p ~/projects && cd ~/projects"),
                s("Replace OWNER/REPOSITORY with the real name.","Ganti OWNER/REPOSITORY dengan nama sebenar.","gh repo clone OWNER/REPOSITORY"),
                s("Go in and look at its state.","Masuk dan lihat keadaannya.","cd REPOSITORY && git status")),
            b("Could not resolve to a Repository: the name is wrong, or this account may not see it. dubious ownership: go into the folder and tap “Trust Current Repository”.","Could not resolve to a Repository: nama salah, atau akaun ini tiada akses. dubious ownership: masuk folder itu dan tekan “Trust Current Repository”."),CortexTutorialPlace.GITHUB),
        CortexTutorial("github-push",github,b("Send your changes","Hantar perubahan"),
            b("A branch keeps main safe until you are sure.","Branch menjaga main sampai anda pasti."),listOf(
                s("Start a branch.","Mula satu branch.","git switch -c my-change"),
                s("Look at what changed before you keep it.","Tengok perubahan sebelum simpan.","git status && git diff"),
                s("Keep the changes.","Simpan perubahan.","git add . && git commit -m \"Describe the change\""),
                s("Send the branch to GitHub.","Hantar branch ke GitHub.","git push -u origin my-change"),
                s("Open a pull request.","Buka pull request.","gh pr create --web")),
            b("Rejected, fetch first: someone else pushed. Run git pull --rebase, then push again. Never commit a key or password.","Rejected, fetch first: orang lain sudah push. Jalankan git pull --rebase, kemudian push semula. Jangan commit kunci atau kata laluan."),CortexTutorialPlace.TERMINAL),

        CortexTutorial("ssh-key",ssh,b("Make an SSH key","Buat kunci SSH"),
            b("A key opens your server without sending a password.","Kunci membuka server tanpa menghantar kata laluan."),listOf(
                s("Make it. Set a passphrase if you can.","Buat kunci. Letak passphrase kalau boleh.","ssh-keygen -t ed25519"),
                s("Show the public half. Only this line is shared.","Lihat bahagian awam. Hanya baris ini boleh dikongsi.","cat ~/.ssh/id_ed25519.pub"),
                s("Add that line to ~/.ssh/authorized_keys on the server.","Tambah baris itu ke ~/.ssh/authorized_keys pada server.")),
            b("ssh-keygen not found: install openssh-client from Packages. The file without .pub is private: never send it to anyone.","ssh-keygen tiada: pasang openssh-client dari Packages. Fail tanpa .pub adalah peribadi: jangan beri kepada sesiapa."),CortexTutorialPlace.TERMINAL),
        CortexTutorial("ssh-connect",ssh,b("Connect to a server","Sambung ke server"),
            b("Cortex connects only to a server whose key you have checked.","Cortex hanya bersambung ke server yang kuncinya sudah anda semak."),listOf(
                s("On the server, show its public host key.","Pada server, paparkan host key awamnya.","cat /etc/ssh/ssh_host_ed25519_key.pub"),
                s("In SSH tap “Add Connection”. Fill in the host, user name and project folder, and paste that key.","Dalam SSH tekan “Add Connection”. Isi host, nama pengguna dan folder projek, dan tampal kunci itu."),
                s("Compare the fingerprint with the server's own, tick the box and tap “Register”.","Bandingkan fingerprint dengan server, tandakan kotak dan tekan “Register”."),
                s("Tap “Verify Connection”. For a password, use “Authenticate in Terminal”.","Tekan “Verify Connection”. Untuk kata laluan, guna “Authenticate in Terminal”.")),
            b("Refused: check the address, the port and that sshd is running. Rejected host key: stop, and ask the person who runs the server.","Refused: semak alamat, port dan sama ada sshd berjalan. Host key ditolak: berhenti, dan tanya orang yang menjaga server."),CortexTutorialPlace.SSH),
        CortexTutorial("ssh-work",ssh,b("Work on the server","Buat kerja pada server"),
            b("Tasks and files can use the server instead of the phone.","Tugasan dan fail boleh guna server, bukan telefon."),listOf(
                s("Tap “Use SSH in Code” on a verified server.","Tekan “Use SSH in Code” pada server yang disahkan."),
                s("“Project Terminal” opens a shell there, and “SFTP” moves files.","“Project Terminal” buka shell di sana, dan “SFTP” pindahkan fail."),
                s("“Switch to Local” brings you back to the phone.","“Switch to Local” bawa anda balik ke telefon.")),
            b("An agent task needs the agent on the server too.","Tugasan agent perlukan agent pada server juga."),CortexTutorialPlace.SSH),

        CortexTutorial("opencode-install",opencode,b("Install OpenCode","Pasang OpenCode"),
            b("OpenCode writes and changes code inside Ubuntu.","OpenCode menulis dan mengubah kod dalam Ubuntu."),listOf(
                s("Open OpenCode in the Dashboard and tap “Open OpenCode”.","Buka OpenCode dalam Dashboard dan tekan “Open OpenCode”."),
                s("Tap “Install & Verify Agent”, read what it does and allow it.","Tekan “Pasang & Sahkan Agent”, baca apa yang dibuat dan benarkan."),
                s("Check it from the terminal.","Semak dari terminal.","aksara-agents status")),
            b("Tap “Repair & Verify Agent”. Your profiles are kept.","Tekan “Baiki & Sahkan Agent”. Profil anda dikekalkan."),CortexTutorialPlace.OPENCODE),
        CortexTutorial("opencode-key",opencode,b("Use your own AI key","Guna kunci AI sendiri"),
            b("A key from your provider. It is stored encrypted on this phone.","Kunci daripada provider anda. Ia disimpan disulitkan dalam telefon ini."),listOf(
                s("Open OpenCode in the Dashboard and tap “Your Own API Key”.","Buka OpenCode dalam Dashboard dan tekan “Your Own API Key”."),
                s("Choose the provider, write the model ID and paste the key.","Pilih provider, tulis ID model dan tampal kunci."),
                s("Tap “Save Profile”, then “Test Connection”. The test uses a little of your quota.","Tekan “Save Profile”, kemudian “Test Connection”. Ujian guna sedikit kuota anda.")),
            b("“Check Model Catalog” tells whether the key works and whether the model exists.","“Check Model Catalog” beritahu sama ada kunci berfungsi dan model itu wujud."),CortexTutorialPlace.OPENCODE),
        CortexTutorial("opencode-task",opencode,b("Give OpenCode a good task","Beri OpenCode tugasan yang baik"),
            b("Say the result, where it is and what must not change.","Beritahu hasil, tempat dan apa yang tidak boleh berubah."),listOf(
                s("Go to the project and save its state first.","Masuk projek dan simpan keadaannya dulu.","cd ~/projects/demo && git status"),
                s("Write the task, for example: add a dark theme to index.html, do not touch script.js.","Tulis tugasan, contohnya: tambah tema gelap pada index.html, jangan usik script.js."),
                s("Read each approval before you allow it.","Baca setiap kelulusan sebelum benarkan."),
                s("Check what really changed.","Semak apa yang betul-betul berubah.","git diff --stat && git diff")),
            b("If it went wrong, throw away the change to one file with git restore and its name.","Kalau tersilap, buang perubahan satu fail dengan git restore dan namanya."),CortexTutorialPlace.OPENCODE),

        CortexTutorial("hermes-install",hermes,b("Install and ask Hermes","Pasang dan tanya Hermes"),
            b("Hermes plans and works through longer tasks. Without your own key it looks for a free model.","Hermes merancang dan membuat tugasan panjang. Tanpa kunci sendiri ia mencari model percuma."),listOf(
                s("Open Hermes in Settings and tap “Open Hermes Agent”.","Buka Hermes dalam Settings dan tekan “Open Hermes Agent”."),
                s("Tap “Install & Verify Agent” and wait. This is a large download.","Tekan “Pasang & Sahkan Agent” dan tunggu. Muat turunnya besar."),
                s("Write a task with a clear end, for example: compare two note apps in a table.","Tulis tugasan yang ada penghujung, contohnya: bandingkan dua app nota dalam jadual.")),
            b("Run Hermes' own check in the terminal: aksara-agents doctor","Jalankan semakan Hermes sendiri di terminal: aksara-agents doctor"),CortexTutorialPlace.HERMES),
        CortexTutorial("hermes-backup",hermes,b("Back up Hermes","Backup Hermes"),
            b("Its memory and settings in one file.","Memori dan tetapannya dalam satu fail."),listOf(
                s("Close every Hermes session.","Tutup semua sesi Hermes."),
                s("Make the backup and type SETUJU when it asks.","Buat backup dan taip SETUJU bila ditanya.","aksara-agents backup hermes"),
                s("Keep the file private: it holds your API keys.","Simpan fail itu sebagai peribadi: ia mengandungi kunci API anda.")),
            b("If it says the session is busy, a Hermes session is still open.","Kalau ia kata sesi sibuk, masih ada sesi Hermes yang terbuka."),CortexTutorialPlace.TERMINAL),

        CortexTutorial("packages-group",packages,b("Install the developer tools","Pasang alat pembangun"),
            b("Git, Python, Node.js, compilers and more, by group.","Git, Python, Node.js, compiler dan lain-lain, ikut kumpulan."),listOf(
                s("Open Packages in the Dashboard. Each group shows how many are installed.","Buka Packages dalam Dashboard. Setiap kumpulan tunjuk berapa yang sudah dipasang."),
                s("Open a group and tap “Install Missing Packages”, or take all with “Install All Developer Tools”.","Buka satu kumpulan dan tekan “Install Missing Packages”, atau ambil semua dengan “Install All Developer Tools”."),
                s("The command appears in the line below. Send it to begin.","Arahan muncul di baris bawah. Hantar untuk mula.")),
            b("Could not get lock: another installation is still running. Wait, then send it again.","Could not get lock: pemasangan lain masih berjalan. Tunggu, kemudian hantar semula."),CortexTutorialPlace.PACKAGES),
        CortexTutorial("packages-search",packages,b("Find and install any package","Cari dan pasang pakej lain"),
            b("pkg is a short way to use Ubuntu's own package manager.","pkg ialah cara ringkas guna pengurus pakej Ubuntu sendiri."),listOf(
                s("Refresh the list, then search.","Segarkan senarai, kemudian cari.","pkg update && pkg search tree"),
                s("Install it.","Pasang.","pkg install tree"),
                s("Remove it again.","Buang semula.","pkg remove tree")),
            b("Unable to locate package: run pkg update, and check the spelling.","Unable to locate package: jalankan pkg update, dan semak ejaan."),CortexTutorialPlace.TERMINAL),

        CortexTutorial("python",projects,b("Start a Python project","Mula projek Python"),
            b("A virtual environment keeps each project's packages apart.","Virtual environment mengasingkan pakej setiap projek."),listOf(
                s("Make the project and its environment.","Buat projek dan environment.","mkdir -p ~/projects/python-demo && cd ~/projects/python-demo && python3 -m venv .venv"),
                s("Turn it on. (.venv) appears before the prompt.","Hidupkan. (.venv) muncul sebelum prompt.","source .venv/bin/activate"),
                s("Install a package and write down the versions.","Pasang pakej dan catat versinya.","python -m pip install requests && python -m pip freeze > requirements.txt")),
            b("externally-managed-environment: the environment is not on. Run the second step again.","externally-managed-environment: environment belum hidup. Jalankan semula langkah kedua."),CortexTutorialPlace.TERMINAL),
        CortexTutorial("node",projects,b("Start a Node.js project","Mula projek Node.js"),
            b("A small web server, tried from the same terminal.","Server web kecil, dicuba dari terminal yang sama."),listOf(
                s("Make the project.","Buat projek.","mkdir -p ~/projects/node-demo && cd ~/projects/node-demo && npm init -y"),
                s("Write a server.","Tulis server.","echo \"require('http').createServer((q,r)=>r.end('Hello from Cortex')).listen(3000)\" > server.js"),
                s("Run it in the background and ask it for its page.","Jalankan di latar belakang dan minta halamannya.","node server.js & sleep 1; curl http://localhost:3000"),
                s("Stop it again.","Hentikan semula.","kill %1")),
            b("EADDRINUSE: port 3000 is already used. Stop the earlier server, or change the number. Aksara's Browser opens encrypted pages only, so test local pages with curl.","EADDRINUSE: port 3000 sudah digunakan. Hentikan server tadi, atau tukar nombornya. Browser Aksara hanya buka halaman disulitkan, jadi uji halaman tempatan dengan curl."),CortexTutorialPlace.TERMINAL),

        CortexTutorial("projects-page",projects,b("Keep your projects in one place","Semua projek di satu tempat"),
            b("The Projects card shows each folder in ~/projects, its branch and what changed.","Kad Projects tunjuk setiap folder dalam ~/projects, branch dan perubahannya."),listOf(
                s("Tap “New Folder”, or “Clone from GitHub” and type OWNER/REPOSITORY. The Terminal shows the work.","Tekan “Folder Baru”, atau “Clone dari GitHub” dan taip OWNER/REPOSITORY. Terminal tunjuk kerjanya."),
                s("Tap a project to go there in the Terminal, give an agent a “New Task”, or see its files.","Tekan satu projek untuk ke situ dalam Terminal, beri agen “Tugasan Baru”, atau lihat failnya."),
                s("“Changes” shows what Git says: added lines in green, removed lines in red.","“Perubahan” tunjuk apa kata Git: baris ditambah hijau, baris dibuang merah.")),
            b("Unknown instead of a number: Git does not trust the folder. Go into it and tap “Trust Current Repository” in GitHub.","Tidak diketahui, bukan nombor: Git belum percaya folder itu. Masuk ke dalamnya dan tekan “Trust Current Repository” dalam GitHub."),CortexTutorialPlace.PROJECTS),

        CortexTutorial("cortex-backup",storage,b("Back up your Ubuntu files","Backup fail Ubuntu anda"),
            b("One locked file with your projects, scripts and settings.","Satu fail berkunci berisi projek, skrip dan tetapan anda."),listOf(
                s("Open Backup, tap “Back up” and write a long passphrase twice.","Buka Backup, tekan “Buat backup” dan tulis kata laluan panjang dua kali."),
                s("Tap “Save the file” and choose a place outside this phone.","Tekan “Simpan fail” dan pilih tempat di luar telefon ini."),
                s("On the new phone install Ubuntu, then tap “Restore” in Backup. The files go into a new folder.","Di telefon baharu pasang Ubuntu, kemudian tekan “Pulihkan” dalam Backup. Failnya masuk ke folder baharu."),
                s("Look at what came back, then move what you need.","Lihat apa yang kembali, kemudian pindahkan yang perlu.","ls -la ~/restored-*")),
            b("SSH keys and sign-ins are not in the file. Sign in again, and install packages again with Packages.","Kunci SSH dan log masuk tiada dalam fail. Log masuk semula, dan pasang semula pakej melalui Packages."),CortexTutorialPlace.BACKUP),
        CortexTutorial("phone-files",storage,b("Use the phone's files in Ubuntu","Guna fail telefon dalam Ubuntu"),
            b("Photos and downloads become folders in the terminal.","Gambar dan muat turun menjadi folder dalam terminal."),listOf(
                s("Open Storage and tap “Allow Access”. Android asks you to confirm.","Buka Storage dan tekan “Benarkan Akses”. Android akan minta pengesahan."),
                s("Check that it works.","Semak sama ada berfungsi.","aksara-setup-storage --check"),
                s("Look in Download.","Tengok dalam Download.","ls /storage/emulated/0/Download")),
            b("Permission denied: the access is off again in Android's settings. Allow it once more.","Permission denied: akses sudah dimatikan dalam tetapan Android. Benarkan sekali lagi."),CortexTutorialPlace.STORAGE),
        CortexTutorial("import-export",storage,b("Bring in and take out one file","Bawa masuk dan keluar satu fail"),
            b("Works without access to all your files.","Boleh tanpa akses kepada semua fail anda."),listOf(
                s("In Storage tap “Import” and choose a file.","Dalam Storage tekan “Import” dan pilih fail."),
                s("Choose a file in the list and tap “Open / Preview” to see it.","Pilih fail dalam senarai dan tekan “Buka / Pratonton” untuk melihatnya."),
                s("Tap “Export” to save it on the phone.","Tekan “Eksport” untuk simpan ke telefon.")),
            b("One file may be up to 256 MiB. For more, use the phone's files in the terminal.","Satu fail boleh sampai 256 MiB. Untuk lebih besar, guna fail telefon dalam terminal."),CortexTutorialPlace.STORAGE),
        CortexTutorial("free-space",storage,b("Free some space","Kosongkan ruang"),
            b("Find what is big before you delete anything.","Cari yang besar dulu sebelum padam apa-apa."),listOf(
                s("In Storage tap “Clean Installer Cache”.","Dalam Storage tekan “Bersihkan Cache Pemasang”."),
                s("Clear downloaded packages.","Kosongkan pakej yang dimuat turun.","pkg clean"),
                s("Show the largest folders in your home.","Lihat folder terbesar dalam rumah anda.","du -h -d 1 ~ | sort -h | tail")),
            b("No space left on device: clean the cache first, then try again.","No space left on device: bersihkan cache dulu, kemudian cuba semula."),CortexTutorialPlace.STORAGE),

        CortexTutorial("doctor",repair,b("Check everything with Doctor","Semak semua dengan Doctor"),
            b("One run checks Runtime, Development, Package Management and Network.","Satu larian menyemak Runtime, Development, Package Management dan Network."),listOf(
                s("Open Doctor and run “Run Diagnostics”.","Buka Doctor dan jalankan “Run Diagnostics”."),
                s("Tap a category that did not pass to see the reason.","Tekan kategori yang tidak lulus untuk lihat sebabnya."),
                s("“Runtime Event Journal” shows what happened before.","“Runtime Event Journal” tunjuk apa yang berlaku sebelum ini.")),
            b("Doctor repairs nothing by itself. It tells which repair to use.","Doctor tidak membaiki sendiri. Ia beritahu pembaikan mana yang perlu."),CortexTutorialPlace.DOCTOR),
        CortexTutorial("repair-packages",repair,b("Repair broken packages","Baiki pakej rosak"),
            b("For an installation that was cut off. Nothing is removed.","Untuk pemasangan yang terputus. Tiada apa dibuang."),listOf(
                s("In Doctor run “Repair APT”, or send this.","Dalam Doctor jalankan “Repair APT”, atau hantar ini.","aksara-doctor --repair-apt"),
                s("Type SETUJU when it asks.","Taip SETUJU bila ditanya."),
                s("Try the installation again.","Cuba pemasangan sekali lagi.","pkg update")),
            b("If it stops again, copy the last lines and use “Report a Problem” in Settings.","Kalau berhenti lagi, salin baris terakhir dan guna “Report a Problem” dalam Settings."),CortexTutorialPlace.DOCTOR),
        CortexTutorial("reinstall-ubuntu",repair,b("Start again with a clean Ubuntu","Mula semula dengan Ubuntu bersih"),
            b("The last resort. Everything inside Ubuntu is deleted.","Jalan terakhir. Semua dalam Ubuntu akan dipadam."),listOf(
                s("Export or push the work you want to keep.","Eksport atau push kerja yang anda mahu simpan."),
                s("Open Ubuntu in the Dashboard and tap “Uninstall Ubuntu”. Read the warning, then confirm.","Buka Ubuntu dalam Dashboard dan tekan “Nyahpasang Ubuntu”. Baca amaran, kemudian sahkan."),
                s("Install Ubuntu again.","Pasang Ubuntu semula.")),
            b("Chats, writings and settings of Aksara are outside Ubuntu and stay.","Chat, tulisan dan tetapan Aksara berada di luar Ubuntu dan kekal."),CortexTutorialPlace.UBUNTU)
    )

    fun search(query:String,english:Boolean):List<CortexTutorial> = all.filter{it.matches(query,english)}
    fun find(id:String):CortexTutorial? = all.firstOrNull{it.id==id}
}
