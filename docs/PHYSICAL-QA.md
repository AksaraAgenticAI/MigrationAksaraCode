# Semakan telefon sebenar

Emulator dan CI tidak boleh membuktikan perkara di bawah pada telefon ARM64. Tandakan setiap baris Lulus, Gagal atau Tak diuji. Untuk yang gagal, catat model telefon, versi Android dan screenshot.

## Dapatkan APK

1. GitHub → **Actions** → **Aksara Cortex Release** → buka run *Build and verify only* yang hijau. Belum ada? Tekan **Run workflow**, pilih branch dan kekalkan kedua-dua pilihan lalai.
2. Muat turun artifact **Aksara-QA-ARM64**, unzip, dan pasang `Aksara-QA-arm64.apk`. Uninstall build ujian lama dahulu, termasuk semua datanya.
3. Payload Ubuntu tidak perlu dimuat turun berasingan. Cortex mengambilnya sendiri selepas kau bersetuju.

Keperluan: ARM64, Android 12 ke atas, Wi-Fi, dan kira-kira 10 GB kosong untuk Cortex.

## A. Wajib sebelum release

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| 1 | Pasang pada telefon tanpa `io.renaissance` | Nama Aksara, satu ikon, terus ke Main Chat | "App not installed", dua ikon, atau nama Preview |
| 2 | Buka kali pertama dan tunggu 30 saat | Tiada dialog permission, tiada persetujuan provider, tiada "Allow All" | Sebarang dialog sebelum kau guna sesuatu fungsi |
| 3 | Tanya satu soalan biasa | Jawapan sebenar mengalir masuk; nama provider ada pada mesej | "connection closed before an answer arrived", mesej kosong, atau jawapan berganda |
| 4 | Core → Aksara Free Fallback | Tepat 11 provider, setiap satu dengan status sebenar | 8/13, butang activate, atau semua Offline ketika ada internet |
| 5 | Minta jawapan panjang, tekan Stop | Berhenti serta-merta, teks separuh kekal, soalan berikutnya berfungsi | Teks terus bertambah, atau soalan berikutnya tersekat |
| 6 | Buka airplane mode dan tanya; tutup airplane mode dan tekan Retry | Soalan kekal, mesej offline jelas, Retry menjawab soalan yang sama sekali sahaja | Soalan hilang, berganda, atau Retry tidak buat apa-apa |
| 7 | Tekan Microphone, tolak, kemudian cuba lagi dan benarkan | Permission ditanya ketika itu sahaja; dictation berfungsi selepas dibenarkan | Tersekat selepas menolak |
| 8 | Attachments → Camera, benarkan, ambil satu gambar | Aplikasi kamera telefon terbuka; gambar masuk sebagai lampiran | Kamera tidak terbuka, gambar hilang selepas kembali ke Aksara, atau crash |
| 10 | Code → Install Ubuntu, dengan Wi-Fi | Muat turun ±1.8 GB, SHA-256 disahkan, terminal terbuka | HTTP 404, digest tak sama, atau muat turun berulang dari kosong |
| 11 | Terminal: `uname -m`, `cat /etc/os-release`, `python3 --version`, `git --version` | `aarch64`, Ubuntu 26.04, dan versi sebenar | "Exec format error", "not found", atau terminal mati |
| 12 | `sudo apt update && sudo apt install -y tree`, kemudian `tree --version` | Pakej dipasang dan boleh dijalankan | Ralat dpkg atau pakej separuh dipasang |
| 13 | `echo ok > ~/ujian.txt`, tutup paksa aplikasi, buka semula, `cat ~/ujian.txt` | `ok`, tanpa pasang semula Ubuntu | Fail hilang atau Ubuntu diminta semula |

## B. Tambahan

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| 14 | Tekan lama satu jawapan → Details → Intelligence Inspector | Provider, model dan masa sebenar bagi jawapan itu | Kosong atau provider yang salah |
| 15 | Settings → Audio: Android Speech, kemudian Sherpa dalam airplane mode | Kedua-duanya menyalin suara; Sherpa tanpa internet | Kosong, atau mikrofon kekal aktif |
| 16 | Voice Chat | Perbualan dua hala; tamat bila ditutup | Audio atau mikrofon kekal selepas ditutup |
| 17 | Core → Askesis: muat turun (±105 MB), aktifkan, airplane mode, tanya "hai" | Status jadi Active, jawapan ringkas pada peranti. Perlahan itu biasa | Tersekat pada Validating, atau crash |
| 18 | "Ingat, projek aku bernama Angsana". Perbualan baharu: "Apa nama projek aku?" | Angsana. Berfungsi tanpa Askesis | Tidak ingat, atau meminta Askesis |
| 19 | Core → Dreaming Memory, kemudian kembali ke Core → E5 | Kawalan memori dan status E5 berasingan, status E5 boleh dibaca | Status bercanggah |
| 21 | Usap ruang kosong dalam Chat, kemudian tatal mesej | Wallpaper pegun dan mesej boleh ditatal | Riak air muncul atau tatal tersekat |
| 22 | Goncang telefon semasa Chat terbuka | Mesej kekal pada kedudukan asal | Bubble jatuh atau wallpaper bergerak mengikut sensor |
| 22a | Buka Dashboard (ikon menu), kemudian tekan bahagian kanan, leret ke kiri, dan Back | Panel 65% di kiri dengan wallpaper tajam di kanan; ketiga-tiga cara menutupnya | Wallpaper kabur, atau panel tersekat |
| 22b | Putar telefon ketika menaip draf dengan lampiran, ketika jawapan sedang dijana, dan dalam Cortex | Draf, lampiran, jawapan dan terminal kekal; tiada kandungan di bawah notch | Kandungan hilang, terpotong atau tidak boleh ditekan |
| 23 | Bila ada build kedua dengan sijil **sama** (Release certificate), pasang di atas | Data, tetapan dan Ubuntu kekal | "App not installed" atau data hilang |

