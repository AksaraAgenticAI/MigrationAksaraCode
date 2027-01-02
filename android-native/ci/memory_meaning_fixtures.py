"""Recall by meaning, topics and ideas measured with the real E5 model. Synthetic text only: no owner data, and nothing
here is read by the application.

The example questions and the thresholds are read from the application's own MemoryMeaning.kt, so this measures what is
shipped. None of the texts below is one of those examples. Look-alikes are included: a question that shares words with a
note but not its meaning, and a request that sounds like an idea.
"""
from pathlib import Path
import re

import numpy as np

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/my/aksara/nativeapp/feature/chat/MemoryMeaning.kt"

# subject (None: about nothing in particular), the note, the question it was learned from
NOTES = [
    ("music", "Kord F: tekan semua tali pada fret pertama dengan jari telunjuk", "macam mana nak main kord F kat gitar"),
    ("cooking", "Kuali besi: sapu minyak nipis dan bakar sejam supaya tidak berkarat", "kuali besi aku berkarat, camne nak jaga"),
    ("cooking", "Api kecil: santan tidak pecah minyak kalau dikacau perlahan", "kenapa rendang aku jadi macam kari"),
    ("sleep", "Kafein: kesannya boleh kekal hingga enam jam", "kenapa aku susah tidur malam"),
    ("programming", "Room: every schema change needs a migration or the app crashes", "why does my app crash after I change the database"),
    ("programming", "Scope: bila scope dibatalkan semua kerja di dalamnya turut berhenti", "apa beza launch dengan async dalam kotlin"),
    ("gardening", "Kompos: nisbah karbon kepada nitrogen sekitar 30 kepada 1", "macam mana nak buat baja kompos sendiri"),
    ("philosophy", "Dikotomi kawalan: bezakan perkara yang dalam dan luar kawalan kita", "apa ajaran utama stoik"),
    ("travel", "ETS: tiket boleh ditempah sebulan lebih awal", "cara paling senang pergi ipoh hujung minggu"),
    ("money", "ASB: dividen dikira daripada baki minimum bulanan", "baik simpan dalam ASB atau tabung haji"),
    ("health", "Udang: alahan boleh bermula pada usia dewasa", "tiba2 badan aku gatal lepas makan udang"),
    ("science", "Foton: tidak mempunyai jisim rehat tetapi membawa momentum", "cahaya ada jisim ke"),
    ("history", "1511: Portugis menawan Melaka dan kerajaannya berpindah ke Johor", "bila melaka jatuh"),
    ("language", "Imbuhan meN-: huruf p, t, k dan s digugurkan", "kenapa pukul jadi memukul"),
    ("writing", "Show, do not tell: let an action carry the feeling", "how do I make my short story less flat"),
    ("technology", "Token: model meramal token seterusnya berdasarkan konteks", "macam mana chatgpt berfungsi"),
    ("vehicles", "Minyak hitam: tukar setiap 10,000 km atau enam bulan", "bila kena servis myvi"),
    ("psychology", "Kesan Zeigarnik: tugas yang belum siap lebih mudah diingati", "kenapa aku asyik teringat kerja tak siap"),
    ("space", "Europa: lautan cecair dipercayai wujud di bawah lapisan aisnya", "bulan musytari yang mana ada air"),
    ("photography", "Aperture: nombor f kecil memberi latar yang lebih kabur", "camne nak bagi background gambar blur"),
    ("religion", "Jamak: solat boleh dihimpunkan ketika musafir", "boleh ke jamak solat masa travel"),
    ("law-government", "Deposit sewa: lazimnya dua bulan dan satu bulan utiliti dalam perjanjian", "tuan rumah tak nak pulang deposit, apa hak aku"),
    ("fitness", "Zon 2: kadar jantung sekitar 60 hingga 70 peratus maksimum", "macam mana nak lari lama tanpa semput"),
    ("pets", "Makanan basah: membantu buah pinggang kucing kekal terhidrat", "kucing aku malas minum air"),
    (None, "Jawapan: ya, boleh diteruskan esok", "boleh sambung esok tak"),
    (None, "Pilihan kedua: lebih sesuai daripada yang pertama", "mana satu lagi ok"),
    (None, "Ringkasan: tiga perkara telah dibincangkan", "rumuskan chat ni"),
    (None, "Ayat kedua: buang perkataan yang berulang", "okay lagi satu"),
    ("music", "Falsetto: suara tipis yang guna pinggir pita suara", "camne nak nyanyi suara tinggi tanpa jerit"),
    ("cooking", "Kuih lapis: kukus setiap lapisan lima minit", "kenapa kuih lapis aku melekat"),
    ("cooking", "Brown butter: cook until the milk solids smell nutty", "how do I make cookies taste richer"),
    ("sleep", "Cahaya biru: melambatkan pelepasan melatonin", "main telefon sebelum tidur ok ke"),
    ("programming", "Index: mempercepat carian tetapi melambatkan tulisan", "query SQL aku lambat"),
    ("programming", "State hoisting: move state up to the caller", "why does my composable keep recomposing"),
    ("gardening", "Cendawan pada daun: kurangkan siraman dari atas", "daun cili aku ada tompok putih"),
    ("philosophy", "Utilitarianisme: tindakan dinilai melalui akibatnya", "betul ke matlamat menghalalkan cara"),
    ("travel", "Pas Kyoto: meliputi bas bandar untuk sehari", "berapa bajet untuk seminggu kat Kyoto"),
    ("health", "Migrain: pencetus biasa termasuk tekanan dan kurang air", "kepala aku berdenyut sebelah je"),
    ("money", "Inflasi: kuasa beli wang berkurang dari semasa ke semasa", "kenapa barang makin mahal tiap tahun"),
    ("work", "Interview: answer with situation, task, action and result", "how to answer tell me about a conflict at work"),
    ("pets", "Coklat: toksik kepada anjing walaupun sedikit", "anjing aku termakan coklat"),
    ("books", "Salina: novel A. Samad Said tentang kehidupan selepas perang", "buku sastera Melayu apa patut aku baca"),
    ("film-tv", "Memento: the scenes run in reverse order", "explain why Memento is so confusing"),
    ("space", "Zuhrah: lebih panas daripada Utarid kerana atmosferanya", "planet mana paling panas"),
    ("history", "Srivijaya: menguasai laluan dagang Selat Melaka", "siapa kuasai selat melaka sebelum melaka"),
    ("language", "Klon kata: kata ganda tidak selalunya bermaksud banyak", "bila nak guna sempang untuk kata ganda"),
    ("mathematics", "Logaritma: songsangan bagi fungsi eksponen", "log tu sebenarnya apa"),
    ("vehicles", "Brake fluid: replace every two years", "my brake pedal feels soft"),
    ("home", "Cuka putih: melarutkan kerak air pada pili", "pili air aku berkerak putih"),
    ("technology", "RAM: bateri tidak jimat dengan menutup aplikasi berulang kali", "patut ke tutup semua app kat telefon"),
    ("psychology", "Impostor syndrome: rasa tidak layak walaupun ada bukti kejayaan", "kenapa aku rasa menipu bila dipuji"),
    ("photography", "Golden hour: cahaya lembut sejurus selepas matahari terbit", "waktu mana paling cantik ambil gambar luar"),
    (None, "Senarai: tiga pilihan telah disusun semula", "susun semula yang tadi"),
    (None, "Jawapan pendek: tidak", "betul ke tu"),
    (None, "Versi baharu: lebih ringkas dan mesra", "buat lagi pendek"),
    (None, "Nota: maklumat ini mungkin berubah", "sumber mana kau dapat"),
]

