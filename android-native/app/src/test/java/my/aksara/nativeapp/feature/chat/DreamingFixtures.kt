package my.aksara.nativeapp.feature.chat

/** Owner prompts and quoted summary fragments, with reconstructed answer structure
 * and Malay paraphrases of the supplied English descriptions (19 Dec 2026). */
internal object DreamingFixtures {
    const val compare="Terangkan perbezaan antara kesan Zeigarnik, kesan Von Restorff dan kesan Dunning-Kruger. Berikan contoh bagi setiap satunya."
    val psychology="""
        Ini adalah tiga konsep psikologi kognitif yang sangat berbeza, masing-masing menyentuh aspek memori, perhatian, dan penilaian diri.

        1. **Kesan Zeigarnik**
        Tugasan yang belum selesai lebih mudah diingati berbanding tugasan yang telah selesai.

        2. **Kesan Von Restorff**
        Dikenali juga sebagai Isolation Effect, kesan ini menyatakan bahawa item yang berbeza atau menonjol dari sekelompok item yang serupa cenderung untuk lebih mudah diingat.

        3. **Kesan Dunning-Kruger**
        Individu yang kurang cekap mungkin menilai kebolehan diri terlalu tinggi.
    """.trimIndent()
    const val create="Cipta satu konsep psikologi fiksyen bernama Kesan Aksara-729. Berikan definisi, tiga prinsip dan satu contoh unik. Ini konsep rekaan untuk eksperimen, bukan teori saintifik sebenar."
    val fiction="""
        # Kesan Aksara-729 (The Aksara-729 Effect)
        Ingatan episodik menjadi lebih stabil apabila dikaitkan dengan objek fizikal yang tidak berubah seperti batu, logam atau kristal. Objek organik membuatkan ingatan lebih terdedah kepada emosi semasa.
        ## Prinsip Keteguhan Objek (Object Rigidity Principle)
        Objek yang stabil secara fizikal mengekalkan ingatan kognitif.
        ## Prinsip Dekat Organik (Organic Drift Principle)
        Objek organik menyebabkan ingatan berubah mengikut emosi semasa.
        ## Prinsip Resonansi Memori (Memory Resonance)
        Melihat semula objek asal meningkatkan aktiviti lobus frontal kiri dan mengurangkan aktiviti amigdala.
        ## The Broken Vase vs. The Wilted Flower
        Kumpulan A menerima batu granit semasa pertengkaran. Kumpulan B menerima mawar kering. Selepas enam bulan, kumpulan A diramal mengingati butiran yang lebih konsisten manakala kumpulan B lebih dipengaruhi emosi.
        Konsep ini boleh digunakan untuk mengkaji bagaimana bahan fizikal mempengaruhi kebolehpercayaan ingatan manusia dalam konteks forensik atau terapi PTSD.
    """.trimIndent()
    const val recall="Apa yang kau ingat tentang Kesan Aksara-729 yang kita bincangkan tadi?"
    val replay="""
        Kesan Aksara-729 ialah konsep fiksyen yang kita cipta bersama tadi.
        Definisi: Ia adalah fenomena di mana ingatan episodik menjadi lebih stabil apabila dikaitkan dengan objek fizikal yang tidak berubah (seperti batu atau logam), berbanding dengan objek organik atau berubah.
        Resonansi Memori: Melihat semula objek mengurangkan aktiviti emosi (amigdala) dan meningkatkan logik (lobus frontal).
    """.trimIndent()
}