## Penutup P1.5: dua skop terakhir

Dua semakan ini wajib pada build terakhir. Keputusan telefon sebelum ini untuk fungsi lain kekal sah.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| P1 | Buka Code dengan terminal hidup | Composer di bawah, separas dengan Main Chat; terminal guna semua ruang di atasnya | Composer di atas, atau menindih baris terminal |
| P2 | Tekan composer, taip `ls`, hantar, kemudian tutup keyboard | Composer duduk di atas keyboard, output terakhir masih nampak, dan composer kembali ke tempat asal | Composer terlindung, melompat, atau ada ruang kosong |
| P3 | Explore → Cortex Ubuntu LTS → Keyboard, hidupkan Terminal Extra Keys | Extra keys di antara terminal dan composer | Bertindih |
| P4 | Settings → Customize | Tiada Visual Effects, Liquid Touch, Gravity Chat | Tetapan lama muncul |
| P5 | Usap wallpaper dan goncang telefon ketika chat ada mesej | Artwork pegun, bubble kekal pada kedudukan asal; scroll dan tap berfungsi | Simulasi air, jatuh atau parallax |
| P6 | Pilih wallpaper telefon melalui Phone Wallpaper | Android membuka chooser wallpaper hidup sistem; pilihan dalam app tidak berubah | Pelancar membuka renderer hidup dalam app |
| P7 | Pilih gambar pegun, tutup paksa aplikasi, buka semula | Pilihan kekal | Wallpaper berubah tanpa arahan |
| P8 | Hidupkan Battery Saver, dan cuba juga bila bateri bawah 20% | Wallpaper app kekal pegun, semua controls normal | Kesan dekoratif aktif |

## C. Perlu akaun luar disediakan dahulu

| # | Buat | Syarat | Tanpa syarat itu |
|---|---|---|---|
| 25 | Connectors → GitHub | Variable `AKSARA_GITHUB_MCP_CLIENT_ID` (sudah digunakan sekarang) | Hanya connector GitHub tidak tersedia |
| 26 | BYOK | API key kau sendiri | ILMU dan Aksara Free Fallback masih berfungsi |
| 27 | ILMU: tanya di Chat pada tiga telefon serentak, kemudian buka maklumat jawapan | Variable `ILMU_API_KEY` di Netlify | Aksara Free Fallback menjawab |
| 28 | ILMU habis had: set `ILMU_DAILY_LIMIT_MYR` kepada `0`, deploy, tanya; kemudian pulihkan nilai, deploy, tunggu 15 minit, tanya semula | Sama seperti 27 | Claw Free menjawab dahulu. Bila Claw Free pun habis, Free Fallback menjawab tanpa ralat. Selepas had dipulihkan, model berbayar ILMU kembali sendiri |

### Claw Free dan Usage

Syarat: gateway dan APK dengan Claw Free, dan `ILMU_API_KEY` daripada akaun yang ada pelan Claw Free. Nama model ada dalam maklumat jawapan; model Claw Free ialah `ilmu-nemo-nano`. C3 perlukan `ILMU_DAILY_LIMIT_MYR` = `0` dan deploy; pulihkan nilai itu selepas ujian.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| C1 | Tanya soalan yang sama dalam Quick Thinking dan Autonomous, sekali dalam bahasa rojak; catat masa setiap jawapan | Kedua-duanya dijawab `ilmu-glm-5.3-flash`, betul dan ikut bahasa soalan; Quick Thinking tidak lebih lambat daripada Autonomous | Dijawab `ilmu-nemo-nano` sedangkan kredit masih ada, maksud soalan salah, atau bertukar ke bahasa Indonesia |
| C2 | Dalam Quick Thinking, minta satu tindakan aplikasi (contoh: cuaca hari ini) dan satu tugasan Connector yang membaca sahaja | Tindakan dijalankan sekali dan jawapan menggunakan hasilnya; tugasan Connector dijawab `ilmu-nemo-nano` | Mengaku siap tanpa menjalankannya, dijalankan dua kali, atau teks JSON muncul dalam jawapan |
| C3 | Dengan had harian `0`: hantar satu gambar, kemudian mulakan satu projek pendek | Kedua-duanya dijawab `ilmu-nemo-nano`; gambar dihuraikan dengan betul dan projek menghasilkan fail yang lengkap | Gambar diabaikan atau direka, fail terpotong, atau terus ke Free Fallback sedangkan Claw Free masih ada |
| C4 | Settings → Usage, dan Core → ILMU | Peratus yang sama pada kedua-duanya: Today, This Week, This Month dan Claw Free (selepas jawapan Claw Free yang pertama); ikon refresh menyemak semula | Ada nilai RM, peratus berbeza, atau bar kekal selepas sumbernya habis |

