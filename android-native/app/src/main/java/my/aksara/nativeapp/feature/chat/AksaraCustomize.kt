package my.aksara.nativeapp.feature.chat

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/** Navigation rows have one shared glass parent, no dividers or redundant next icons. */
@Composable internal fun AksaraSettingsCluster(content:@Composable ColumnScope.()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=17.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=AksaraSpacing.settingsClusterVertical),content=content)
    }
}
@Composable internal fun AksaraSettingsRow(title:String,icon:String,onClick:()->Unit,value:String?=null,iconColor:Color=AksaraColors.foregroundInk,navigationInk:Boolean=false) {
    AksaraSettingsAlignedRow(title,onClick,value=value,icon={AksaraIcon(icon,Modifier.size(20.dp),iconColor,navigationInk=navigationInk)})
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
    "the_quiet_between_tides" to "The Quiet Between Tides",
    "veil_of_clouds" to "Veil of Clouds",
    "behind_the_rose_wall" to "Behind The Rose Wall",
    "moonlight_farewell" to "Moonlight Farewell",
    "nostalgic_horizon" to "Nostalgic Horizon",
    "the_apothecarys_rose" to "The Apothecarys Rose",
    "the_creation_of_cat" to "The Creation of Cat"
)
private val liveWallpaperOptions=listOf(
    "live:the_quiet_between_tides" to "The Quiet Between Tides",
    "live:veil_of_clouds" to "Veil of Clouds",
    "live:behind_the_rose_wall" to "Behind the Rose Wall",
    "live:midnight_rain" to "Midnight Rain",
    "live:deep_into_space" to "Deep Into Space",
    "live:after_the_sunset" to "After the Sunset",
    "live:the_last_train_home" to "The Last Train Home"
)
private fun wallpaperDisplayName(id:String):String =
    (builtInWallpaperOptions+liveWallpaperOptions).firstOrNull{it.first==id}?.second ?: "The Quiet Between Tides"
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
    val context=LocalContext.current
    val videoPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri->
        if(uri!=null&&!importing) {
            importing=true
            scope.launch {
                try {notice=controller.importVideo(uri).orEmpty()}
                finally {importing=false}
            }
        }
    }
    // Real-time wallpapers need RuntimeShader; below Android 13 only Static and imported photos are offered.
    val liveSupported=android.os.Build.VERSION.SDK_INT>=33
    var wallpaperKind by rememberSaveable{mutableStateOf(if(appearance.wallpaper in liveWallpaperIds||appearance.wallpaper=="video")"Live" else "Static")}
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
            AksaraSettingsRow("Liquid Glass","layers",{controller.theme("default")},if(appearance.theme=="default")uiLabel("Default","Lalai") else null)
            AksaraSettingsRow("Light Mode","sun",{controller.theme("light")},if(appearance.theme=="light")uiLabel("Selected","Dipilih") else null)
            AksaraSettingsRow("Dark Mode","moon",{controller.theme("dark")},if(appearance.theme=="dark")uiLabel("Selected","Dipilih") else null)
        }
        "language"->AksaraSettingsCluster {
            AksaraSettingsRow("English","language",{controller.language("en")},if(appearance.language=="en")uiLabel("Selected","Dipilih") else null)
            AksaraSettingsRow("Bahasa Melayu","globe",{controller.language("ms")},if(appearance.language=="ms")uiLabel("Selected","Dipilih") else null)
        }
        "colors"->{
            AppearancePreview()
            ColorEditor(uiLabel("Icon Color","Warna Ikon"),appearance.iconHex.takeIf{appearance.customIconInk}.orEmpty(),onDefault=controller::defaultIconArtwork){controller.colors(it,controller.state.accentHex,customIconInk=true)}
            if(appearance.theme=="default") AksaraSettingsCluster {
                Row(Modifier.fillMaxWidth().heightIn(min=43.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    AksaraText(uiLabel("Font Color","Warna Fon"),Modifier.weight(1f),size=12f,weight=600)
                    AksaraText(uiLabel("White","Putih"),size=10.5f,color=AksaraUnifiedGlass.secondary)
                    Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White))
                }
            } else ColorEditor(uiLabel("Font Color","Warna Fon"),appearance.accentHex){controller.colors(controller.state.iconHex,it)}
        }
        "wallpaper"->{
            AppearancePreview()
            val live=liveSupported&&wallpaperKind=="Live"
            if(liveSupported)AksaraGlobalSelector(listOf("Static","Live"),wallpaperKind){
                if(it!=wallpaperKind)AksaraFeedback.play(context,AksaraSound.TOGGLE)
                wallpaperKind=it
            }
            AksaraSettingsCluster {
                if(live) {
                    liveWallpaperOptions.forEach { (id,title) ->
                        AksaraSettingsAlignedRow(title,{controller.wallpaper(id)},value=if(appearance.wallpaper==id)uiLabel("Selected","Dipilih") else null){
                            LiveShaderWallpaper(id,Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)),thumbnail=true)
                        }
                    }
                    if(controller.video.isFile)AksaraSettingsAlignedRow(uiLabel("Imported Video","Video Diimport"),{controller.wallpaper("video")},value=if(appearance.wallpaper=="video")uiLabel("Selected","Dipilih") else null){ WallpaperThumbnail("video",controller) }
                } else {
                    builtInWallpaperOptions.forEach { (id,title) ->
                        AksaraSettingsAlignedRow(title,{controller.wallpaper(id)},value=if(appearance.wallpaper==id)uiLabel("Selected","Dipilih") else null){ WallpaperThumbnail(id,controller) }
                    }
                    if(controller.photo.isFile)AksaraSettingsAlignedRow(uiLabel("Imported Photo","Gambar Diimport"),{controller.wallpaper("custom")},value=if(appearance.wallpaper=="custom")uiLabel("Selected","Dipilih") else null){ WallpaperThumbnail("custom",controller) }
                }
            }
            if(live) AksaraButton(if(importing)uiLabel("Importing…","Mengimport…") else uiLabel("Import Video","Import Video"),{notice="";videoPicker.launch("video/*")},Modifier.fillMaxWidth(),icon="upload",enabled=!importing)
            else AksaraButton(if(importing)uiLabel("Importing…","Mengimport…") else uiLabel("Import Photo","Import Gambar"),{notice="";photoPicker.launch("image/*")},Modifier.fillMaxWidth(),icon="upload",enabled=!importing)
            if(notice.isNotBlank()) AksaraText(notice,size=11f,color=AksaraUnifiedGlass.secondary)
        }
        else->{
            AksaraSettingsCluster {
                AksaraSettingsRow(AksaraCustomizeTitle("themes"),"sun",{onPage("themes")},when(appearance.theme){"light"->"Light";"dark"->"Dark";else->"Liquid Glass"})
                AksaraSettingsRow(AksaraCustomizeTitle("language"),"language",{onPage("language")},if(appearance.language=="en")"English" else "Bahasa Melayu")
                AksaraSettingsRow(AksaraCustomizeTitle("colors"),"palette",{onPage("colors")})
                AksaraSettingsRow(AksaraCustomizeTitle("wallpaper"),"image",{onPage("wallpaper")},when(appearance.wallpaper){"custom"->uiLabel("Imported Photo","Gambar Diimport");"video"->uiLabel("Imported Video","Video Diimport");else->wallpaperDisplayName(appearance.wallpaper)})
                AksaraSettingsToggleRow(uiLabel("Sound Effect","Kesan Bunyi"),"volume",appearance.soundEffects){on->
                    controller.soundEffects(on)
                    if(on)AksaraFeedback.play(context,AksaraSound.TOGGLE)
                }
                AksaraSettingsToggleRow(uiLabel("Haptic Feedback","Maklum Balas Haptik"),"haptic",appearance.hapticFeedback){on->
                    controller.hapticFeedback(on)
                    AksaraFeedback.play(context,AksaraSound.TOGGLE)
                }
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
/** ON/OFF on the right edge of a settings row, using the shared selector; the value applies immediately. */
@Composable private fun AksaraSettingsToggleRow(title:String,icon:String,enabled:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=43.dp).padding(vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Box(Modifier.size(20.dp),contentAlignment=Alignment.Center){AksaraIcon(icon,Modifier.size(20.dp),AksaraColors.foregroundInk)}
        AksaraText(title,Modifier.weight(1f),size=13f,weight=500)
        Box(Modifier.width(108.dp)){
            AksaraGlobalSelector(listOf("ON","OFF"),if(enabled)"ON" else "OFF"){choice->
                if((choice=="ON")!=enabled)onChange(choice=="ON")
            }
        }
    }
}
/** Decode list thumbnails off the UI thread, never the full wallpaper. */
@Composable private fun WallpaperThumbnail(id:String,controller:AksaraAppearanceController) {
    val context=LocalContext.current
    val revision=if(id=="custom"||id=="video")controller.state.revision else 0L
    val bitmap by produceState<ImageBitmap?>(null,id,revision) {
        value=null
        value=withContext(Dispatchers.IO) {
            val resource=when(id) {
                "veil_of_clouds"->R.drawable.veil_of_clouds
                "behind_the_rose_wall"->R.drawable.behind_the_rose_wall
                "moonlight_farewell"->R.drawable.moonlight_farewell
                "nostalgic_horizon"->R.drawable.nostalgic_horizon
                "the_apothecarys_rose"->R.drawable.the_apothecarys_rose
                "the_creation_of_cat"->R.drawable.the_creation_of_cat
                "the_quiet_between_tides"->R.drawable.the_quiet_between_tides
                else->0
            }
            fun decode(options:BitmapFactory.Options)=if(id=="custom")BitmapFactory.decodeFile(controller.photo.absolutePath,options)
                else if(id=="video")BitmapFactory.decodeFile(controller.videoPoster.absolutePath,options)
                else if(resource!=0)BitmapFactory.decodeResource(context.resources,resource,options) else null
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true;inScaled=false}
            decode(bounds)
            if(bounds.outWidth<=0||bounds.outHeight<=0)null else {
                var sample=1
                while(maxOf(bounds.outWidth,bounds.outHeight)/sample>128)sample*=2
                decode(BitmapFactory.Options().apply{inSampleSize=sample;inScaled=false})?.asImageBitmap()
            }
        }
    }
    bitmap?.let { Image(it,null,Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)),contentScale=ContentScale.Crop) }
}
@Composable private fun AppearancePreview() {
    val previewBackdrop=remember{HazeState()}
    Box(Modifier.fillMaxWidth().height(132.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(17.dp))) {
        ChatWallpaper(Modifier.fillMaxSize().hazeSource(previewBackdrop),ocean=true)
        CompositionLocalProvider(LocalBackdrop provides previewBackdrop,LocalFluidityIme provides false){
            Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    listOf("menu","search","grid","settings").forEach { AksaraIcon(it,Modifier.size(22.dp),AksaraColors.foregroundInk) }
                }
                // A passive preview of the live idle composer, not a second input or voice owner.
                AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=48.dp),radius=24.dp,blur=1.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
                    AdaptiveComposerLayout(draft="",style=AksaraTypography.style(16f,24f).copy(fontFamily=FluidityTypography.body),
                        animate=false,inlineOnly=true,
                        attachment={Box(Modifier.size(40.dp),contentAlignment=Alignment.Center){
                            AksaraIcon("attachment-plus",Modifier.size(21.dp),AksaraUnifiedGlass.primary)
                        }},
                        editor={Box(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=2.dp),contentAlignment=Alignment.Center){
                            AksaraComposerPlaceholder(uiLabel("Ask Aksara Anything...","Tanya Aksara Apa Sahaja..."),fontSize=11f)
                        }},
                        actions={Box(Modifier.size(40.dp),contentAlignment=Alignment.Center){
                            AksaraIcon("mic",Modifier.size(21.dp),AksaraUnifiedGlass.primary)
                        }})
                }
            }
        }
    }
}
@Composable private fun ColorEditor(title:String,current:String,onDefault:(()->Unit)?=null,onApply:(String)->Boolean) {
    AksaraSettingsCluster {
        AksaraText(title,size=12f,weight=600)
        if(onDefault!=null) AksaraButton(if(current.isEmpty())uiLabel("Theme default · Selected","Lalai tema · Dipilih") else uiLabel("Theme default","Lalai tema"),onDefault,Modifier.fillMaxWidth(),height=36.dp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            appearancePresets.forEach { preset->
                val color=appearanceColor(preset)?:Color.White
                Box(Modifier.size(27.dp).clip(CircleShape).background(color)
                    .border(if(current==preset)2.dp else 1.dp,AksaraThemeState.foreground.copy(alpha=.42f),CircleShape)
                    .semantics{contentDescription="#"+preset}.aksaraBouncyClick {onApply(preset)})
            }
        }

    }
}
