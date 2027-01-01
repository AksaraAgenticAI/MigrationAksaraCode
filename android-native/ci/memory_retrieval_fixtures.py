"""Synthetic notes and questions for the real E5 model. No owner data, and nothing here is read by the application.

The notes use the form the application saves ("topic => value"), one line per fact. A question names the topic of the note
that answers it. Nothing in this file changes E5, a threshold or how memory is recalled: it only measures.
"""
NOTES = {
    "nama kucing": "Tompok",
    "tempat tinggal": "Taiping, Perak",
    "pekerjaan": "jurutera elektrik di kilang semikonduktor",
    "alahan makanan": "udang dan ketam",
    "warna kegemaran": "ungu",
    "telefon": "Pixel 8",
    "kereta": "Myvi manual 2015",
    "hobi": "memancing di tasik hujung minggu",
    "minuman kegemaran": "teh tarik kurang manis",
    "tarikh lahir anak": "14 Februari",
    "sukan": "badminton setiap Selasa malam",
    "projek novel": "Embun di Hujung Senja",
    "editor kod": "Neovim",
    "favourite band": "Hujan",
    "coffee order": "long black, no sugar",
    "university": "studied marine biology in Terengganu",
    "sister": "Mira, a nurse in Kuching",
    "work schedule": "night shift from Thursday to Sunday",
    "laptop": "ThinkPad X230 with Linux Mint",
    "language being learned": "Japanese, at N4 level",
}
# language, question, topic of the note that answers it
QUESTIONS = [
    ("ms", "Siapa nama kucing saya?", "nama kucing"),
    ("ms", "Di mana saya tinggal sekarang?", "tempat tinggal"),
    ("ms", "Apakah kerja saya?", "pekerjaan"),
    ("ms", "Makanan apa yang saya tidak boleh makan?", "alahan makanan"),
    ("ms", "Bila hari jadi anak saya?", "tarikh lahir anak"),
    ("ms", "Apakah tajuk novel yang saya tulis?", "projek novel"),
    ("en", "What is my cat called?", "nama kucing"),
    ("en", "Which car do I drive?", "kereta"),
    ("en", "What am I allergic to?", "alahan makanan"),
    ("en", "Where does my sister work?", "sister"),
    ("en", "What did I study at university?", "university"),
    ("en", "When do I work?", "work schedule"),
    ("rojak", "laptop aku spec apa ek?", "laptop"),
    ("rojak", "coffee yang aku selalu order apa?", "coffee order"),
    ("rojak", "band favourite aku siapa?", "favourite band"),
    ("rojak", "aku tengah belajar language apa sekarang?", "language being learned"),
    ("rojak", "phone aku model apa?", "telefon"),
    ("rojak", "aku code guna editor apa?", "editor kod"),
    ("slang", "ko ingat tak meow aku nama apa", "nama kucing"),
    ("slang", "dok mana weh aku skang", "tempat tinggal"),
    ("slang", "aku keje ape", "pekerjaan"),
    ("slang", "hujung minggu aku slalu wat pe", "hobi"),
    ("slang", "nak teman main badminton, aku main hari ape ek", "sukan"),
    ("slang", "air fevret aku ape", "minuman kegemaran"),
]
# A fact that was corrected: topic, old value, new value, question. The old line leaves the notes, as the application does.
CORRECTIONS = [
    ("tempat tinggal", "Taiping, Perak", "Kota Bharu, Kelantan", "aku tinggal kat mana sekarang?"),
    ("telefon", "Pixel 8", "Galaxy S24", "what phone do I use?"),
    ("pekerjaan", "jurutera elektrik di kilang semikonduktor", "guru sains sekolah menengah", "aku kerja apa sekarang"),
]
# A fact that was forgotten: topic, question. Its line leaves the notes, so E5 cannot rank it; that the line does leave is
# tested with the ledger, in the JVM tests. Measured here: how close the best remaining, unrelated note still comes.
FORGOTTEN = [
    ("nama kucing", "siapa nama kucing aku?"),
    ("alahan makanan", "what food am I allergic to?"),
    ("sister", "kakak aku kerja kat mana?"),
]
# The least that must hold. Measured once with the pinned model and set below that, so that a different model, tokenizer
# or pooling fails here; not a claim about quality.
MINIMUM = {"first": 18, "first_three": 20}


def line(topic, value):
    return f"{topic} => {value}"


def self_test():
    topics = set(NOTES)
    assert all(topic in topics for _, _, topic in QUESTIONS)
    assert {kind for kind, _, _ in QUESTIONS} == {"ms", "en", "rojak", "slang"}
    assert all(NOTES[topic] == old and old != new for topic, old, new, _ in CORRECTIONS)
    assert all(topic in topics for topic, _ in FORGOTTEN)


def measure(embed, minimum_similarity):
    """embed(text, purpose) -> normalized vector. Ranks as the application does: best similarity first."""
    self_test()
    vectors = {}

    def passage(text):
        if text not in vectors:
            vectors[text] = embed(text, "passage")
        return vectors[text]

    def ranked(question, notes):
        query = embed(question, "query")
        return sorted(((float(query @ passage(line(t, v))), t, v) for t, v in notes.items()), reverse=True)

    rows = []
    for language, question, topic in QUESTIONS:
        order = ranked(question, NOTES)
        place = 1 + [row[1] for row in order].index(topic)
        rows.append({"language": language, "question": question, "expected": topic, "place": place,
                     "similarity": round(order[place - 1][0], 4), "first": order[0][1]})
    corrected = []
    for topic, old, new, question in CORRECTIONS:
        order = ranked(question, {**NOTES, topic: new})
        corrected.append({"topic": topic, "place": 1 + [row[1] for row in order].index(topic),
                          "value": new})
    forgotten = []
    for topic, question in FORGOTTEN:
        order = ranked(question, {t: v for t, v in NOTES.items() if t != topic})
        forgotten.append({"topic": topic, "first": order[0][1], "first_similarity": round(order[0][0], 4)})
    languages = {}
    for row in rows:
        entry = languages.setdefault(row["language"], {"questions": 0, "first": 0, "first_three": 0})
        entry["questions"] += 1
        entry["first"] += row["place"] == 1
        entry["first_three"] += row["place"] <= 3
    result = {
        "questions": len(rows), "first": sum(row["place"] == 1 for row in rows),
        "first_three": sum(row["place"] <= 3 for row in rows),
        "below_admission": sum(row["similarity"] < minimum_similarity for row in rows),
        "languages": languages, "cases": rows, "corrected": corrected, "forgotten": forgotten,
        "limitations": ["Synthetic notes, host CPU.", "E5 ranking only: not the phone's storage, the ledger or the answer."],
    }
    problems = [f"{key} {result[key]} is below {least}" for key, least in MINIMUM.items() if result[key] < least]
    if result["below_admission"]:
        problems.append("a needed note is below the level at which the application admits it")
    problems += [f"corrected {row['topic']} is not among the first three" for row in corrected if row["place"] > 3]
    return result, problems
