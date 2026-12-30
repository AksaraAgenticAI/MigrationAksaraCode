package my.aksara.nativeapp

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import android.view.View
import androidx.annotation.RequiresApi
import org.junit.Assert.assertNull
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import my.aksara.look.LiquidGlassMaterial
import my.aksara.look.AksaraLook
import my.aksara.look.AksaraWallpaper
import my.aksara.look.GlassSurface
import my.aksara.look.WallpaperPicture
import my.aksara.look.aksaraGlass
import my.aksara.nativeapp.core.design.FluidityLens
import my.aksara.nativeapp.core.design.HistoricalGlass32
import my.aksara.nativeapp.core.design.AksaraGlassSurface
import my.aksara.nativeapp.core.design.AksaraModalFocusLayer
import my.aksara.nativeapp.core.design.LocalFocusedGlassBackdrop
import my.aksara.nativeapp.core.design.AksaraSelectionLens
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LiquidGlassRole
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.core.design.aksaraBackdropBlur
import my.aksara.nativeapp.core.design.liquidGlassSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Collections
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Phase 1 gate: actual RenderEffect + Haze captured source and native Canvas
 * shader, with the same synthetic line pattern. No user content or network.
 * Never interprets a software-GPU emulator as a physical device benchmark.
 */
class LiquidGlassOpticalGateTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    private enum class Path { RAW, BASELINE, PREVIOUS_32, CANDIDATE, CANDIDATE_FRESH, CANVAS, PRODUCTION, PRODUCTION_INTRINSIC, SELECT_LEFT, SELECT_RIGHT, SEARCH, FOCUSED_BASE, FOCUSED_SURFACE, FOCUSED_PANEL, FOCUSED_PANEL_CARD, OFFSCREEN_SOURCE, STANDALONE_OWNER, NESTED_OWNER }
    private var path by mutableStateOf(Path.RAW)
    private var tick by mutableIntStateOf(0)
    private var variant by mutableIntStateOf(0)
    private var productionRole by mutableStateOf(LiquidGlassRole.Floating)
    private enum class WindowPath { RAW, VIEW, COMPOSE }
    private var windowPath by mutableStateOf(WindowPath.RAW)
    private var windowOffset by mutableIntStateOf(8)


    @RequiresApi(33)
    @Composable private fun Fixture() {
        val density = LocalDensity.current.density
        val width = (180 * density).roundToInt()
        val height = (120 * density).roundToInt()
        val stripe = (6 * density).roundToInt().coerceAtLeast(2)
        val picture = remember(width,height,stripe,variant) {
            Bitmap.createBitmap(IntArray(width*height) { i ->
                if (variant == 2) 0xff806e60.toInt() else if (variant == 3) {
                    val grey = (24+((i%width)/density*8).roundToInt()).coerceAtMost(235)
                    android.graphics.Color.rgb(grey,grey,grey)
                } else if ((i % width / stripe + i / width / (stripe*3) + variant) % 2 == 0) 0xffe8e8e8.toInt() else 0xff202020.toInt()
            },width,height,Bitmap.Config.ARGB_8888)
        }
        val haze = remember { HazeState() }
        val old = remember { FluidityLens() }
        val lens = remember { requireNotNull(LiquidGlassMaterial.Renderer.create()) { "RuntimeShader compilation failed" } }
        val previous = remember { requireNotNull(HistoricalGlass32.Renderer.create()) }
        val canvasLens = remember { requireNotNull(LiquidGlassMaterial.Renderer.create()) }
        val input = remember(picture) { BitmapShader(picture,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP) }
        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
        val style = remember { aksaraBackdropBlur(3.dp) }
        // Both modes render the same 164x104dp optical shape. The candidate
        // receives 8dp of real overscan and avoids the baseline pre-blur.
        val pad = 8 * density
        val corner = 22 * density
        val motion = { LiquidGlassMaterial.Motion(lightX = (tick % 21 - 10)/10f, lightY = -1f) }
        Box(Modifier.size(180.dp,120.dp).testTag("optical-gate")) {
            Image(picture.asImageBitmap(),null,Modifier.matchParentSize().hazeSource(haze),contentScale=ContentScale.FillBounds)
            when (path) {
                Path.RAW -> Unit
                Path.OFFSCREEN_SOURCE -> Box(Modifier.offset((-28).dp,0.dp).size(172.dp,120.dp)
                    .background(Color.Magenta).liquidGlassSource(haze))
                Path.BASELINE -> Box(Modifier.offset(8.dp,8.dp).size(164.dp,104.dp).graphicsLayer {
                    if(size.width>1f && size.height>1f) renderEffect = requireNotNull(old.effect(size.width,size.height,corner,density,lightX=motion().lightX))
                }.hazeBlur(HazeInput.Sources(haze),style,HazePerformanceMode.Quality))
                Path.PREVIOUS_32 -> Box(Modifier.matchParentSize().graphicsLayer {
                    if (size.width > 2*pad+1 && size.height > 2*pad+1) {
                        val g = HistoricalGlass32.Geometry(size.width-2*pad,size.height-2*pad,corner,density,size.width,size.height,pad,pad)
                        renderEffect = requireNotNull(previous.effect(g,HistoricalGlass32.Motion(lightX=motion().lightX,lightY=-1f))).asComposeRenderEffect()
                    }
                }.liquidGlassSource(haze))
                Path.CANDIDATE, Path.CANDIDATE_FRESH -> {
                    val active = if (path == Path.CANDIDATE_FRESH) remember(tick) {
                        requireNotNull(LiquidGlassMaterial.Renderer.create())
                    } else lens
                    Box(Modifier.matchParentSize().graphicsLayer {
                        if (size.width > 2*pad+1 && size.height > 2*pad+1) {
                            val geometry = LiquidGlassMaterial.Geometry(size.width-2*pad,size.height-2*pad,corner,density,size.width,size.height,pad,pad)
                            renderEffect = requireNotNull(active.effect(geometry,motion())).asComposeRenderEffect()
                        }
                    }.liquidGlassSource(haze))
                }
                Path.FOCUSED_BASE, Path.FOCUSED_SURFACE, Path.FOCUSED_PANEL, Path.FOCUSED_PANEL_CARD -> {
                    val focused = requireNotNull(AksaraModalFocusLayer(haze,{1f},Modifier.matchParentSize(),takesTouch=false))
                    if(path==Path.FOCUSED_SURFACE) CompositionLocalProvider(LocalBackdrop provides haze,LocalFocusedGlassBackdrop provides focused) {
                        AksaraGlassSurface(Modifier.offset(8.dp,8.dp).size(164.dp,104.dp),radius=22.dp,
                            role=LiquidGlassRole.Modal,physics=false) {}
                    }
                    if(path==Path.FOCUSED_PANEL || path==Path.FOCUSED_PANEL_CARD)
                        CompositionLocalProvider(LocalBackdrop provides haze,LocalFocusedGlassBackdrop provides focused) {
                            // Full-height shell with a left edge outside the viewport, just like Dashboard.
                            AksaraGlassSurface(Modifier.offset((-28).dp,0.dp).size(172.dp,120.dp),
                                radius=20.dp,role=LiquidGlassRole.Modal,physics=false,bevelLimitDp=10f) {
                                if(path==Path.FOCUSED_PANEL_CARD) AksaraGlassSurface(
                                    Modifier.offset(80.dp,33.dp).size(80.dp,54.dp),radius=14.dp,
                                    role=LiquidGlassRole.Row,physics=false,border=Color.Transparent) {}
                            }
                        }
                }
                Path.STANDALONE_OWNER, Path.NESTED_OWNER -> CompositionLocalProvider(LocalBackdrop provides haze) {
                    if(path==Path.NESTED_OWNER) AksaraGlassSurface(Modifier.offset(8.dp,8.dp).size(164.dp,104.dp),
                        radius=22.dp,role=LiquidGlassRole.Modal,physics=false) {
                        AksaraSelectionLens(Modifier.offset(6.dp,4.dp).size(60.dp,48.dp),24.dp,Color.Transparent)
                    } else AksaraSelectionLens(Modifier.offset(14.dp,12.dp).size(60.dp,48.dp),24.dp,Color.Transparent)
                }
                Path.SEARCH -> CompositionLocalProvider(LocalBackdrop provides haze) {
                    AksaraGlassSurface(Modifier.offset(8.dp,37.dp).size(164.dp,46.dp),
                        radius=999.dp,role=LiquidGlassRole.Row,physics=false) {}
                }
                Path.SELECT_LEFT, Path.SELECT_RIGHT -> CompositionLocalProvider(LocalBackdrop provides haze) {
                    AksaraGlassSurface(Modifier.matchParentSize(),radius=18.dp,role=LiquidGlassRole.Modal,physics=false) {
                        val left=if(path==Path.SELECT_LEFT) 24.dp else 96.dp
                        AksaraSelectionLens(Modifier.offset(left,36.dp).size(60.dp,48.dp),24.dp,Color.Transparent)
                    }
                }
                Path.PRODUCTION, Path.PRODUCTION_INTRINSIC -> CompositionLocalProvider(LocalBackdrop provides haze) {
                    val surface = Modifier.offset(8.dp,8.dp).then(
                        if(path==Path.PRODUCTION_INTRINSIC) Modifier.width(IntrinsicSize.Max).height(IntrinsicSize.Min)
                        else Modifier.size(164.dp,104.dp)).testTag("production-surface")
                    AksaraGlassSurface(surface,
                        radius=22.dp,role=productionRole,physics=false,bubbleTint=Color.Transparent) {
                        Box(Modifier.size(164.dp,104.dp)) {
                            Box(Modifier.align(Alignment.Center).size(16.dp).background(Color(0xff19db72)))
                        }
                    }
                }
                Path.CANVAS -> Canvas(Modifier.matchParentSize()) {
                    val geometry=LiquidGlassMaterial.Geometry(size.width-2*pad,size.height-2*pad,corner,density,size.width,size.height,pad,pad)
                    paint.shader=requireNotNull(canvasLens.paintShader(input,geometry,motion()))
                    check(input.filterMode == BitmapShader.FILTER_MODE_LINEAR) {
                        "Canvas RuntimeShader child must explicitly interpolate samples"
                    }
                    drawIntoCanvas { it.nativeCanvas.drawRect(0f,0f,size.width,size.height,paint) }
                }
            }
            // Deliberately not in the shader layer. A change here would be foreground distortion.
            if(path!=Path.PRODUCTION && path!=Path.PRODUCTION_INTRINSIC) Box(Modifier.align(Alignment.Center).size(16.dp).background(Color(0xff19db72)))
        }
    }

    private fun capture(which: Path, frame:Int = 0): Bitmap {
        compose.runOnIdle { path=which;tick=frame }
        compose.waitForIdle()
        // Source/effect layers need separate Android render frames.
        Thread.sleep(250)
        return compose.onNodeWithTag("optical-gate").captureToImage().asAndroidBitmap()
    }

    private fun distance(a:Int,b:Int):Int =
        abs(android.graphics.Color.red(a)-android.graphics.Color.red(b))+
        abs(android.graphics.Color.green(a)-android.graphics.Color.green(b))+
        abs(android.graphics.Color.blue(a)-android.graphics.Color.blue(b))

    private fun evidenceDir(): File = File(requireNotNull(compose.activity.getExternalFilesDir(null)),"evidence/liquid-glass-phase1").apply {
        check(isDirectory || mkdirs())
    }

    private fun keep(image:Bitmap,name:String) {
        File(evidenceDir(),name+".png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
    }

    @Test fun stillMaterialReusesEffectButGeometryAndMotionInvalidateIt() {
        if (Build.VERSION.SDK_INT < 33) return
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val lens = requireNotNull(LiquidGlassMaterial.Renderer.create())
            val g = LiquidGlassMaterial.Geometry(164f, 104f, 22f, 1f, 180f, 120f, 8f, 8f)
            val m = LiquidGlassMaterial.Motion()
            val first = requireNotNull(lens.effect(g, m))
            org.junit.Assert.assertSame(first, lens.effect(g.copy(), m.copy()))
            assertNull(lens.effect(g.copy(left = Float.NaN), m))
            assertNull(lens.effect(g, m.copy(press = Float.POSITIVE_INFINITY)))
            org.junit.Assert.assertSame(first, lens.effect(g, m))
            val moving = requireNotNull(lens.effect(g, m.copy(press = .6f, touchX = 36f, touchY = 42f)))
            org.junit.Assert.assertNotSame(first, moving)
            val resized = requireNotNull(lens.effect(g.copy(width = 160f), m))
            org.junit.Assert.assertNotSame(moving, resized)
            org.junit.Assert.assertSame(resized, lens.effect(g.copy(width = 160f), m))
        }
    }

    @Test fun reusedLensMatchesFreshLensAfterLightChanges() {
        if (Build.VERSION.SDK_INT < 33) return
        compose.setContent { Fixture() }
        // Keep one renderer moving through several different light values,
        // then compare each exact frame with a newly initialized renderer.
        val frames = listOf(0, 5, 14, 20, 0)
        val reused = frames.map { capture(Path.CANDIDATE, it) }
        frames.forEachIndexed { index, frame ->
            val fresh = capture(Path.CANDIDATE_FRESH, frame)
            val prior = reused[index]
            assertTrue(prior.width == fresh.width && prior.height == fresh.height)
            val expected = IntArray(fresh.width * fresh.height)
            val actual = IntArray(expected.size)
            fresh.getPixels(expected, 0, fresh.width, 0, 0, fresh.width, fresh.height)
            prior.getPixels(actual, 0, prior.width, 0, 0, prior.width, prior.height)
            assertTrue("Cached native uniforms changed pixels for light frame $frame",
                actual.contentEquals(expected))
        }
    }

    @Test fun sourceAndCanvasReallyRefractAndPreserveForeground() {
        if(Build.VERSION.SDK_INT<33) {
            assertNull("Unsupported API must not create a runtime lens",LiquidGlassMaterial.Renderer.create())
            return
        }
        compose.setContent { Fixture() }
        val raw = capture(Path.RAW)
        val candidate = capture(Path.CANDIDATE)
        val native = capture(Path.CANVAS)
        // Preserve the actual visual evidence even if a pixel assertion fails.
        keep(raw,"raw");keep(candidate,"compose");keep(native,"native")
        val density=compose.activity.resources.displayMetrics.density
        val y=raw.height/2
        val from=(9*density).roundToInt()
        val to=(27*density).roundToInt()
        val mid=raw.width/2
        val foreground=raw.getPixel(mid,y)
        assertTrue("Fixture foreground missing",android.graphics.Color.green(foreground)>180)
        for ((name,image) in listOf("compose" to candidate,"native" to native)) {
            assertTrue("Unexpected image dimensions",image.width==raw.width&&image.height==raw.height)
            var darkened=0
            for(x in from..to) {
                // A white stripe becoming dark cannot be explained by a white rim highlight.
                if(android.graphics.Color.red(raw.getPixel(x,y))>180 && android.graphics.Color.red(image.getPixel(x,y))<90) darkened++
            }
            assertTrue("$name: no refracted stripe displacement (darkened=$darkened)",darkened>=2)
            for(x in mid+(14*density).roundToInt()..mid+(25*density).roundToInt()) {
                assertTrue("$name: interior grid changed at $x",distance(raw.getPixel(x,y),image.getPixel(x,y))<=9)
            }
            assertTrue("$name: foreground was processed by the lens",distance(foreground,image.getPixel(mid,y))<=3)
        }
        var agreement=0
        for(x in from..to) if(distance(candidate.getPixel(x,y),native.getPixel(x,y))<=24) agreement++
        val edgeSamples = (from..to).map { x ->
            JSONObject().put("x",x).put("raw",raw.getPixel(x,y))
                .put("compose",candidate.getPixel(x,y)).put("native",native.getPixel(x,y))
                .put("rgbDistance",distance(candidate.getPixel(x,y),native.getPixel(x,y)))
        }
        File(evidenceDir(),"edge-comparison.json").writeText(JSONObject()
            .put("density",density.toDouble()).put("y",y).put("agreement",agreement)
            .put("samples",JSONArray(edgeSamples)).toString(2))
        assertTrue("Compose and Canvas optical edge disagrees: $agreement of ${to-from+1}",agreement>=(to-from+1)*.70)
        // Replace the actual captured source, not the lens uniforms or foreground.
        compose.runOnIdle { variant=1 }
        val replacement=capture(Path.RAW)
        val changed=capture(Path.CANDIDATE)
        keep(replacement,"raw-replaced-source");keep(changed,"compose-replaced-source")
        val x=mid+(20*density).roundToInt()
        assertTrue("Fixture must change its interior source",distance(raw.getPixel(x,y),replacement.getPixel(x,y))>100)
        assertTrue("Lens retained an old frame",distance(replacement.getPixel(x,y),changed.getPixel(x,y))<=9)
    }

    @Test fun productionSharedSurfaceRefractsWithoutChangingForegroundOrOuterBounds() {
        if(Build.VERSION.SDK_INT<33) return
        val previousTheme=AksaraThemeState.theme
        try {
            compose.runOnUiThread { AksaraThemeState.set("default") }
            compose.setContent { Fixture() }
            val raw=capture(Path.RAW)
            val density=compose.activity.resources.displayMetrics.density
            val y=raw.height/2
            for(role in listOf(LiquidGlassRole.Floating,LiquidGlassRole.Modal,LiquidGlassRole.Bubble,
                LiquidGlassRole.Row,LiquidGlassRole.Content)) {
                compose.runOnIdle { productionRole=role }
                val rendered=capture(Path.PRODUCTION)
                keep(rendered,"production-"+role.name.lowercase())
                assertTrue("$role: changed foreground",distance(raw.getPixel(raw.width/2,y),rendered.getPixel(raw.width/2,y))<=3)
                // Overscan must stay within the existing surface outline.
                for(x in 0..(5*density).roundToInt()) {
                    assertTrue("$role: overscan leaked at $x",distance(raw.getPixel(x,y),rendered.getPixel(x,y))<=9)
                }
                val darkened=((9*density).roundToInt()..(27*density).roundToInt()).count { x ->
                    android.graphics.Color.red(raw.getPixel(x,y))>180 && android.graphics.Color.red(rendered.getPixel(x,y))<90
                }
                assertTrue("$role: production optical edge missing ($darkened)",darkened>=2)
                for(x in raw.width/2+(14*density).roundToInt()..raw.width/2+(25*density).roundToInt()) {
                    assertTrue("$role: clear interior changed at $x",distance(raw.getPixel(x,y),rendered.getPixel(x,y))<=9)
                }
            }
            compose.runOnIdle { variant=1 }
            val newSource=capture(Path.RAW)
            val newGlass=capture(Path.PRODUCTION)
            keep(newGlass,"production-replaced-source")
            val x=raw.width/2+(20*density).roundToInt()
            assertTrue("Production fixture source must change",distance(raw.getPixel(x,y),newSource.getPixel(x,y))>100)
            assertTrue("Production backdrop stale",distance(newSource.getPixel(x,y),newGlass.getPixel(x,y))<=9)
        } finally {
            compose.runOnUiThread { AksaraThemeState.set(previousTheme) }
        }
    }

    @Test fun flatWallpaperKeepsStraightEdgesClearAndCurvedHighlightsVisible() {
        if(Build.VERSION.SDK_INT<33) return
        val previous=AksaraThemeState.theme
        try {
            compose.runOnUiThread { AksaraThemeState.set("default"); variant=2 }
            compose.setContent { Fixture() }
            val raw=capture(Path.RAW)
            val density=compose.activity.resources.displayMetrics.density
            fun px(dp:Int)=(dp*density).roundToInt()
            fun verify(which:Path, straight:IntRange, top:Int, bottom:Int, cap:IntRange) {
                val image=capture(which)
                keep(image,"uniform-${which.name}")
                fun delta(x:Int,y:Int)=distance(raw.getPixel(x,y),image.getPixel(x,y))
                for(x in px(straight.first)..px(straight.last)) {
                    // The owner explicitly requires a visible broad straight
                    // shoulder, not the previous completely invisible body.
                    // Retain the <=9 boundary limit; additionally reject a
                    // narrow or doubled radial light band and overbright rim.
                    for(profile in listOf(
                        (0..15).map{d->delta(x,px(top+d))},
                        (1..16).map{d->delta(x,px(bottom-d))})) {
                        assertTrue("$which white boundary at $x: $profile",profile.first()<=9)
                        val peak=profile.max()
                        assertTrue("$which overbright straight rim at $x: $profile",peak<=70)
                        if(peak>15){
                            assertTrue("$which thin white band at $x: $profile",profile.count{it>=peak*.5f}>=4)
                            assertTrue("$which highlight is at the clip: $profile",profile.indexOf(peak)>=3)
                        }
                        for(i in profile.indices) for(j in i+1 until profile.size) for(k in j+1 until profile.size) {
                            val both=minOf(profile[i],profile[k])
                            assertTrue("$which double straight reflection: $profile",both<20||both-profile[j]<12)
                        }
                    }
                }
                assertTrue("$which lost its curved highlight", (px(cap.first)..px(cap.last)).any { x ->
                    (px(bottom-20) until px(bottom)).any { y -> delta(x,y)>9 }
                })
            }
            verify(Path.SELECT_LEFT,51..57,36,84,25..46)
            verify(Path.SEARCH,50..130,37,83,9..30)
        } finally {
            compose.runOnUiThread { AksaraThemeState.set(previous) }
        }
    }

    @Test fun nestedSelectionMovesWithoutLeavingTintOrAnOldLens() {
        if(Build.VERSION.SDK_INT<33) return
        val previous=AksaraThemeState.theme
        try {
            compose.runOnUiThread { AksaraThemeState.set("default") }
            compose.setContent { Fixture() }
            val raw=capture(Path.RAW)
            val left=capture(Path.SELECT_LEFT)
            val right=capture(Path.SELECT_RIGHT)
            keep(left,"selector-left")
            keep(right,"selector-right")
            val density=compose.activity.resources.displayMetrics.density
            val y=raw.height/2
            fun compare(at:Int, active:Bitmap, inactive:Bitmap) {
                fun px(dp:Int)=(dp*density).roundToInt()
                val middle=px(at+30)
                assertTrue("Clouded selection centre",distance(raw.getPixel(middle,y),active.getPixel(middle,y))<=9)
                val edge=px(at+1)..px(at+11)
                assertTrue("Missing selection displacement",edge.any { x ->
                    distance(raw.getPixel(x,y),active.getPixel(x,y))>180
                })
                assertTrue("Stale selection edge",edge.all { x ->
                    distance(raw.getPixel(x,y),inactive.getPixel(x,y))<=9
                })
            }
            compare(24,left,right)
            compare(96,right,left)
        } finally {
            compose.runOnUiThread { AksaraThemeState.set(previous) }
        }
    }

    @Test fun intrinsicSizedProductionSurfaceKeepsGeometryAndOpticalMaterial() {
        if(Build.VERSION.SDK_INT<33) return
        val previousTheme=AksaraThemeState.theme
        try {
            compose.runOnUiThread { AksaraThemeState.set("default") }
            compose.setContent { Fixture() }
            val fixed=capture(Path.PRODUCTION)
            val intrinsic=capture(Path.PRODUCTION_INTRINSIC)
            keep(intrinsic,"production-intrinsic")
            compose.onNodeWithTag("production-surface").assertWidthIsEqualTo(164.dp).assertHeightIsEqualTo(104.dp)
            // The exact same content is measured through the real intrinsic path;
            // no decorative pixels should be added to the layout or optical source.
            for(y in 0 until fixed.height) for(x in 0 until fixed.width) {
                assertTrue("Intrinsic rendering changed pixel ($x,$y)",distance(fixed.getPixel(x,y),intrinsic.getPixel(x,y))<=9)
            }
        } finally {
            compose.runOnUiThread { AksaraThemeState.set(previousTheme) }
        }
    }

    /** Exercise the actual shared native Drawable and integrated Compose adapter,
     * not just the underlying kernel. Source is the wallpaper of this Activity. */
    @Composable private fun NativeWindowFixture() {
        val density=LocalDensity.current.density
        Box(Modifier.size(180.dp,120.dp).testTag("window-optical-gate")) {
            AndroidView(factory={ View(it).apply { background=WallpaperPicture() } },
                modifier=Modifier.matchParentSize())
            val material=Modifier.offset(windowOffset.dp,8.dp).size(164.dp,104.dp)
            when(windowPath) {
                WindowPath.RAW -> Unit
                WindowPath.VIEW -> AndroidView(factory={ View(it).apply {
                    background=GlassSurface(22*density, density=density)
                } },modifier=material)
                WindowPath.COMPOSE -> Box(material.aksaraGlass(22.dp,Color.Transparent))
            }
            Box(Modifier.align(Alignment.Center).size(16.dp).background(Color(0xff19db72)))
        }
    }

    private fun windowCapture(which:WindowPath):Bitmap {
        compose.runOnIdle { windowPath=which }
        compose.waitForIdle()
        Thread.sleep(250)
        return compose.onNodeWithTag("window-optical-gate").captureToImage().asAndroidBitmap()
    }

    @Test fun realWindowDrawableAndIntegratedComposeShareTheDisplayedPicture() {
        if(Build.VERSION.SDK_INT<33) return
        val oldLook=AksaraLook.current
        val oldFixed=AksaraLook.fixed
        try {
            compose.setContent { NativeWindowFixture() }
            compose.waitForIdle()
            val density=compose.activity.resources.displayMetrics.density
            val window=compose.activity.window.decorView
            val w=window.width
            val h=window.height
            assertTrue("Actual window dimensions needed",w>0&&h>0)
            val stripe=(6*density).roundToInt().coerceAtLeast(2)
            fun picture(variant:Int)=Bitmap.createBitmap(IntArray(w*h){i ->
                if((i%w/stripe+i/w/(stripe*3)+variant)%2==0)0xffe8e8e8.toInt() else 0xff202020.toInt()
            },w,h,Bitmap.Config.ARGB_8888)
            fun install(bitmap:Bitmap,key:String) {
                compose.runOnUiThread {
                    AksaraLook.fixed=false
                    AksaraLook.start { AksaraLook(AksaraLook.Theme.GLASS,key,0){bitmap} }
                    AksaraWallpaper.attach(compose.activity)
                }
                compose.waitUntil(10000) { AksaraWallpaper.clear===bitmap }
                compose.waitForIdle()
            }
            install(picture(0),"optical-window-0")
            val raw=windowCapture(WindowPath.RAW)
            val view=windowCapture(WindowPath.VIEW)
            val integrated=windowCapture(WindowPath.COMPOSE)
            keep(raw,"window-raw");keep(view,"window-view");keep(integrated,"window-compose")
            val y=raw.height/2
            val from=(9*density).roundToInt()
            val to=(27*density).roundToInt()
            for((name,image) in listOf("View" to view,"integrated Compose" to integrated)) {
                val displaced=(from..to).count { x ->
                    android.graphics.Color.red(raw.getPixel(x,y))>180 &&
                        android.graphics.Color.red(image.getPixel(x,y))<90
                }
                assertTrue("$name: actual window edge did not refract ($displaced)",displaced>=2)
                assertTrue("$name: foreground changed",distance(raw.getPixel(raw.width/2,y),image.getPixel(raw.width/2,y))<=3)
                for(x in raw.width/2+(14*density).roundToInt()..raw.width/2+(25*density).roundToInt())
                    assertTrue("$name: displayed window coordinates differ at $x",distance(raw.getPixel(x,y),image.getPixel(x,y))<=9)
            }
            val agreement=(from..to).count { x -> distance(view.getPixel(x,y),integrated.getPixel(x,y))<=24 }
            assertTrue("Native View and integrated Compose disagree: $agreement",agreement>=(to-from+1)*.70)
            // Move a visible native surface without replacing its wallpaper.
            compose.runOnIdle { windowOffset=12 }
            val moved=windowCapture(WindowPath.VIEW)
            keep(moved,"window-view-moved")
            for(x in 0..(10*density).roundToInt())
                assertTrue("Moved glass leaked across its new bounds",distance(raw.getPixel(x,y),moved.getPixel(x,y))<=9)
            install(picture(1),"optical-window-1")
            val replacement=windowCapture(WindowPath.RAW)
            val changed=windowCapture(WindowPath.VIEW)
            keep(replacement,"window-raw-replaced");keep(changed,"window-view-replaced")
            val x=raw.width/2+(20*density).roundToInt()
            assertTrue("Window source replacement did not change",distance(raw.getPixel(x,y),replacement.getPixel(x,y))>100)
            assertTrue("Native surface reused stale picture",distance(replacement.getPixel(x,y),changed.getPixel(x,y))<=9)
            // Canvas without hardware acceleration must draw a real compatibility
            // fallback and must not attempt to bind the runtime shader.
            val software=Bitmap.createBitmap(180,120,Bitmap.Config.ARGB_8888)
            compose.runOnIdle {
                val drawable=GlassSurface(22*density,density=density).apply {
                    callback=window
                    setBounds(8,8,172,112)
                }
                drawable.draw(android.graphics.Canvas(software))
            }
            keep(software,"window-software-fallback")
            assertTrue("Software fallback did not render",android.graphics.Color.alpha(software.getPixel(90,60))==255)
        } finally {
            compose.runOnUiThread {
                AksaraLook.fixed=oldFixed
                AksaraLook.start { oldLook }
                AksaraWallpaper.attach(compose.activity)
            }
        }
    }

    @Test fun standaloneSearchCapHasOneReflectedShoulderNotTwinBands() {
        if(Build.VERSION.SDK_INT<33) return
        val theme=AksaraThemeState.theme
        try {
            compose.runOnUiThread { AksaraThemeState.set("default");variant=2 }
            compose.setContent { Fixture() }
            val raw=capture(Path.RAW)
            val search=capture(Path.SEARCH)
            keep(search,"hotfix-single-search-shoulder")
            val density=compose.activity.resources.displayMetrics.density
            // Same un-nested Search capsule and bottom-left arc in physical report.
            // The previous hotfix produced two strong radial maxima (41/47)
            // with an intervening valley of 17 on this exact API35 fixture.
            val samples=(22 downTo 11).map { r ->
                val x=((31-r*.5f)*density).roundToInt()
                val y=((60+r*.8660254f)*density).roundToInt()
                distance(raw.getPixel(x,y),search.getPixel(x,y))
            }
            File(evidenceDir(),"hotfix-single-shoulder.json").writeText(JSONObject().put("samples",JSONArray(samples)).toString(2))
            // A uniform scene cannot reveal refraction by itself: the straight
            // shoulder also needs directional reflection, rather than isolated caps.
            val straight=(1..15).map { d ->
                val x=(90*density).roundToInt();val y=((83-d)*density).roundToInt()
                distance(raw.getPixel(x,y),search.getPixel(x,y))
            }
            File(evidenceDir(),"hotfix-body-profile.json").writeText(JSONObject().put("straight",JSONArray(straight)).toString(2))
            assertTrue("No optical body along the straight side: $straight",straight.count{it>=15}>=4)
            assertTrue("The glass must still have a visible highlight: $samples",samples.max()>=25)
            for(i in samples.indices) for(j in i+1 until samples.size) for(k in j+1 until samples.size) {
                val peak=minOf(samples[i],samples[k])
                assertTrue("Two separated reflection bands: $samples",peak<20 || peak-samples[j]<12)
            }
        } finally { compose.runOnUiThread { AksaraThemeState.set(theme) } }
    }

    @Test fun modalSamplesTheActualVisibleFocusAndNestedSelectionReplacesParentOptics() {
        if(Build.VERSION.SDK_INT<33) return
        val theme=AksaraThemeState.theme
        try {
            compose.runOnUiThread { AksaraThemeState.set("default") }
            compose.setContent { Fixture() }
            val raw=capture(Path.RAW)
            val focus=capture(Path.FOCUSED_BASE)
            val glass=capture(Path.FOCUSED_SURFACE)
            keep(focus,"hotfix-visible-focus");keep(glass,"hotfix-glass-on-focus")
            val density=compose.activity.resources.displayMetrics.density
            fun px(dp:Int)=(dp*density).roundToInt()
            val y=px(60)
            // Interior of the lens must NOT reveal the original sharp checkerboard.
            val region=px(112)..px(140)
            assertTrue("Fixture focus must actually affect wallpaper",region.any{distance(raw.getPixel(it,y),focus.getPixel(it,y))>60})
            for(x in region) assertTrue("Lens sampled a different/clear scene at $x",distance(focus.getPixel(x,y),glass.getPixel(x,y))<=12)
            val nested=capture(Path.NESTED_OWNER)
            val own=capture(Path.STANDALONE_OWNER)
            keep(nested,"hotfix-nested-owner");keep(own,"hotfix-standalone-owner")
            // Inside the child (including its upper bevel), a nested lens
            // must render the same original input, not the parent's reflection.
            for(x in px(40)..px(48)) for(yy in px(15)..px(23))
                assertTrue("Nested lens compounded the parent's optics at $x,$yy",
                    distance(nested.getPixel(x,yy),own.getPixel(x,yy))<=12)
        } finally { compose.runOnUiThread { AksaraThemeState.set(theme) } }
    }

    @Test fun clippedHazeSourceUsesDecorationCoordinatesNotCroppedLayerOrigin() {
        if(Build.VERSION.SDK_INT<33) return
        compose.runOnIdle { variant=0 }
        compose.setContent { Fixture() }
        val raw=capture(Path.RAW)
        val copied=capture(Path.OFFSCREEN_SOURCE)
        keep(raw,"hotfix-offscreen-source-raw");keep(copied,"hotfix-offscreen-source-copy")
        val density=compose.activity.resources.displayMetrics.density
        fun px(dp:Int)=(dp*density).roundToInt()
        val errors=(px(12)..px(138)).flatMap{x->(px(20)..px(100) step 3).map{y->
            distance(raw.getPixel(x,y),copied.getPixel(x,y))
        }}
        File(evidenceDir(),"hotfix-source-coordinates.json").writeText(JSONObject()
            .put("samples",errors.size).put("maxError",errors.max()).put("mismatched",errors.count{it>9}).toString(2))
        assertTrue("Clipped Haze shifted its selected scene: ${errors.count{it>9}} / ${errors.size}, peak=${errors.max()}",errors.max()<=9)
    }

    @Test fun fullHeightOffscreenShellKeepsFocusContinuousAcrossItsVisibleEdgeAndCards() {
        if(Build.VERSION.SDK_INT<33) return
        val theme=AksaraThemeState.theme
        try {
            compose.runOnUiThread { AksaraThemeState.set("default");variant=0 }
            compose.setContent { Fixture() }
            val focus=capture(Path.FOCUSED_BASE)
            val panel=capture(Path.FOCUSED_PANEL)
            val cards=capture(Path.FOCUSED_PANEL_CARD)
            keep(focus,"hotfix-panel-focus");keep(panel,"hotfix-panel-shell");keep(cards,"hotfix-panel-card")
            val density=compose.activity.resources.displayMetrics.density
            fun px(dp:Int)=(dp*density).roundToInt()
            // The source's recorded focus must join at the precise visible
            // right edge, including rows crossing strong checkerboard contrast.
            val shell=(px(26)..px(94)).map { y -> distance(focus.getPixel(px(144)-1,y),panel.getPixel(px(144)-1,y)) }
            val child=(px(50)..px(70)).map { y -> distance(panel.getPixel(px(132)-1,y),cards.getPixel(px(132)-1,y)) }
            File(evidenceDir(),"hotfix-panel-boundaries.json").writeText(JSONObject().put("shell",JSONArray(shell)).put("card",JSONArray(child)).toString(2))
            assertTrue("Offscreen shell cuts its visible focus: $shell",shell.max()<=24)
            assertTrue("Nested card cuts its enclosing shell: $child",child.max()<=24)
        } finally { compose.runOnUiThread { AksaraThemeState.set(theme) } }
    }

    /** Actual Android Haze/RenderEffect with a coordinate ramp. The shipped
     * shader should reproduce the abrupt cut; the candidate must maintain
     * measurable refraction but join the depicted scene at the boundary. */
    @Test fun actual32BoundaryJumpIsRemovedWithoutFlatteningTheLens() {
        if(Build.VERSION.SDK_INT<33) return
        compose.runOnIdle { variant=3 }
        compose.setContent { Fixture() }
        val raw=capture(Path.RAW)
        val previous=capture(Path.PREVIOUS_32)
        val candidate=capture(Path.CANDIDATE)
        keep(raw,"hotfix-boundary-raw");keep(previous,"hotfix-boundary-32");keep(candidate,"hotfix-boundary-candidate")
        val density=compose.activity.resources.displayMetrics.density
        val y=raw.height/2
        val x=(8*density).roundToInt()
        val oldJump=distance(raw.getPixel(x,y),previous.getPixel(x,y))
        val newJump=distance(raw.getPixel(x,y),candidate.getPixel(x,y))
        val shoulder=(x+1..(22*density).roundToInt()).maxOf { distance(raw.getPixel(it,y),candidate.getPixel(it,y)) }
        File(evidenceDir(),"hotfix-boundary.json").writeText(JSONObject()
            .put("x",x).put("y",y).put("density",density.toDouble())
            .put("oldJump",oldJump).put("newJump",newJump).put("shoulder",shoulder).toString(2))
        assertTrue("3.2 must reproduce the abrupt edge on the ramp: $oldJump",oldJump>=60)
        assertTrue("Boundary must approach raw scene: old=$oldJump new=$newJump",newJump<=24 && newJump*2<oldJump)
        assertTrue("Candidate must still refract at the inner shoulder: $shoulder",shoulder>=30)
    }

    private fun repeatedFrames(which:Path): List<Long> {
        val window=compose.activity.window
        val frames=Collections.synchronizedList(mutableListOf<Long>())
        val worker=HandlerThread("liquid-glass-gate-metrics").apply { start() }
        val listener=Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val total=metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if(total>0) frames.add(total)
        }
        compose.runOnIdle { path=which;tick=0 }
        repeat(8) { compose.runOnUiThread { tick++ };Thread.sleep(32) }
        compose.runOnIdle { window.addOnFrameMetricsAvailableListener(listener,Handler(worker.looper)) }
        try {
            repeat(60) { compose.runOnUiThread { tick++ };Thread.sleep(32) }
            compose.waitForIdle()
        } finally {
            compose.runOnIdle { window.removeOnFrameMetricsAvailableListener(listener) }
            worker.quitSafely()
            worker.join()
        }
        val result=frames.toList()
        check(result.size>=20) { "Insufficient actual measured frames for $which: ${result.size}" }
        return result
    }

    @Test fun repeated32PerformanceComparison() {
        if(Build.VERSION.SDK_INT<33) return
        compose.setContent { Fixture() }
        fun p95(xs:List<Long>)=xs.sorted()[(ceil(xs.size*.95).toInt()-1).coerceIn(0,xs.lastIndex)]
        val baseline=List(3){repeatedFrames(Path.PREVIOUS_32)}
        val bp=baseline.map(::p95).sorted()
        val threshold=bp.last()+maxOf(bp.last()-bp.first(),bp[1]/20)
        val report=JSONObject().put("baselineCommit","c2c18fec3e626a9753e424435903b476aba5419b")
            .put("method","Same Android debug fixture, exact frozen 3.2 renderer; not physical GPU")
            .put("baselineFramesNs",JSONArray(baseline.map{JSONArray(it)}))
            .put("baselineP95Ns",JSONArray(bp)).put("thresholdP95Ns",threshold)
        val file=File(evidenceDir(),"hotfix-frame-comparison-32.json")
        file.writeText(report.toString(2))
        val candidate=List(3){repeatedFrames(Path.CANDIDATE)}
        val cp=candidate.map(::p95).sorted()
        report.put("candidateFramesNs",JSONArray(candidate.map{JSONArray(it)}))
            .put("candidateP95Ns",JSONArray(cp)).put("candidateWithinFixtureTolerance",cp[1]<=threshold)
        file.writeText(report.toString(2))
        println("AKSARA_GLASS_HOTFIX_GATE="+report)
    }

    @Test fun establishRepeatedBaselineBeforeCandidateMeasurement() {
        if(Build.VERSION.SDK_INT<33) return
        compose.setContent { Fixture() }
        fun p95(xs:List<Long>)=xs.sorted()[(ceil(xs.size*.95).toInt()-1).coerceIn(0,xs.lastIndex)]
        val baseline=List(3){repeatedFrames(Path.BASELINE)}
        val baselineP95=baseline.map(::p95).sorted()
        // Predeclared tolerance: worst observed baseline trial plus its
        // run-to-run spread (minimum 5% of the median for timer noise).
        val tolerance=baselineP95.last()+maxOf(baselineP95.last()-baselineP95.first(),baselineP95[1]/20)
        val report=JSONObject().put("method","Same API35 debug fixture; window FrameMetrics, not physical GPU")
            .put("baselineCommit","99b549daaf9ef74a129bcc0e564cecbe6258be77")
            .put("baselineP95Ns",JSONArray(baselineP95)).put("thresholdP95Ns",tolerance)
            .put("baselineFramesNs",JSONArray(baseline.map{JSONArray(it)}))
            .put("api",Build.VERSION.SDK_INT).put("abi",Build.SUPPORTED_ABIS.joinToString())
        // Persist baseline and threshold before running new material.
        val file=File(evidenceDir(),"frame-comparison.json")
        file.writeText(report.toString(2))
        val candidate=List(3){repeatedFrames(Path.CANDIDATE)}
        val candidateP95=candidate.map(::p95).sorted()
        report.put("candidateP95Ns",JSONArray(candidateP95))
            .put("candidateFramesNs",JSONArray(candidate.map{JSONArray(it)}))
            .put("candidateWithinFixtureTolerance",candidateP95[1]<=tolerance)
        file.writeText(report.toString(2))
        println("AKSARA_GLASS_GATE="+report)
        // Report timing as a separate, reviewable gate; emulator scheduling is
        // not a hardware performance sign-off. Absent/invalid samples fail.
    }
}
