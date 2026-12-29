package my.aksara.nativeapp.feature.chat

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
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

/**
 * One group of related settings: a piece of glass of its own on an open page, a calm row of the enclosing glass inside a
 * dialog. [readable] settles the picture behind paragraphs with more blur, never with a darker layer.
 */
@Composable internal fun AksaraSettingsCluster(readable:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=26.dp,border=Color.Transparent,refractionScale=.7f,readable=readable) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=AksaraSpacing.settingsClusterVertical),content=content)
    }
}
@Composable internal fun AksaraSettingsRow(title:String,icon:String,onClick:()->Unit,value:String?=null,iconColor:Color=AksaraColors.foregroundInk,navigationInk:Boolean=false) {
    AksaraSettingsAlignedRow(title,onClick,value=value,icon={AksaraIcon(icon,Modifier.size(21.dp),iconColor,navigationInk=navigationInk)})
}

/** Shared label baseline and icon column in Chat and Code settings. What a row has to say stands under its name. */
@Composable internal fun AksaraSettingsAlignedRow(
    title:String,onClick:()->Unit,value:String?=null,
    modifier:Modifier=Modifier,trailing:(@Composable ()->Unit)?=null,icon:@Composable ()->Unit
){
    Row(modifier.fillMaxWidth().heightIn(min=50.dp).aksaraBouncyClick(onClick=onClick).padding(vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
        Box(Modifier.size(22.dp),contentAlignment=Alignment.Center){icon()}
        Column(Modifier.weight(1f)){
            AksaraText(title,size=15f,line=20f,weight=550)
            if(!value.isNullOrBlank())AksaraText(value,size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
        }
        trailing?.invoke()
    }
}
/** The groups of wallpapers. Living ones are drawn as they are seen and answer to a finger, the time of day and music. */
private const val LIVING="Living"
private const val STILL="Still"
private val appearancePresets=listOf(
    "000000","F4F7FB","79B9EF","9ED8B5","BBA3E6","EA8895","B2BEC9","EE9B58"
)
private val builtInWallpaperOptions=listOf(
    "the_letter_beneath_the_water" to "The Letter Beneath the Water",
    "where_fireflies_gather" to "Where Fireflies Gather",
    "a_parliament_of_kittens" to "A Parliament of Kittens",
    "rose_in_the_mist" to "Rose in the Mist"
)
private val liveWallpaperOptions=listOf(
    "live:the_letter_beneath_the_water" to "The Letter Beneath the Water",
    "live:where_fireflies_gather" to "Where Fireflies Gather",
    "live:a_parliament_of_kittens" to "A Parliament of Kittens",
    "live:rose_in_the_mist" to "Rose in the Mist"
)
@Composable internal fun AksaraCustomizeTitle(page:String):String=when(page) {
    "themes"->uiLabel("Themes","Tema")
    "language"->uiLabel("Language","Bahasa")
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
    // Real-time wallpapers need RuntimeShader; below Android 13 only videos and still pictures are offered.
    val liveSupported=android.os.Build.VERSION.SDK_INT>=33
    var wallpaperKind by rememberSaveable{mutableStateOf(when(appearance.wallpaper){in liveWallpaperIds->LIVING;"video"->"Video";else->STILL})}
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
        // Each choice shows itself; the round mark says which one is in use.
        "themes"->AksaraSettingsCluster {
            Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                listOf("default" to "Liquid Glass","light" to "Light Mode","dark" to "Dark Mode").forEach{(id,title)->
                    ThemeCard(id,title,appearance.theme==id,controller,Modifier.weight(1f)){controller.theme(id)}
                }
            }
        }
        "language"->AksaraSettingsCluster(readable=true) {
            AksaraSettingsChoice("English","language",appearance.language=="en",note="Ask Aksara Anything..."){controller.language("en")}
            AksaraSettingsChoice("Bahasa Melayu","globe",appearance.language=="ms",note="Tanya Aksara Apa Sahaja..."){controller.language("ms")}
        }
        "colors"->{
            AppearancePreview()
            // A theme-default ink saved by an earlier build renders the same foreground as the white swatch.
            AksaraGroupLabel(uiLabel("Icon Color","Warna Ikon"))
            ColorEditor(if(appearance.customIconInk)appearance.iconHex else "F4F7FB"){controller.colors(it,controller.state.accentHex,customIconInk=true)}
            AksaraGroupLabel(uiLabel("Font Color","Warna Fon"))
            ColorEditor(appearance.accentHex){controller.colors(controller.state.iconHex,it)}
        }
        "wallpaper"->{
            val kinds=if(liveSupported)listOf(LIVING,"Video",STILL) else listOf("Video",STILL)
            val names=kinds.associateWith{when(it){LIVING->uiLabel("Living","Hidup");STILL->uiLabel("Still","Pegun");else->"Video"}}
            AksaraGlobalSelector(kinds.map(names::getValue),names[wallpaperKind]?:names.getValue(STILL)){choice->
                val next=kinds.first{names[it]==choice}
                if(next!=wallpaperKind)AksaraFeedback.play(context,AksaraSound.TOGGLE)
                wallpaperKind=next;notice=""
            }
            val options=when(wallpaperKind){
                LIVING->liveWallpaperOptions
                "Video"->listOfNotNull(("video" to uiLabel("Imported Video","Video Diimport")).takeIf{controller.video.isFile})
                else->builtInWallpaperOptions+listOfNotNull(("custom" to uiLabel("Imported Photo","Gambar Diimport")).takeIf{controller.photo.isFile})
            }
            if(options.isNotEmpty())AksaraSettingsCluster {
                if(options.size>1 && aksaraMotionAllowed()) key(wallpaperKind) {
                    WallpaperStack(options,appearance.wallpaper,controller){id->
                        notice=""
                        controller.wallpaper(id)
                    }
                } else Column(Modifier.padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    options.chunked(2).forEach{pair->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            pair.forEach{(id,title)->WallpaperCard(id,title,appearance.wallpaper==id,controller,Modifier.weight(1f)){notice="";controller.wallpaper(id)}}
                            if(pair.size==1)Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            when(wallpaperKind){
                LIVING->if(android.os.Build.VERSION.SDK_INT>=33 && appearance.wallpaper in liveWallpaperIds && PhoneWallpaper.canOffer(appearance.wallpaper)){
                    val none=uiLabel("This phone cannot show living wallpapers.","Telefon ini tidak menyokong wallpaper hidup.")
                    AksaraButton(uiLabel("Use on Your Phone","Guna di Telefon"),{notice=if(PhoneWallpaper.offer(context,appearance.wallpaper))"" else none},Modifier.fillMaxWidth(),icon="phone",height=50.dp,size=14f)
                }
                "Video"->AksaraButton(if(importing)uiLabel("Importing…","Mengimport…") else uiLabel("Import Video","Import Video"),{notice="";videoPicker.launch("video/*")},Modifier.fillMaxWidth(),icon="upload",enabled=!importing,height=50.dp,size=14f)
                else->AksaraButton(if(importing)uiLabel("Importing…","Mengimport…") else uiLabel("Import Photo","Import Gambar"),{notice="";photoPicker.launch("image/*")},Modifier.fillMaxWidth(),icon="upload",enabled=!importing,height=50.dp,size=14f)
            }
            if(notice.isNotBlank()) AksaraText(notice,size=11f,color=AksaraUnifiedGlass.secondary)
        }
        "character"->SaraPage()
        else->{
            AksaraSettingsCluster {
                AksaraSettingsRow(AksaraCustomizeTitle("character"),"person-outline",{onPage("character")})
                AksaraSettingsRow(AksaraCustomizeTitle("themes"),"sun",{onPage("themes")})
                AksaraSettingsRow(AksaraCustomizeTitle("wallpaper"),"image",{onPage("wallpaper")})
                AksaraSettingsRow(AksaraCustomizeTitle("colors"),"palette",{onPage("colors")})
                AksaraSettingsRow(AksaraCustomizeTitle("language"),"language",{onPage("language")})
            }
            AksaraGroupLabel(uiLabel("Visual Effects","Kesan Visual"))
            AksaraSettingsCluster {
                AksaraCompactSelector("Liquid Touch",listOf("On","Off"),if(appearance.liquidTouch)"On" else "Off",icon="ink-drop"){choice->
                    controller.liquidTouch(choice=="On")
                    AksaraFeedback.play(context,AksaraSound.TOGGLE)
                }
                AksaraCompactSelector("Gravity Chat",listOf("On","Off"),if(appearance.gravityChat)"On" else "Off",icon="layers"){choice->
                    controller.gravityChat(choice=="On")
                    AksaraFeedback.play(context,AksaraSound.TOGGLE)
                }
            }
            AksaraSettingsCluster { AksaraSettingsRow(uiLabel("Reset to Default","Pulihkan Tetapan Asal"),"undo",{resetConfirm=true}) }
            if(resetConfirm)AksaraConfirmDialog("Reset to Default","Pulihkan Tetapan Asal",uiLabel("Restore default appearance?","Pulihkan penampilan asal?"),
                uiLabel("Reset","Pulihkan"),{resetConfirm=false},controller::reset)
        }
    }
}
/** The bright round mark on a chosen picture. */
@Composable internal fun BoxScope.PictureMark() =
    Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(26.dp).clip(CircleShape).background(Color.White.copy(alpha=.86f)),contentAlignment=Alignment.Center){
        AksaraIcon("confirm",Modifier.size(16.dp),Color(0xFF2B2520),directAsset=true)
    }
/** The theme in small: its own ground, two lines of text and a message box. */
@Composable private fun ThemeCard(id:String,title:String,chosen:Boolean,controller:AksaraAppearanceController,modifier:Modifier,onClick:()->Unit) {
    val (ground,line)=when(id){"light"->AksaraVisualPolicy.lightBackground to AksaraVisualPolicy.lightSelectedSurface;"dark"->Color(0xFF17171A) to Color(0xFF3A3A40);else->Color.Transparent to Color.White.copy(alpha=.42f)}
    Column(modifier.aksaraBouncyClick(onClick=onClick).semantics{selected=chosen;contentDescription=title},verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.58f).clip(RoundedCornerShape(20.dp)).background(ground)) {
            if(id=="default")WallpaperPicture(controller.state.wallpaper,controller)
            Column(Modifier.fillMaxSize().padding(11.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.height(32.dp))
                listOf(1f,.62f).forEach{Box(Modifier.fillMaxWidth(it).height(9.dp).clip(CircleShape).background(line))}
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().height(22.dp).clip(CircleShape).background(line))
            }
            if(chosen)PictureMark()
        }
        AksaraText(title,Modifier.padding(horizontal=4.dp),size=13f,line=18f,weight=600,maxLines=2)
    }
}
/** Horizontal deck. Browsing never applies a wallpaper or starts another renderer. */
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun WallpaperStack(
    options:List<Pair<String,String>>,selected:String,controller:AksaraAppearanceController,onChoose:(String)->Unit
) {
    val pager=rememberPagerState(initialPage=options.indexOfFirst{it.first==selected}.coerceAtLeast(0)) { options.size }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
        val inset=maxOf(maxWidth*.15f,(maxWidth-270.dp)/2)
        HorizontalPager(state=pager,contentPadding=PaddingValues(horizontal=inset),
            pageSpacing=12.dp,key={options[it].first},modifier=Modifier.fillMaxWidth()) { index ->
            val (id,title)=options[index]
            // Hold the outgoing page under its successor, reversing exactly on back-drag.
            WallpaperCard(id,title,selected==id,controller,Modifier.fillMaxWidth().graphicsLayer {
                val behind=(pager.currentPage-index+pager.currentPageOffsetFraction).coerceIn(0f,1f)
                val direction=if(layoutDirection==LayoutDirection.Rtl) -1f else 1f
                translationX=direction*behind*(size.width+12.dp.toPx())*.90f
                scaleX=1f-.12f*behind
                scaleY=scaleX
                alpha=1f-behind*behind
            }) { onChoose(id) }
        }
    }
}