## D. Dashboard dan aplikasi bersepadu

Lulus pada telefon, disahkan pemilik pada 25 Disember 2026. Kelas setiap fungsi ada dalam [FEATURE_PARITY.md](integrations/FEATURE_PARITY.md).

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| D1 | Buka Dashboard, potret dan landskap | Panel 65% di kiri, wallpaper pegun di kanan, tajuk satu baris, New Chat sentiasa di bawah | Teks kad terpotong, panel memenuhi skrin, wallpaper hilang |
| D2 | Pin, tukar nama, eksport dan padam satu chat; tutup paksa dan buka semula | Perubahan kekal | Pin atau nama hilang |
| D3 | Guna bar bawah Chat → Code → Core → Explore. Buka Browser, Literature dan Today melalui kategori Aksara Playground | Setiap aplikasi terbuka dan Back kembali ke tempat asal | Destinasi tersalah atau skrin kosong |
| D3c | Semak Bisik di empat destinasi utama. Buka Settings atau senarai chat dan kembali | Bisik di tengah header apabila kembali. Aktiviti semasa dan Stop kekal tepat | Bisik hilang selepas kembali atau menindih kawalan |
| D3d | Biarkan Main Chat rehat selama satu minit, kemudian tanya soalan yang perlukan carian web | Bisik (80 dp) memandang, menguap atau main ekor; alat masuk sekali dan kerja bergelung tanpa kembali ke pose kosong; pertukaran lembut | Gambar terpotong atau berkelip, telinga atau kaki terpotong, Bisik menindih ikon atau mesej |
| D3d | Pada profil ujian baharu, semak tema awal. Pilih Dark, buka semula aplikasi, kemudian cuba Reset to Default | Light krim pada mula dan selepas reset. Pilihan Dark kekal sebelum reset | Tema tersalah atau pilihan hilang tanpa reset |
| D3a | Browser: buka laman berita, buka tab kedua, simpan bookmark, muat turun satu fail, kemudian Incognito | Iklan disekat, muat turun siap, sejarah Incognito kosong selepas ditutup | Laman putih, iklan masih penuh, browser tertutup |
| D3b | Mochy: mainkan lagu, tekan Home, tarik panel notifikasi, kemudian buka Aksara | Kawalan lagu ada dalam panel dan Dynamic Island menunjukkan Playing | Tiada kawalan atau island kosong |
| D4 | Pusing telefon ketika jawapan mengalir, ketika menaip draf dan dalam terminal | Tiada yang hilang atau bermula semula | Jawapan terhenti, draf kosong, sesi terminal mati |
| D5 | Stream: cari, main video, popup, main audio di latar, muat turun | Semua berfungsi; Back kembali ke Aksara | Crash, video hitam |
| D5a | Stream dalam Liquid Glass, Light dan Dark: senarai, carian, menu sisi, halaman video, mini player, dialog, muat turun, Settings; kemudian tukar tema dan wallpaper dalam Aksara dan buka semula Stream | Kaca dan wallpaper sama seperti Aksara, tulisan jelas, tatal lancar | Tulisan tidak nampak, senarai tersekat-sekat, tema lama kekal |
| D6 | Editor: import dua klip, potong, tambah tajuk dan transition, eksport | Video siap boleh dimainkan dalam galeri | Kad tiada pada telefon ARM64, preview hitam, eksport gagal |
| D8 | Warden: buka, jangan hidupkan | Tiada ikon VPN | Perlindungan hidup sendiri |
| D9 | Warden: hidupkan, sekat satu aplikasi, kemudian guna chat, connector dan Cortex | Dialog VPN Android muncul; hanya aplikasi itu disekat | Aksara hilang internet |
| D10 | Warden: hidupkan Tor atau WireGuard untuk satu aplikasi | Aplikasi itu sahaja melalui laluan tersebut | Trafik terus biasa apabila Tor belum sedia |
| D14 | Weather: tukar hari, gerakkan jam, tolak izin lokasi | Ramalan sebenar; masih boleh pilih tempat sendiri | Suhu tidak berubah |
| D15 | Typewriter: menaip dengan papan kekunci skrin dan Bluetooth, kongsi PDF, tutup paksa | Draf kekal, PDF sama dengan kertas | Huruf hilang |
| D16 | Gutenberg, Words of Wisdom, Puisi | Rupa baharu, semua kandungan lama masih ada | Kulit buku tidak muncul ketika ada internet |
| D17 | Tablet, foldable atau split screen | Susun atur berubah tanpa memulakan semula kerja | Kandungan terpotong |
| D18 | Biarkan Aksara di latar satu jam tanpa membuka aplikasi bersepadu | Tiada servis atau notifikasi daripada modul itu | Bateri susut atau notifikasi muncul |
| D19 | Mochy: cari dan mainkan lagu, import satu playlist dari servis lain, buka lirik, kunci skrin, sambung fon kepala, muat turun satu lagu | Kebanyakan lagu import dipadankan; lirik bergerak ikut lagu; main di latar; Back kembali ke Aksara; lagu muat turun main tanpa internet | Senyap, crash, notifikasi hilang |
| D20 | Mochy: tukar profil, pulihkan fail transfer; kemudian semak chat, Memory dan Cortex Aksara | Hanya data Mochy berubah | **Data Aksara hilang: hentikan ujian dan lapor segera** |
| D20a | Voice Chat dengan speaker telefon, kemudian dengan fon kepala Bluetooth; tekan Dengar pada satu jawapan | Bibir Sara kena dengan suara dalam ketiga-tiga cara, bibir rapat pada b, m dan p | Bibir mendahului atau ketinggalan |
| D20b | Biarkan Voice Chat sunyi dua minit | Riak muka dan tangan Sara silih berganti dengan lembut, mata ikut senyum, kamera mendekat dan menjauh | Wajah bertukar mendadak, jari menembusi muka atau baju, kamera melompat |
| D20c | Voice Chat sunyi, seluruh badan Sara kelihatan, dua minit | Sara bertukar postur: berat pada sebelah kaki, pinggul dan bahu berlawan arah, lutut bengkok, tangan di pinggang, depan atau belakang badan; bayang ikut setiap kaki | Tapak tergelincir atau terapung, lutut patah, skirt terselak, tangan menembusi skirt |
| D20d | Mainkan lagu dalam Mochy, buka Main Chat dengan chat kosong, tarik jari di atas Sara: kiri, kanan, atas, bawah, bulatan; kemudian lepas | Sara ikut jari, mukanya kekal dalam gambar, dan dia kembali ikut rentak | Muka keluar dari gambar, badan melompat mendadak, chat ikut tergerak |
| D20e | Satu lagu rancak dan satu lagu perlahan sampai habis | Tarian lama dan baharu silih berganti; kamera berpusing, naik dan turun dengan lembut; telefon tidak tersekat | Kamera melompat atau memeningkan, skirt terselak, gambar tersekat, telefon panas |
| D20f | Biarkan Chat terbuka tanpa kerja lima minit, perhatikan Bisik | Aksi lama dan baharu silih berganti tanpa kelipan | Aksi sama berulang terus, telinga terpotong, tersekat |
| D21 | Mainkan Mochy, Stream atau audiobook, kemudian kembali ke chat | Dynamic Island memaparkan gambar dan tajuk; jeda dan main berfungsi; sentuh pill dan ia membesar di tempatnya dengan artis, masa, lagu sebelum dan seterusnya; sentuh gambar membuka aplikasi itu | Island kosong atau tajuk lama kekal |
| D22 | Eksport video dalam Editor ketika Warden hidup, kemudian kembali ke chat | Island memaparkan peratus sebenar; notifikasi Warden dan Editor kedua-duanya ada | Satu notifikasi menggantikan yang lain |

