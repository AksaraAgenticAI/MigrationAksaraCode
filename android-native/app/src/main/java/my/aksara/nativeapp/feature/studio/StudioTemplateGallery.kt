package my.aksara.nativeapp.feature.studio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** Prompt-only templates: no fake generated output or remote thumbnail fetch. */
internal data class ImageTemplate(
    val id: String, val title: String, val artwork: String, val subtitle: String,
    val style: String, val ratio: String, val prompt: String,
    val top: Color, val bottom: Color
)
internal object StudioTemplates {
    val all = listOf(
        ImageTemplate("poster","Poster","documents","Tipografi editorial",
            "minimal","4:5",
            "Elegant contemporary editorial poster, a single scarlet poppy flower as the focal point, sophisticated print typography composition with clear negative space for a title, textured paper, premium magazine art direction",
            Color(0xffa84b2c),Color(0xff32221e)),
        ImageTemplate("interior","Interior Design","home","Ruang 3D minimal",
            "realistic","1:1",
            "Isometric interior design rendering of a modern warm living room, floor-to-ceiling windows, textured cream sofa, walnut coffee table, natural sunlight, realistic materials, harmonious architecture",
            Color(0xffab8d9f),Color(0xff353549)),
        ImageTemplate("logo","Logo","fusion-core","Identiti jenama",
            "minimal","1:1",
            "A clean premium vector-style logo for a contemporary creative studio, minimal monoline abstract geometric symbol, refined balanced negative space, crisp flat design, centered on solid understated background, no watermark",
            Color(0xff5d7c8c),Color(0xff172b43)),
        ImageTemplate("illustration","Illustration","image-generation","Seni karakter",
            "illustration","4:5",
            "Warm editorial illustration of a young woman gently hugging a large fluffy black and white cat, natural facial expression, painterly lines, soft lavender background, cohesive character proportions",
            Color(0xff9687bf),Color(0xff242945)),
        ImageTemplate("portrait","Potret","person-outline","Fotografi studio",
            "realistic","4:5",
            "Professional environmental portrait photograph with candid natural expression, beautiful soft studio key light, realistic skin texture, neutral warm background, tasteful cinematic color grading, editorial photography",
            Color(0xff897c73),Color(0xff25272e)),
        ImageTemplate("sticker","Sticker","star","Set ikon & pelekat",
            "illustration","1:1",
            "A coherent collection of eight cute playful illustrated stickers, celestial symbols, botanical motifs and abstract whimsical animals, thick clean outlines, unified pastel color palette, separate shapes, no text",
            Color(0xff277e82),Color(0xff102f38)),
        ImageTemplate("fantasy","Fantasi","moon","Dunia imaginasi",
            "fantasy","9:16",
            "A cinematic fantasy landscape with monumental ancient architecture among moonlit clouds, subtle amber and sapphire lighting, intricate believable materials, atmospheric depth, breathtaking composition",
            Color(0xff37577a),Color(0xff141426)),
        ImageTemplate("literature","Sastera","sastera","Ilustrasi puisi",
            "sastera","4:5",
            "A poetic still life of a handwritten notebook and a single wilted rose beside a rain-soaked window, introspective mood, cinematic film grain, quiet chiaroscuro lighting, elegant subtle literary symbolism",
            Color(0xff775947),Color(0xff1a2028)),
        ImageTemplate("book","Kulit Buku","book","Editorial sastera","sastera","4:5","A premium literary book cover composition, a solitary figure in a vast midnight-blue landscape, muted gold moon, textured paper, generous negative space for title, no text",Color(0xff665746),Color(0xff19212e)),
        ImageTemplate("wallpaper","Wallpaper","photos","Telefon · 9:16","langit","9:16","Vertical smartphone wallpaper, luminous golden moon above misty mountains, deep sapphire sky, clean central negative space, delicate atmospheric light",Color(0xff2f5579),Color(0xff101827)),
        ImageTemplate("cinema","Sinematik","video-editor","Frame filem","realistic","16:9","Cinematic widescreen film still of an empty rain-washed urban alley, golden practical lights, natural reflections, 35mm film texture, deep atmosphere",Color(0xff694b3a),Color(0xff162431)),
        ImageTemplate("product","Produk","package","Kempen premium","realistic","4:5","Luxury product editorial, a sculptural glass perfume bottle on black basalt, subtle amber rim light, elegant shadow, refined studio photography",Color(0xffa07953),Color(0xff251e28)),
        ImageTemplate("comic","Komik","chat-module","Panel cerita","illustration","4:5","Illustrated graphic novel panel, expressive silhouette at a train station, atmospheric inking, controlled color palette, dynamic composition, no text",Color(0xff714e85),Color(0xff211e39)),
        ImageTemplate("architecture","Seni Bina","layers","Konsep ruang","realistic","16:9","Architectural visualization of a contemporary tropical library with open atrium, timber and stone, soft daylight, balanced perspective, realistic materials",Color(0xff557d76),Color(0xff142d32)),
        ImageTemplate("cosmos","Kosmos","adaptive-routing","Angkasa & sains","langit","3:2","Scientific-inspired deep space panorama of a luminous nebula and distant stars, delicate dust lanes, physically inspired lighting, rich indigo and warm gold",Color(0xff3c558b),Color(0xff171832)),
        ImageTemplate("fashion","Fesyen","palette","Editorial visual","realistic","4:5","High-end fashion editorial of an elegant dark tailored outfit with fine golden embroidery, dramatic studio light, subtle movement, uncluttered backdrop",Color(0xff94715a),Color(0xff241c28))
    )
    fun byId(id: String): ImageTemplate? = all.firstOrNull { it.id == id }
}

