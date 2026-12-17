package my.aksara.nativeapp.feature.studio

internal data class StudioPromptIdea(val category:String,val title:String,val prompt:String)
internal object StudioPromptIdeas{
    val categories=listOf("Semua","Sastera","Sinematik","Reka bentuk","Fotografi","Fantasi")
    val all=listOf(
        StudioPromptIdea("Sastera","Aksara dalam hujan","A weathered handwritten manuscript beside a rain-streaked window, amber candlelight, restrained poetic symbolism, cinematic chiaroscuro, generous negative space"),
        StudioPromptIdea("Sastera","Niraksara","A lone figure surrounded by drifting blank paper in a vast silent library, muted gold and indigo, surreal literary atmosphere, no legible lettering"),
        StudioPromptIdea("Sastera","Antara waktu","An antique clock half submerged in a still lake at dawn, subtle reflections, minimalist philosophical surrealism, soft grain"),
        StudioPromptIdea("Sinematik","Kota selepas hujan","A Malaysian city street after monsoon rain, reflections of warm shop lights, 35mm cinematic composition, atmospheric depth, realistic textures"),
        StudioPromptIdea("Sinematik","Orbit senyap","A solitary astronaut above a blue planet, golden sunrise over the atmosphere, wide cinematic frame, believable lighting"),
        StudioPromptIdea("Sinematik","Lembah pagi","A cinematic mountain valley at sunrise, low mist and a winding river, natural colors, distant layered mountains"),
        StudioPromptIdea("Reka bentuk","Poster editorial","Premium editorial poster composition with a single gold botanical form, deep midnight blue, balanced negative space for typography, textured paper"),
        StudioPromptIdea("Reka bentuk","Produk premium","A sculptural matte black perfume bottle on polished basalt, warm rim lighting, elegant premium product photography, uncluttered composition"),
        StudioPromptIdea("Reka bentuk","Identiti geometrik","Minimal abstract geometric emblem, clean monoline construction, refined proportions, centered on a neutral background, no text"),
        StudioPromptIdea("Fotografi","Potret natural","Editorial environmental portrait with natural window light, realistic skin texture, subtle shadows, warm neutral tones, shallow depth of field"),
        StudioPromptIdea("Fotografi","Makro alam","Macro photograph of dew on a tropical fern, soft morning light, intricate leaf texture, shallow depth of field, natural colors"),
        StudioPromptIdea("Fotografi","Ruang minimal","Architectural interior photography of a warm modern reading room, natural oak, textured linen, soft sunlight, balanced geometry"),
        StudioPromptIdea("Fantasi","Perpustakaan bintang","An ancient celestial library suspended between clouds, luminous constellations, intricate architecture, amber and sapphire palette"),
        StudioPromptIdea("Fantasi","Ratu bulan","An elegant fictional moon queen in an ornate dark gown, silver lunar halo, golden botanical details, atmospheric fantasy portrait"),
        StudioPromptIdea("Fantasi","Gerbang kosmik","A monumental stone gateway on an alien desert under two moons, vast scale, cinematic atmosphere, rich believable materials")
    )
}


// Localize UI labels only. The authored prompts and internal category keys remain unchanged.
internal fun studioIdeaCategoryEnglish(category:String):String=when(category){
    "Semua"->"All";"Sastera"->"Literature";"Sinematik"->"Cinematic";"Reka bentuk"->"Design";"Fotografi"->"Photography";"Fantasi"->"Fantasy";else->category
}
internal fun studioIdeaTitleEnglish(title:String):String=when(title){
    "Aksara dalam hujan"->"Aksara in the Rain";"Niraksara"->"Niraksara";"Antara waktu"->"Between Moments";
    "Kota selepas hujan"->"City After Rain";"Orbit senyap"->"Silent Orbit";"Lembah pagi"->"Morning Valley";
    "Poster editorial"->"Editorial Poster";"Produk premium"->"Premium Product";"Identiti geometrik"->"Geometric Identity";
    "Potret natural"->"Natural Portrait";"Makro alam"->"Nature Macro";"Ruang minimal"->"Minimal Space";
    "Perpustakaan bintang"->"Library of Stars";"Ratu bulan"->"Moon Queen";"Gerbang kosmik"->"Cosmic Gateway";else->title
}