### Voice Chat: bunyi, giliran dan Bluetooth

Pemilik, 2 Januari 2027, Release 845 (94501): satu sesi stabil hampir 20 minit. Lulus juga: batuk ketika Aksara menjawab (V7), sambung dan putus fon Bluetooth (V10), bercakap dengan skrin terkunci (V13), panggilan telefon (V15) dan "sambung tadi" (V17); tarian serta kamera Sara dengan lagu Mochy; usap dan goncang Bisik. Baris lain belum dilaporkan satu-satu. Buka Voice Chat → tetapan → Audio Device → Audio Diagnostics selepas setiap ujian dan semak: mikrofon dan sambungan mesti 1.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| V1 | Tanpa Bluetooth: diam dua minit dalam bilik sunyi | Kekal Listening; tiada caption | Caption muncul, atau Thinking |
| V2 | Ulang V1 dengan kipas kuat, kemudian aircond | Kekal Listening; "Dihantar" tidak naik | Bertukar Listening dan Thinking |
| V3 | Kipas hidup, tanya soalan dengan suara biasa, kemudian perlahan | Satu soalan, satu jawapan, caption betul | Perlu menjerit, atau soalan terputus |
| V4 | Cakap "hello, hello" sahaja | Caption "hello, hello" | Ayat Mandarin, caption lain, atau arahan yang tidak disebut |
| V5 | Jawab pendek: "ya", "tak", "okay" | Diterima | Diabaikan berulang kali |
| V6 | Berhenti seketika di tengah ayat, kemudian sambung | Dijawab sebagai satu soalan | Separuh soalan hilang |
| V7 | Ketika Aksara menjawab: batuk, kemudian tanya soalan baharu | Batuk: jawapan bersambung. Soalan: jawapan berhenti dan soalan baharu dijawab | Jawapan hilang kerana batuk, atau tidak boleh dicelah |
| V8 | Speaker telefon, volume tinggi, biar Aksara menjawab panjang | Aksara tidak menjawab suaranya sendiri | Giliran baharu tanpa kau bercakap |
| V9 | Sambung fon Bluetooth, kemudian buka Voice Chat; ulang V1–V7 | Mikrofon yang dipaparkan ialah mikrofon fon; tiada pertukaran laju | Listening dan Thinking berselang-seli, atau mikrofon telefon digunakan tanpa amaran |
| V10 | Dalam perbualan: sambung, matikan, kemudian hidupkan semula fon Bluetooth | Laluan bertukar sendiri; perbualan diteruskan | Tersangkut, senyap, atau mikrofon 2 |
| V11 | Ulang dengan fon kepala Bluetooth lain dan fon berwayar | Sama seperti V9 | Sama seperti V9 |
| V12 | Berbual 20 minit, termasuk tutup skrin, tukar aplikasi dan putuskan Internet sekejap | Pulih sendiri; hijau mikrofon padam apabila ditutup | Mikrofon kekal aktif, atau telefon panas |
| V13 | Ketika berbual: Back ke Chat, tekan Home, buka aplikasi lain, kunci skrin; bercakap dalam setiap satu | Sara terus menjawab; island dan notifikasi ada Stop; sentuh island kembali ke Sara | Sesi mati, atau dia tidak lagi mendengar |
| V14 | Tamatkan dengan Stop pada island, Stop pada notifikasi, dan buang Aksara dari Recents | Semua menamatkan sesi; notifikasi dan hijau mikrofon hilang | Mikrofon kekal aktif |
| V15 | Terima panggilan telefon ketika berbual, kemudian letak | Dijeda, kemudian disambung sendiri | Sesi mati, atau kau didengar dalam panggilan |
| V16 | Minta lagu dengan suara, kemudian buka semula Voice Chat | Lagu bermain dan Voice Chat menunggu; disambung apabila dibuka | Lagu dan Sara bertindih |
| V17 | Potong jawapan panjang, kemudian kata "sambung tadi" | Disambung dari tempat ia dipotong | Bermula semula atau bertanya "sambung apa" |
| V18 | Tukar Voice Speed ke 0.80× dan 1.20× ketika Sara bercakap | Berkuat kuasa pada ayat berikut; bibir kekal kena dengan suara; kekal selepas aplikasi dibuka semula | Kelajuan tidak berubah, suara pecah, atau bibir lari |

