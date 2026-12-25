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
import androidx.compose.ui.semantics.selected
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
    title:String,onClick:()->Unit,value:String?=null,
    modifier:Modifier=Modifier,icon:@Composable ()->Unit
){
    Row(modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick(onClick=onClick).padding(vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Box(Modifier.size(20.dp),contentAlignment=Alignment.Center){icon()}
        AksaraText(title,Modifier.weight(1f),size=13f,weight=500)
        if(value!=null) AksaraText(value,size=10.5f,color=AksaraUnifiedGlass.secondary)
    }
}
private val appearancePresets=listOf(
    "000000","F4F7FB","79B9EF","9ED8B5","BBA3E6","EA8895","B2BEC9","EE9B58"
)
private val builtInWallpaperOptions=listOf(
    "a_parliament_of_kittens" to "A Parliament of Kittens",
    "rose_in_the_mist" to "Rose in the Mist"
)
private val liveWallpaperOptions=listOf(
    "live:a_parliament_of_kittens" to "A Parliament of Kittens",
    "live:rose_in_the_mist" to "Rose in the Mist"
)
@Composable internal fun AksaraCustomizeTitle(page:String):String=when(page) {
    "themes"->uiLabel("Themes","Tema")
    "language"->uiLabel("App Language","Bahasa Aplikasi")
    "colors"->uiLabel("Colors","Warna")
    "wallpaper"->uiLabel("Wallpaper","Gambar Latar")
    "character"->uiLabel("Character","Watak")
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
            // A theme-default ink saved by an earlier build renders the same foreground as the white swatch.
            ColorEditor(uiLabel("Icon Color","Warna Ikon"),if(appearance.customIconInk)appearance.iconHex else "F4F7FB"){controller.colors(it,controller.state.accentHex,customIconInk=true)}
            ColorEditor(uiLabel("Font Color","Warna Fon"),appearance.accentHex){controller.colors(controller.state.iconHex,it)}
        }
        "wallpaper"->{
            val live=liveSupported&&wallpaperKind=="Live"
            if(liveSupported)AksaraGlobalSelector(listOf("Live","Static"),wallpaperKind){
                if(it!=wallpaperKind)AksaraFeedback.play(context,AksaraSound.TOGGLE)
                wallpaperKind=it
            }
            val options=if(live)liveWallpaperOptions+listOfNotNull(("video" to uiLabel("Imported Video","Video Diimport")).takeIf{controller.video.isFile})
                else builtInWallpaperOptions+listOfNotNull(("custom" to uiLabel("Imported Photo","Gambar Diimport")).takeIf{controller.photo.isFile})
            // The pictures themselves are the choice, two beside each other; the page behind already shows the chosen one in use.
            options.chunked(2).forEach{pair->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    pair.forEach{(id,title)->WallpaperCard(id,title,appearance.wallpaper==id,controller,Modifier.weight(1f)){notice="";controller.wallpaper(id)}}
                    if(pair.size==1)Spacer(Modifier.weight(1f))
                }
            }
            if(live&&appearance.wallpaper in liveWallpaperIds){
                val none=uiLabel("This phone cannot show live wallpapers.","Telefon ini tidak menyokong live wallpaper.")
                AksaraSettingsCluster {
                    AksaraSettingsRow(uiLabel("Use on Your Phone","Guna di Telefon"),"phone",{notice=if(PhoneWallpaper.offer(context,appearance.wallpaper))"" else none},uiLabel("Home & lock screen","Skrin utama & kunci"))
                }
            }
            if(live) AksaraButton(if(importing)uiLabel("Importing…","Mengimport…") else uiLabel("Import Video","Import Video"),{notice="";videoPicker.launch("video/*")},Modifier.fillMaxWidth(),icon="upload",enabled=!importing)
            else AksaraButton(if(importing)uiLabel("Importing…","Mengimport…") else uiLabel("Import Photo","Import Gambar"),{notice="";photoPicker.launch("image/*")},Modifier.fillMaxWidth(),icon="upload",enabled=!importing)
            if(notice.isNotBlank()) AksaraText(notice,size=11f,color=AksaraUnifiedGlass.secondary)
        }
        "character"->SaraPage()
        else->{
            AksaraSettingsCluster {
                AksaraSettingsRow(AksaraCustomizeTitle("themes"),"sun",{onPage("themes")})
                AksaraSettingsRow(AksaraCustomizeTitle("language"),"language",{onPage("language")})
                AksaraSettingsRow(AksaraCustomizeTitle("colors"),"palette",{onPage("colors")})
                AksaraSettingsRow(AksaraCustomizeTitle("wallpaper"),"image",{onPage("wallpaper")})
                AksaraSettingsRow(AksaraCustomizeTitle("character"),"account",{onPage("character")})
            }
            AksaraSettingsCluster {
                AksaraText(uiLabel("Visual Effects","Kesan Visual"),size=12f,weight=600)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraCompactSelector("Liquid Touch",listOf("On","Off"),if(appearance.liquidTouch)"On" else "Off"){choice->
                        controller.liquidTouch(choice=="On")
                        AksaraFeedback.play(context,AksaraSound.TOGGLE)
                    }
                    AksaraCompactSelector("Gravity Chat",listOf("On","Off"),if(appearance.gravityChat)"On" else "Off"){choice->
                        controller.gravityChat(choice=="On")
                        AksaraFeedback.play(context,AksaraSound.TOGGLE)
                    }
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
/** One wallpaper as a tall picture with its name; a still one, so that a page of them costs nothing. */
@Composable private fun WallpaperCard(id:String,title:String,chosen:Boolean,controller:AksaraAppearanceController,modifier:Modifier,onClick:()->Unit) {
    val state=uiLabel("Selected","Dipilih")
    Column(modifier.aksaraBouncyClick(onClick=onClick).semantics{selected=chosen;contentDescription=title},verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.66f).clip(RoundedCornerShape(22.dp)).background(AksaraUnifiedGlass.primary.copy(alpha=.08f))) {
            WallpaperPicture(id,controller)
            if(chosen)Box(Modifier.padding(10.dp).clip(CircleShape).background(Color.Black.copy(alpha=.42f)).padding(horizontal=10.dp,vertical=4.dp)){
                AksaraText(state,size=11f,line=15f,weight=600,color=Color.White)
            }
        }
        AksaraText(title,Modifier.padding(horizontal=4.dp),size=13f,line=18f,weight=600,maxLines=2)
    }
}
/** Read at the size of a card and off the UI thread, never the full wallpaper. */
@Composable private fun WallpaperPicture(id:String,controller:AksaraAppearanceController) {
    val context=LocalContext.current
    val revision=if(id=="custom"||id=="video")controller.state.revision else 0L
    val bitmap by produceState<ImageBitmap?>(null,id,revision) {
        value=null
        value=withContext(Dispatchers.IO) {
            fun decode(options:BitmapFactory.Options)=if(id=="custom")BitmapFactory.decodeFile(controller.photo.absolutePath,options)
                else if(id=="video")BitmapFactory.decodeFile(controller.videoPoster.absolutePath,options)
                else BitmapFactory.decodeResource(context.resources,wallpaperResource(id),options)
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true;inScaled=false}
            decode(bounds)
            if(bounds.outWidth<=0||bounds.outHeight<=0)null else {
                var sample=1
                while(minOf(bounds.outWidth,bounds.outHeight)/(sample*2)>=360)sample*=2
                decode(BitmapFactory.Options().apply{inSampleSize=sample;inScaled=false})?.asImageBitmap()
            }
        }
    }
    // The kittens hold on to the right edge, here too.
    bitmap?.let{Image(it,null,Modifier.fillMaxSize(),alignment=Alignment.CenterEnd,contentScale=ContentScale.Crop)}
}
@Composable private fun AppearancePreview() {
    val previewBackdrop=remember{HazeState()}
    Box(Modifier.fillMaxWidth().height(132.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(17.dp))) {
        ChatWallpaper(Modifier.fillMaxSize().hazeSource(previewBackdrop))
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
@Composable private fun ColorEditor(title:String,current:String,onApply:(String)->Boolean) {
    AksaraSettingsCluster {
        AksaraText(title,size=12f,weight=600)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            appearancePresets.forEach { preset->
                val color=appearanceColor(preset)?:Color.White
                Box(Modifier.size(27.dp).clip(CircleShape).background(color)
                    .border(if(current==preset)2.dp else 1.dp,AksaraThemeState.foreground.copy(alpha=.42f),CircleShape)
                    .semantics{contentDescription="#"+preset;selected=current==preset}.aksaraBouncyClick {onApply(preset)})
            }
        }
    }
}
