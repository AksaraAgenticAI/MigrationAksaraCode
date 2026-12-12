package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*

/** Navigation rows have one shared glass parent, no dividers or redundant next icons. */
@Composable internal fun AksaraSettingsCluster(content:@Composable ColumnScope.()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=17.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=AksaraSpacing.settingsClusterVertical),content=content)
    }
}
@Composable internal fun AksaraSettingsRow(title:String,icon:String,onClick:()->Unit,value:String?=null,iconColor:Color=AksaraColors.foregroundInk) {
    AksaraSettingsAlignedRow(title,onClick,value=value,icon={AksaraIcon(icon,Modifier.size(20.dp),iconColor)})
}

/** Shared label baseline and icon column in Chat and Code settings. */
@Composable internal fun AksaraSettingsAlignedRow(
    title:String,onClick:()->Unit,value:String?=null,valueColor:Color=AksaraUnifiedGlass.secondary,
    modifier:Modifier=Modifier,icon:@Composable ()->Unit
){
    Row(modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick(onClick=onClick).padding(vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Box(Modifier.size(20.dp),contentAlignment=Alignment.Center){icon()}
        AksaraText(title,Modifier.weight(1f),size=13f,weight=500)
        if(value!=null) AksaraText(value,size=10.5f,color=valueColor)
    }
}
private val appearancePresets=listOf(
    "000000","F4F7FB","79B9EF","9ED8B5","BBA3E6","EA8895","B2BEC9","EE9B58"
)
private val builtInWallpaperOptions=listOf(
    "behind_the_rose_wall" to "Behind The Rose Wall",
    "moonlight_farewell" to "Moonlight Farewell",
    "nostalgic_horizon" to "Nostalgic Horizon",
    "the_apothecarys_rose" to "The Apothecarys Rose",
    "the_creation_of_cat" to "The Creation of Cat",
    "the_opened_heavens" to "The Opened Heavens",
    "veil_of_clouds" to "Veil of Clouds",
    "where_shadow_meets_light" to "Where Shadow Meets Light"
)
private fun wallpaperDisplayName(id:String):String =
    builtInWallpaperOptions.firstOrNull{it.first==id}?.second ?: "Veil of Clouds"
@Composable internal fun AksaraCustomizeTitle(page:String):String=when(page) {
    "themes"->uiLabel("Themes","Tema")
    "language"->uiLabel("App Language","Bahasa Aplikasi")
    "colors"->uiLabel("Colors","Warna")
    "wallpaper"->uiLabel("Wallpaper","Gambar Latar")
    else->uiLabel("Customize","Personalisasi")
}
@Composable internal fun AksaraCustomize(page:String,onPage:(String)->Unit) {
    val controller=LocalAksaraAppearance.current?:return
    val appearance=controller.state
    val scope=rememberCoroutineScope()
    var importing by remember {mutableStateOf(false)}
    var notice by remember {mutableStateOf("")}
    var resetConfirm by rememberSaveable {mutableStateOf(false)}
    val failed=uiLabel("Unable to import this photo.","Gambar ini tidak dapat diimport.")
    val photoPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri->
        if(uri!=null&&!importing) {
            importing=true
            scope.launch {
                try {notice=if(controller.importPhoto(uri))"" else failed}
                finally {importing=false}
            }
        }
    }
    when(page) {
        "themes"->AksaraSettingsCluster {
            AksaraSettingsRow("Liquid Glass","image",{controller.theme("default")},if(appearance.theme=="default")uiLabel("Default","Lalai") else null)
            AksaraSettingsRow("Light Mode","sun",{controller.theme("light")},if(appearance.theme=="light")uiLabel("Selected","Dipilih") else null)
            AksaraSettingsRow("Dark Mode","moon",{controller.theme("dark")},if(appearance.theme=="dark")uiLabel("Selected","Dipilih") else null)
        }
        "language"->AksaraSettingsCluster {
            AksaraSettingsRow("English","language",{controller.language("en")},if(appearance.language=="en")uiLabel("Selected","Dipilih") else null)
            AksaraSettingsRow("Bahasa Melayu","language",{controller.language("ms")},if(appearance.language=="ms")uiLabel("Selected","Dipilih") else null)
        }
        "colors"->{
            AppearancePreview()
            ColorEditor(uiLabel("Icon Color","Warna Ikon"),appearance.iconHex){controller.colors(it,controller.state.accentHex)}
            ColorEditor(uiLabel("Accent Color","Warna Aksen"),appearance.accentHex){controller.colors(controller.state.iconHex,it)}
        }
        "wallpaper"->{
            AppearancePreview()
            AksaraSettingsCluster {
                builtInWallpaperOptions.forEach { (id,title) ->
                    AksaraSettingsRow(title,"image",{controller.wallpaper(id)},if(appearance.wallpaper==id)uiLabel("Selected","Dipilih") else null)
                }
                if(controller.photo.isFile)AksaraSettingsRow(uiLabel("Imported Photo","Gambar Diimport"),"image",{controller.wallpaper("custom")},if(appearance.wallpaper=="custom")uiLabel("Selected","Dipilih") else null)
            }
            AksaraButton(if(importing)uiLabel("Importing…","Mengimport…") else uiLabel("Import Photo","Import Gambar"),{photoPicker.launch("image/*")},Modifier.fillMaxWidth(),icon="image",enabled=!importing)
            if(notice.isNotBlank()) AksaraText(notice,size=11f,color=AksaraUnifiedGlass.secondary)
        }
        else->{
            AksaraSettingsCluster {
                AksaraSettingsRow(AksaraCustomizeTitle("themes"),"sun",{onPage("themes")},when(appearance.theme){"light"->"Light";"dark"->"Dark";else->"Liquid Glass"})
                AksaraSettingsRow(AksaraCustomizeTitle("language"),"language",{onPage("language")},if(appearance.language=="en")"English" else "Bahasa Melayu")
                AksaraSettingsRow(AksaraCustomizeTitle("colors"),"palette",{onPage("colors")})
                AksaraSettingsRow(AksaraCustomizeTitle("wallpaper"),"image",{onPage("wallpaper")},when(appearance.wallpaper){"custom"->uiLabel("Imported Photo","Gambar Diimport");else->wallpaperDisplayName(appearance.wallpaper)})
            }
            if(resetConfirm) {
                AksaraText(uiLabel("Restore default appearance?","Pulihkan penampilan asal?"),size=12f)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraButton(uiLabel("Cancel","Batal"),{resetConfirm=false},Modifier.weight(1f))
                    AksaraButton(uiLabel("Reset","Pulihkan"),{controller.reset();resetConfirm=false},Modifier.weight(1f))
                }
            } else AksaraButton(uiLabel("Reset to Default","Pulihkan Tetapan Asal"),{resetConfirm=true},Modifier.fillMaxWidth())
        }
    }
}
@Composable private fun AppearancePreview() {
    Box(Modifier.fillMaxWidth().height(132.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(17.dp))) {
        ChatWallpaper(Modifier.fillMaxSize(),ocean=true)
        Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                listOf("menu","search","grid","settings").forEach { AksaraIcon(it,Modifier.size(22.dp),AksaraColors.foregroundInk) }
            }
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp,role=LiquidGlassRole.Row) {
                Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    AksaraIcon("brain",Modifier.size(20.dp),AksaraColors.foregroundInk)
                    AksaraText("Adaptive AI",Modifier.weight(1f).padding(start=8.dp),size=12f,color=uiAccent(),weight=500)
                    AksaraText(uiLabel("Ready","Sedia"),size=10f,color=AksaraUnifiedGlass.ready)
                }
            }
        }
    }
}
@Composable private fun ColorEditor(title:String,current:String,onApply:(String)->Boolean) {
    var hex by remember(current){mutableStateOf(current)}
    var invalid by remember {mutableStateOf(false)}
    AksaraSettingsCluster {
        AksaraText(title,size=12f,weight=600)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            appearancePresets.forEach { preset->
                val color=appearanceColor(preset)?:Color.White
                Box(Modifier.size(27.dp).clip(CircleShape).background(color)
                    .border(if(current==preset)2.dp else 1.dp,AksaraThemeState.foreground.copy(alpha=.42f),CircleShape)
                    .semantics{contentDescription="#"+preset}.aksaraBouncyClick {onApply(preset);invalid=false})
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            BasicTextField(hex,{hex=it.take(7);invalid=false},Modifier.weight(1f).padding(8.dp),
                textStyle=AksaraTypography.style(13f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),
                singleLine=true,cursorBrush=SolidColor(uiAccent()))
            AksaraButton(uiLabel("Apply HEX","Guna HEX"),{invalid=!onApply(hex)},height=36.dp,size=10f)
        }
        if(invalid)AksaraText(uiLabel("Use black or a legible six-digit HEX color.","Gunakan hitam atau warna HEX enam digit yang cukup cerah."),size=10f,color=AksaraUnifiedGlass.secondary)
    }
}