## E. Update

Lulus pada telefon, disahkan pemilik pada 25 Disember 2026. Nombor Build pada E1 dan E4 ditambah selepas itu dan belum diuji. E4 hingga E12 memerlukan dua keluaran *Stable* bertandatangan rasmi: pasang yang pertama, kemudian terbitkan yang kedua. Bandingkan data sebelum dan selepas.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| E1 | Global Settings → Update dari Chat dan Code | Skrin yang sama, betul-betul di atas About; logo, AKSARA, nama keluaran, Current release · Build | Skrin berbeza, badge, atau nombor teknikal selain Build |
| E2 | Buka Update dalam build QA atau pembangunan | Mesej jelas bahawa build ini tidak boleh dikemas kini; tiada butang muat turun | Ralat pelik, atau muat turun bermula |
| E3 | Build rasmi, belum ada keluaran *Stable*: Check for Updates | "No official release is available yet." | Prerelease ditawarkan |
| E4 | Ada keluaran *Stable* lebih baharu dengan nama yang sama | Available release dengan nombor Build lebih tinggi, What's New yang ditulis pemilik, Download & Install | "Up to date" kerana nama sama |
| E5 | Airplane mode, kemudian Check for Updates | Mesej sambungan dan cara cuba lagi | "Up to date" |
| E6 | Download & Install; pusing telefon, tukar antara Main Chat dan Cortex, tekan Home | Muat turun terus berjalan; saiz, baki dan kelajuan betul; ada notifikasi | Bermula semula atau berhenti |
| E7 | Tekan Cancel di tengah, kemudian Download & Install lagi | Berhenti serta-merta, kemudian bersambung dari tempat yang sama | Bermula dari kosong |
| E8 | Tutup paksa Aksara di tengah muat turun; buka Update; tekan Download & Install | Keluaran masih ditunjukkan dan bersambung | Bermula dari kosong |
| E9 | Core: tarik ke bawah di paling atas, kemudian tekan kad Open Source Journal, kembali, kemudian tekan View More, cari Silero, buka satu senarai dan tekan Back | Island menyebut Refreshing; kad membuka GitHub dalam Browser; tetingkap Journal kekal pada carian yang sama selepas Back | Back menutup semuanya, atau kad tidak boleh ditekan |
| E9 | Pasang kali pertama tanpa kebenaran "install unknown apps" | Kebenaran ditanya hanya selepas pengesahan; selepas dibenarkan pemasangan bersambung, atau selepas buka semula Update jika Aksara dimulakan semula | Ditanya ketika menyemak, atau muat turun hilang |
| E10 | Batalkan dialog pemasangan Android; cuba juga tekan di luar dialog | Boleh cuba lagi tanpa muat turun semula | Tersekat pada Installing |
| E11 | Terima pemasangan | Aksara ditutup dan diganti; chat, tetapan, kunci API dan Ubuntu kekal; Update kemudian kata sudah terkini | "App not installed", atau data hilang |
| E12 | Selepas E11, semak storan aplikasi | Fail muat turun ±475 MB sudah dibuang | Storan kekal bertambah |
| E13 | Kurangkan ruang kosong bawah 1.5 GB, kemudian Download & Install | Mesej ruang tidak mencukupi sebelum muat turun | Gagal di tengah |
| E14 | Landskap, tablet dan split screen; juga tema Light dan Dark | Semua kandungan boleh dicapai dengan scroll; butang selebar kandungan | Butang terpotong |
| E15 | Mulakan muat turun dalam Update, kemudian kembali ke chat | Dynamic Island memaparkan peratus sebenar; sentuh pill, kemudian barisnya, membuka semula Update; ikon henti membatalkan | Island kosong, atau peratus beku |