@Composable
internal fun StudioTemplateGallery(onSelect:(ImageTemplate)->Unit) {
    var category by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("Semua") }
    val categories=listOf("Semua","Sastera","Visual","Reka bentuk")
    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){categories.forEach{c->AksaraButton(when(c){"Semua"->uiLabel("All","Semua");"Sastera"->uiLabel("Literature","Sastera");"Reka bentuk"->uiLabel("Design","Reka bentuk");else->c},{category=c},Modifier.weight(1f),height=32.dp,size=10f,contentColor=if(category==c)AksaraColors.foregroundInk else AksaraColors.muted)}}
    Spacer(Modifier.height(8.dp))
    StudioTemplates.all.filter{when(category){"Sastera"->it.id in setOf("literature","book","fantasy","wallpaper");"Visual"->it.id in setOf("portrait","cinema","cosmos","fashion","illustration","comic");"Reka bentuk"->it.id in setOf("poster","logo","interior","product","architecture","sticker");else->true}}.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            row.forEach { template ->
                AksaraGlassSurface(
                    Modifier.weight(1f).height(150.dp).clickable { onSelect(template) },
                    radius=19.dp,blur=5.dp,border=Color.Transparent,role=LiquidGlassRole.Row) {
                    Column(Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement=Arrangement.SpaceBetween) {
                        Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
                            HumanisticAsset(template.artwork,Modifier.size(48.dp))
                        }
                        AksaraText(uiLabel(when(template.id){"portrait"->"Portrait";"fantasy"->"Fantasy";"literature"->"Literature";"book"->"Book Cover";"cinema"->"Cinematic";"product"->"Product";"comic"->"Comic";"architecture"->"Architecture";"cosmos"->"Cosmos";"fashion"->"Fashion";else->template.title},when(template.id){"interior"->"Reka Bentuk Dalaman";"illustration"->"Ilustrasi";"sticker"->"Pelekat";"wallpaper"->"Kertas Dinding";else->template.title}),size=12.5f,weight=700,color=AksaraUnifiedGlass.primary)
                        AksaraText(uiLabel(when(template.id){
                            "poster"->"Editorial typography";"interior"->"Minimal 3D room";"logo"->"Brand identity";"illustration"->"Character art";"portrait"->"Studio photography";"sticker"->"Icons & stickers";"fantasy"->"Imaginary worlds";"literature"->"Poetry illustration";"book"->"Literary editorial";"wallpaper"->"Phone";"cinema"->"Film frame";"product"->"Premium campaign";"comic"->"Story panel";"architecture"->"Spatial concept";"cosmos"->"Space & science";"fashion"->"Visual editorial";else->template.subtitle.substringBefore(" · ")
                        },template.subtitle.substringBefore(" · "))+" · "+template.ratio,size=10.5f,color=AksaraUnifiedGlass.secondary)
                    }
                }
            }
            if(row.size==1)Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(9.dp))
    }
}