/** One wallpaper as a tall picture with its name; a still one, so that a page of them costs nothing. */
@Composable private fun WallpaperCard(id:String,title:String,chosen:Boolean,controller:AksaraAppearanceController,modifier:Modifier,onClick:()->Unit) {
    Column(modifier.aksaraBouncyClick(onClick=onClick).semantics{selected=chosen;contentDescription=title},verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.66f).clip(RoundedCornerShape(22.dp)).background(AksaraUnifiedGlass.primary.copy(alpha=.08f))) {
            WallpaperPicture(id,controller)
            if(chosen)PictureMark()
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
    Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(26.dp))) {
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
@Composable private fun ColorEditor(current:String,onApply:(String)->Boolean) {
    AksaraSettingsCluster {
        Column(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            appearancePresets.chunked(4).forEach { row->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
                    row.forEach { preset->
                        val color=appearanceColor(preset)?:Color.White
                        Box(Modifier.size(48.dp).semantics{contentDescription="#"+preset;selected=current==preset}.aksaraBouncyClick {onApply(preset)},contentAlignment=Alignment.Center) {
                            Box(Modifier.size(42.dp).clip(CircleShape).background(color),contentAlignment=Alignment.Center) {
                                if(current==preset)AksaraIcon("confirm",Modifier.size(20.dp),if(color.luminance()<.4f)Color.White else Color(0xFF2B2520),directAsset=true)
                            }
                        }
                    }
                }
            }
        }
    }
}