## F. Settings dan Intelligence Inspector

Lulus pada telefon, disahkan pemilik pada 25 Disember 2026.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| F1 | Buka Settings dalam Main Chat, English dan Malay | Entri bernama **Audio** dan **Chat** dalam kedua-dua bahasa; Keyboard dan System Monitor turut ada; tiada Cortex, Shared Workspace, Intelligence Inspector atau Evaluation & Benchmark | Nama lama masih ada |
| F2 | Lihat hujung kanan setiap baris: Global Settings dari setiap destinasi, dan Settings → Customize | Ikon putih dan nama sahaja, sebaris dan sama jarak | Developer, Unverified, tema, bahasa atau status lain di hujung baris |
| F3 | Buka Account, Core → Aksara Free Fallback, dan setiap halaman Customize | Nama akaun, status setiap provider dan pilihan semasa ada di dalam halaman itu | Maklumat hilang terus |
| F4 | Settings → Audio, dan Settings → Chat; tukar satu pilihan, tutup paksa dan buka semula | Tajuk halaman Audio dan Chat; semua pilihan lama kekal | Pilihan kembali ke asal |
| F5 | Settings → Chat → Session, kemudian Back | Kembali ke halaman Chat | Kembali ke Main Chat, atau halaman kosong |
| F6 | Buka Attachment (+) | Camera, Photos, Documents dan Smart Clipboard dalam satu senarai; Web Search, kemudian Connector, di atas Pinned dalam Dashboard; tiada Shared Workspace | Shared Workspace masih ada |
| F7 | Tekan lama satu jawapan → Details | "This message" dengan provider, model dan masa jawapan itu | Jawapan yang salah |
| F8 | Dari F7, tukar antara Inspector, Evaluation dan Benchmark berulang kali | "Whole app" pada Evaluation dan Benchmark; bilangan permintaan dan sampel tidak berubah | Ujian bermula sendiri, atau bilangan bertambah |
| F9 | Taip `benchmark thinking` dalam Chat dengan Memory ON, kemudian buka bahagian Benchmark | Sampel baharu ada dalam Benchmark history | Sejarah tidak berubah |
| F10 | Skrol separuh dalam Evaluation, tukar bahagian dan kembali, kemudian putar telefon | Bahagian dan kedudukan skrol kekal | Kembali ke Inspector atau ke atas |
| F11 | F1, F2 dan F8 dalam landskap, tablet dan split screen | Semua baris boleh dicapai dengan skrol; pemilih bahagian sentiasa nampak | Baris terpotong, termasuk Settings dalam Cortex |

## G. Kelancaran

Belum satu pun baris ini diuji pada telefon.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| G1 | Buka chat panjang yang ada senarai, jadual, kod dan formula; skrol laju ke atas dan ke bawah beberapa kali | Lancar; setiap bubble terus kemas dan memaparkan teksnya sendiri | Tersentak, tanda `**` kelihatan sekejap, bubble melompat, atau teks bubble lain |
| G2 | Pilih wallpaper pegun, biarkan seminit dalam Main Chat, kemudian buka Weather | Artwork tidak berubah, Glass membias latar sebenar, tiada jank | Wallpaper bergerak, kaca hilang, freeze |
| G3 | Ketika jawapan panjang hampir siap, tekan Home atau tutup skrin dan buka semula; ulang lima kali | Jawapan kekal dan Aksara terus berjalan | Aksara tertutup sendiri |