# a question, and how the notes that answer it begin
ASKED = [
    ("macam mana nak tidur lena", ["Kafein: kes", "Cahaya biru"]),
    ("apa buat kucing aku sihat", ["Makanan basah"]),
    ("penjagaan periuk besi", ["Kuali besi"]),
    ("bila kena hantar kereta servis", ["Minyak hitam", "Brake fluid"]),
    ("cara jadi lebih tenang dengan benda aku tak boleh ubah", ["Dikotomi"]),
    ("planet panas", ["Zuhrah"]),
    ("my puppy ate something from the kitchen", ["Coklat"]),
    ("tips dapat gambar portrait cantik", ["Aperture", "Golden"]),
    ("speeding up my database", ["Index:"]),
    ("kenapa duit aku makin kecil nilainya", ["Inflasi"]),
    ("kejatuhan kesultanan melayu melaka", ["1511"]),
    ("sakit kepala sebelah", ["Migrain"]),
    ("kenapa susah nak lena", ["Kafein", "Cahaya biru"]),
    ("cara buat baja dari sisa dapur", ["Kompos"]),
    ("why is everything getting more expensive", ["Inflasi"]),
    ("kord gitar untuk pemula", ["Kord F"]),
    ("kucing aku kurang minum", ["Makanan basah"]),
    ("my dog and chocolate", ["Coklat"]),
    ("brek kereta rasa lembik", ["Brake fluid"]),
    ("planet yang ada ais dan air", ["Europa"]),
    ("solat semasa bermusafir", ["Jamak"]),
    ("tukar skema pangkalan data tanpa app rosak", ["Room:"]),
    ("camne nak bagi suara sampai nota tinggi", ["Falsetto"]),
    ("biskut yang rasa lebih sedap dengan mentega", ["Brown butter"]),
    ("tayar dan minyak kereta", ["Minyak hitam"]),
    ("kucing", ["Makanan basah"]),
    ("how to remove limescale", ["Cuka putih"]),
    ("query pangkalan data slow", ["Index:"]),
    ("hak penyewa rumah", ["Deposit sewa"]),
    ("cerita Memento tu pasal apa", ["Memento"]),
    ("apa beza kompos dengan baja", ["Kompos"]),
    ("gambar waktu senja", ["Golden"]),
]
UNRELATED = [
    "helo, dah makan belum",
    "tulis email cuti untuk bos",
    "siapa presiden Perancis",
    "buat kata laluan yang kuat",
    "terjemah selamat pagi ke Korea",
    "nombor telefon bomba",
    "apa maksud nama Aisyah",
    "cadangkan hadiah hari jadi",
    "tolong kira 15% dari 80",
    "berapa umur Tun Mahathir",
    "tulis kad ucapan kahwin",
    "main teka-teki jom",
    "what time is it in Tokyo",
    "aku bosan",
    "buat jadual piket kelas",
    "apa nama ibu negara Peru",
    "tukar suara kau",
    "set alarm pukul 7",
    "berapa 12 darab 13",
    "siapa menang semalam",
    "ceritakan lawak",
    "apa khabar hari ini",
    "buka YouTube",
    "translate this sentence to French",
]
IDEAS = [
    "aku terfikir nak buat app untuk jejak buku yang aku baca",
    "apa kata kalau aku buka kedai kopi kecil kat kampung",
    "aku rasa best kalau ada robot yang siram pokok sendiri",
    "idea aku: buku puisi yang ada lagu sekali",
    "I was thinking of starting a podcast about old Malay songs",
    "what if I turn my recipes into a small cookbook",
    "teringin nak bina rumah pokok untuk anak aku nanti",
    "maybe I could make a board game about Ipoh",
    "aku terbayang satu galeri online untuk gambar lama kampung aku",
    "kalau la aku buat channel ajar masak lauk nenek aku",
    "ada satu idea, jam loceng yang baca berita pagi",
    "aku nak cuba cipta fon tulisan jawi sendiri nanti",
    "I keep imagining a tiny library in our neighbourhood",
    "thinking about writing a novel set in Penang someday",
    "mungkin patut aku gabungkan kebun dengan kedai buku",
    "what if my keyboard could suggest pantun",
    "aku tengah fikir nak jual sambal mak aku secara online",
    "apa jadi kalau aku tukar garaj jadi studio kecil",
    "macam best kalau bas sekolah ada wifi dan ulang kaji",
    "nak try buat zine pasal kucing jalanan satu hari nanti",
    "idea gila: muzium untuk benda yang orang dah lupa",
    "wouldn't it be nice to have a cafe that only plays vinyl",
    "I might design a card game for learning Jawi",
    "thinking of writing letters to my future self every year",
    "kalau aku buat kelas percuma untuk budak kampung macam mana ek",
    "aku berangan nak ada ladang durian sendiri",
    "could be fun to record my grandfather's stories as a podcast",
    "aku rasa nak bina rak buku dari kayu terpakai",
]
NO_IDEAS = [
    "tolong buat app untuk jejak buku",
    "macam mana nak buka kedai kopi",
    "aku dah buka kedai kopi tahun lepas",
    "berapa harga robot siram pokok",
    "bagi aku idea untuk buku puisi",
    "I listen to old Malay songs every night",
    "give me a recipe for rendang",
    "anak aku umur lima tahun",
    "write a poem about Ipoh",
    "aku nak tidur awal malam ni",
    "apa beza latte dengan cappuccino",
    "terjemah ayat ni ke inggeris",
    "aku benci kerja lebih masa",
    "boleh kau semak kod ni",
    "hujan lebat kat sini",
    "thanks, that works",
    "tunjuk aku gambar lama kampung",
    "nenek aku pandai masak",
    "set jam loceng pukul enam",
    "apa itu tulisan jawi",
    "where is the nearest library",
    "I finished writing my novel in March",
    "senaraikan kedai buku di KL",
    "tulis satu pantun pasal hujan",
    "aku kerja sebagai pereka fon",
    "cadangkan nama untuk channel aku",
    "kebun aku ada pokok cili",
    "why is my keyboard not working",
    "aku lapar",
    "esok aku ada meeting pukul tiga",
    "betulkan ayat ni",
    "macam mana nak tulis novel",
    "apa kata cuaca esok",
    "aku tak faham, terang semula",
    "jual sambal online kena lesen ke",
    "garaj aku bersepah",
    "bas sekolah lambat lagi",
    "what is a zine",
    "muzium negara tutup pukul berapa",
    "I bought a vinyl player yesterday",
    "ajar aku jawi",
    "surat cuti sakit macam mana nak tulis",
    "kelas aku start pukul lapan",
    "durian musim bila",
    "my grandfather was a fisherman",
    "rak buku kat ikea berapa",
    "cuba buat sekali lagi dengan warna lain",
    "aku nak jawapan yang lagi pendek",
    "can you make it longer",
    "kalau hujan esok macam mana",
    "aku nak pergi Jepun bulan depan",
    "aku rasa sedih hari ni",
    "apa idea utama dalam artikel ni",
    "jadikan ini senarai",
    "aku nak buat tempahan hotel",
    "what if it rains tomorrow",
    "I want to cancel my subscription",
    "aku nak belajar masak rendang",
]