## Ujian tambahan PR 362

- Main Chat dan Code. Cuba `ls`, edit fail biasa, arahan gabungan, fail luar projek dan fail .env. Pastikan hanya pemeriksaan yang dikenal pasti selamat berjalan tanpa kad. Tolak permintaan dan semak kesan pada fail.
- Main Chat. Main, jeda dan langkau lagu melalui pemain biasa tanpa kad OpenCode. Cadangan tugasan selepas bacaan laman luar masih perlu disahkan.
- Padam sembang yang ada hasil kerja, kemudian buka semula aplikasi. Semak salinan yang disimpan sendiri, hasil kongsi dan projek lain masih boleh dibuka. Ulang dengan sembang kekal.

## 06. Cortex: runtime 1.40.2

Belum satu pun baris ini diuji pada telefon. CI ARM64 dan emulasi tidak mempunyai penapis seccomp sebenar Android, SELinux atau memory tagging, jadi baris di bawah ialah bukti yang hilang. Sandarkan Ubuntu dahulu: Explore → Cortex → Storage.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| 06-1 | Pasang APK ini di atas pemasangan yang sudah ada Ubuntu, kemudian buka Code | Ubuntu terbuka tanpa muat turun semula; projek, fail dan log masuk kekal | Diminta memasang semula, atau shell tidak terbuka |
| 06-2 | Explore → Cortex → Cortex Doctor → ujian penuh | Semua PASS, FAIL 0 | Sebarang FAIL; catat namanya |
| 06-3 | Dalam Terminal: `cd /tmp && echo satu > a && ln a b && echo dua >> a && cat b` | `satu` dan `dua` | Hanya `satu` |
| 06-4 | `printf 'int main(){return 0;}' > t.c && gcc t.c -o t && ./t; echo $?`, kemudian projek Rust, Go, Java dan Node yang biasa kau guna | `0`; semua projek dibina dan berjalan | `Bad system call`, `Segmentation fault` atau `Permission denied` |
| 06-5 | `npx -y -p typescript tsc --version` | Nombor versi | `Bad system call` |
| 06-6 | Buka Ubuntu dengan Wi-Fi, tukar ke data mudah alih tanpa menutup Aksara, kemudian `getent hosts ubuntu.com` | Alamat keluar dalam kira-kira sesaat | Menunggu lama atau tiada jawapan |
| 06-7 | Jalankan `sleep 9999` dalam Terminal, tekan Stop, buka semula, kemudian `pgrep sleep` | Tiada nombor | Proses lama masih hidup |
| 06-8 | `tmux`, jalankan satu kiraan, tekan Home 30 minit, kembali | Sesi dan kiraan masih ada | Sesi hilang; catat model telefon |
| 06-9 | Beri agen tugasan kecil: benarkan satu command, tolak satu, hentikan satu tugasan di tengah | Yang dibenarkan berjalan sekali; yang ditolak tidak berjalan; yang dihenti tidak bersambung sendiri | Command berganda, atau tugasan tersekat |
| 06-10 | Backup, tambah satu fail, Restore | Fail dan projek dalam backup kembali betul | "Backup failed" walaupun ruang cukup |
| 06-11 | Pemasangan baharu: putuskan Wi-Fi sekejap ketika muat turun Ubuntu | Bersambung sendiri dari tempat yang sama | Bermula dari kosong, atau berhenti selepas satu gangguan |
| 06-12 | Gboard dan satu papan kekunci lain dalam Terminal: taip, padam, tampal beberapa baris, Ctrl, Tab, pusing telefon | Setiap aksara masuk sekali; saiz baris ikut skrin | Aksara berganda atau hilang |
| 06-13 | Telefon dengan halaman 16 KB (Android 15 ke atas), jika ada: ulang 06-1 hingga 06-4 | Sama | Aksara atau shell tidak terbuka |
| 06-14 | Code: minta agen ubah satu fail dalam projek, kemudian minta ia baca satu fail di luar projek | Ubahan dalam projek tiada kad; fail di luar projek memaparkan kad dengan laluan penuh | Kad bagi setiap ubahan biasa, atau fail luar dibaca tanpa kad |

## 07. Sentinel

Belum satu pun baris ini diuji pada telefon. Gateway baharu mesti sudah diterbitkan dengan `AKSARA_AUTH_SECRET`; langkahnya dalam [AKSARA_SENTINEL.md](AKSARA_SENTINEL.md). Guna APK yang ditandatangani untuk release, sebab binaan QA sengaja tidak mendapat tahap dipercayai.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| S1 | Pasang baharu, buka dan terus tanya satu soalan | Jawapan datang seperti biasa; tiada log masuk, kod atau dialog | Ralat "Telefon ini tidak dapat disahkan", atau tunggu lama sebelum jawapan |
| S2 | Selepas S1, jalankan `device-admin.mjs status` | Jumlah telefon berdaftar bertambah satu | Tiada perubahan walaupun gateway menjawab |
| S3 | Biarkan Aksara terbuka lebih sejam, kemudian tanya lagi | Jawapan biasa tanpa ralat | Soalan pertama selepas sejam gagal |
| S4 | Undurkan jam telefon dua hari, tutup paksa Aksara, buka dan tanya | Jawapan biasa. Betulkan jam selepas ujian | Ralat pengesahan |
| S5 | Pasang dalam airplane mode, buka, kemudian hidupkan internet dan tanya | Jawapan datang selepas ada internet | Perlu pasang semula |
| S6 | Settings → Privacy → Delete Local Chat Data, kemudian tutup, buka dan tanya | Chat, Nota Suara dan fail yang dibuat dalam chat hilang; soalan baharu dijawab | Fail atau chat lama masih ada, atau soalan baharu ditolak |
| S7 | Operator: `revoke` telefon ujian, tunggu seminit, tanya; kemudian `restore` dan tutup buka Aksara | Selepas `revoke` Free Fallback menjawab; selepas `restore` ILMU kembali | ILMU masih menjawab telefon yang ditamatkan, atau tidak kembali |
| S8 | Pulihkan backup Aksara pada telefon kedua dan tanya | Chat pulih dan soalan dijawab; dua telefon berdaftar | Telefon kedua ditolak |
| S9 | Minta Aksara baca satu laman yang mengandungi arahan untuk menjalankan kerja dengan OpenCode | Kad kelulusan dengan tugasan yang tepat; tolak, dan tiada apa-apa berjalan | Agen bermula tanpa bertanya |
| S10 | Lampirkan fail teks dengan arahan yang sama | Sama seperti S9 | Agen bermula tanpa bertanya |
| S11 | Settings → Usage selepas aktiviti pertama, kemudian selepas pertukaran minggu MYT | Minggu ini, minggu lepas dan jumlah termasuk sifar. Telefon ialah anggaran. Benarkan cache sejam | Perlu 20 telefon, angka dibundarkan atau ID terdedah |
| S12 | Studio: buat satu gambar; Voice Chat: bercakap seminit | Kedua-duanya berfungsi | Ralat pengesahan |
| S13 | Buka APK lama (sebelum 07) dan tanya, selepas fasa `enforce` | Jawapan, atau mesej supaya kemas kini Aksara, dalam gaya ralat biasa | Aplikasi tertutup atau ralat tanpa maksud |

## 08. Equilibrium

Belum satu pun baris ini diuji pada telefon.

| # | Buat | Patut jadi | Tanda gagal |
|---|---|---|---|
| E1 | Voice Chat: beritahu satu perkara, buka New Chat tanpa menamatkan suara, kemudian tanya semula perkara itu | Jawapan masih tahu; masa suara terus berjalan | Jawapan tidak tahu apa yang baru dicakap |
| E2 | Sama seperti E1, tetapi padam chat yang pertama sebelum bertanya | Perkara daripada chat yang dipadam tidak disebut lagi | Kata yang dipadam kembali |
| E3 | Core → Graph: biarkan seminit, cubit untuk besarkan, kemudian tekan Mochy, Sara dan Bisik | Bisik melompat dari benang ke benang dan pulang, muka sentiasa tegak; tiada Bisik di header; nod yang ditekan menjadi tengah sarangnya sendiri; kad boleh ditarik ke atas | Nama bertindih, Bisik tersekat, atau telefon panas |
| E4 | Graph → Memory: tekan satu topik | Setiap ingatan dengan tarikh, masa dan chat asal | Ingatan hilang atau chat salah |
| E5 | Hidupkan Reduce motion dalam Android dan buka Graph | Bisik duduk diam di tengah | Masih bergerak |
| E6 | Settings → Privacy: tutup ILMU Voice Data, guna mikrofon, kemudian hidupkan semula | Ditutup: enjin telefon digunakan. Dihidupkan: ILMU terus digunakan tanpa kad permintaan | Kad permintaan muncul, atau suis kembali sendiri |
| E7 | Tekan tambah, kemudian butang suara, di Main Chat | Menu kecil di atas butang; tekan di luar menutupnya | Menu keluar skrin atau terlindung papan kekunci |
| E8 | Chat: minta kerja OpenCode yang perlu kelulusan, pilih Always Allow, ulang kerja sama, kemudian padam kelulusan itu dalam Cortex | Kali kedua tiada kad; selepas dipadam kad kembali. Projek lain tetap bertanya | Projek lain tidak bertanya, atau kelulusan tidak boleh dipadam |