def _unit(rows):
    return rows / np.linalg.norm(rows, axis=-1, keepdims=True)


def measure(embed):
    """Returns the figures and what is worse than it may be. Mirrors MemoryMeaning.kt."""
    text = SOURCE.read_text(encoding="utf-8")
    table = re.findall(r'"([a-z-]+)\|([^|"]*)\|([^|"]*)",\n\s+"([^"]+)"', text)
    listed = {name: re.search(rf'val {name}="([^"]+)"', text)[1].split("|") for name in ("IDEAS", "OTHERS")}
    limit = {name: float(re.search(rf"const val {name}=([.0-9]+)f", text)[1])
             for name in ("SUBJECT_SCORE", "SUBJECT_LEAD", "ANSWERS", "IDEA_LEAD")}
    subjects = [(key, english, np.array([embed(x, "query") for x in examples.split("|")]))
                for key, english, _, examples in table]
    centre = np.vstack([rows for _, _, rows in subjects]).mean(0)
    near = [_unit(rows - centre) for _, _, rows in subjects]
    middle = np.array([_unit(rows.mean(0)) for rows in near])

    def of(words):
        return _unit(embed(words, "query") - centre)

    def best_three(rows, vector):
        return np.sort(rows @ vector)[-3:].mean()

    def subject(vector):
        scores = np.array([(middle[i] @ vector + best_three(near[i], vector)) / 2 for i in range(len(near))])
        first, second = np.argsort(-scores)[:2]
        sure = subjects[first][1] and scores[first] >= limit["SUBJECT_SCORE"] and scores[first] - scores[second] >= limit["SUBJECT_LEAD"]
        return subjects[first][0] if sure else None

    groups = {name: _unit(np.array([embed(x, "query") for x in rows]) - centre) for name, rows in listed.items()}

    def is_idea(words):
        vector = of(words)
        score = {name: (best_three(rows, vector) + _unit(rows.mean(0)) @ vector) / 2 for name, rows in groups.items()}
        return score["IDEAS"] - score["OTHERS"] >= limit["IDEA_LEAD"]

    vectors = np.array([_unit(of(f"{asked}\n{note}") + of(asked)) for _, note, asked in NOTES])

    def answers(question):
        scores = vectors @ of(question)
        return [NOTES[i][1] for i in np.argsort(-scores) if scores[i] >= limit["ANSWERS"]]

    placed = [(expected, subject(vector)) for (expected, _, _), vector in zip(NOTES, vectors)]
    found = [answers(question) for question, _ in ASKED]
    figures = {
        "notes": len(NOTES), "topic_right": sum(got is not None and got == expected for expected, got in placed),
        "topic_wrong": sum(got is not None and got != expected for expected, got in placed),
        "questions": len(ASKED),
        "answered": sum(any(note.startswith(start) for note in notes for start in starts) for notes, (_, starts) in zip(found, ASKED)),
        "notes_sent": sum(map(len, found)),
        "unrelated_questions": len(UNRELATED), "sent_to_unrelated": sum(len(answers(x)) for x in UNRELATED),
        "ideas": len(IDEAS), "ideas_kept": sum(map(is_idea, IDEAS)),
        "no_ideas": len(NO_IDEAS), "taken_for_ideas": sum(map(is_idea, NO_IDEAS)),
    }
    figures = {name: int(value) for name, value in figures.items()}
    used = {x for _, _, _, examples in table for x in examples.split("|")} | set(listed["IDEAS"]) | set(listed["OTHERS"])
    problems = [f"{x!r} is also an example" for x in {*UNRELATED, *IDEAS, *NO_IDEAS, *(q for q, _ in ASKED)} & used]
    for name, low, high in (("topic_right", 24, None), ("topic_wrong", None, 3), ("answered", 23, None), ("notes_sent", None, 45),
                            ("sent_to_unrelated", None, 1), ("ideas_kept", 14, None), ("taken_for_ideas", None, 1)):
        if low is not None and figures[name] < low or high is not None and figures[name] > high:
            problems.append(f"{name} is {figures[name]}")
    return figures, problems
