#!/usr/bin/env python3
"""Fast CI invariants, not a replacement for physical-device benchmarks."""
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
def read(path):
    return (root / path).read_text(encoding="utf-8")
def check(name, ok):
    if not ok:
        raise SystemExit(f"FAIL performance contract: {name}")
    print(f"PASS {name}")

style = read("app/src/main/res/values/styles.xml")
activity = read("app/src/main/java/my/aksara/nativeapp/MainActivity.kt")
chat = read("app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt")
today = read("app/src/main/java/my/aksara/nativeapp/feature/today/TodayScreen.kt")
gradle = read("app/build.gradle.kts")
# The owner asked for a welcome after the splash (2026-12-26). It lies over a Chat that is already composed: nothing may hold
# the first frame, it is short, it ends at the first touch and it takes no touch away from Chat.
welcome = read("app/src/main/java/my/aksara/nativeapp/feature/splash/LaunchWelcome.kt")
def limit(text, name): return int(re.search(rf"{name}=([\d_]+)", text)[1].replace("_", ""))
check("no extra startup delay", "setKeepOnScreenCondition" not in activity and "AksaraApp(" not in welcome
    and limit(activity, "SPLASH_WAIT_MS") <= 600 and limit(welcome, "HOLD_MS") <= 1500 and limit(welcome, "LEAVE_MS") <= 320)
check("the welcome gives way to the first touch", "awaitPointerEvent(PointerEventPass.Initial);end()" in welcome and ".consume()" not in welcome)
check("branded OS splash icon", "@drawable/aksara_launch_dark" in style and "@drawable/aksara_launch_light" in style and "@drawable/aksara_launch_empty" not in style)
check("IME on content not wallpaper", "Modifier.fillMaxSize().imePadding().safeDrawingPadding()" in chat)
check("stable chat content type", "contentType={it.role}" in chat)
check("spring animations retained", "aksaraBouncyClick" in read("app/src/main/java/my/aksara/nativeapp/feature/chat/ReactiveControls.kt") and "aksaraBouncyClick" in today and (root / "app/src/main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt").exists())
check("Liquid Glass intact", "AksaraGlassSurface" in chat and "AksaraGlassSurface" in today)
check("voice preserved", (root / "app/src/main/java/my/aksara/nativeapp/feature/voice/VoiceScreen.kt").exists())
check("Studio preserved", (root / "app/src/main/java/my/aksara/nativeapp/feature/studio/StudioWorkspace.kt").exists())
check("on-device benchmarks opt-in", "aksaraPerformanceBenchmarks" in read("settings.gradle.kts"))
check("R8 benchmark build", 'create("benchmark")' in gradle and "isShrinkResources" in gradle)
check("ART profile installer", "androidx.profileinstaller:profileinstaller" in gradle)
design = read("app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt")
appearance = read("app/src/main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt")
provider = read("app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderHealthContent.kt")
composer = read("app/src/main/java/my/aksara/nativeapp/feature/chat/AdaptiveComposerLayout.kt")
listen = read("app/src/main/java/my/aksara/nativeapp/feature/chat/MessageListenEngine.kt")
check("one root wallpaper outside destination state", chat.index('ChatWallpaper(Modifier.fillMaxSize().hazeSource(workspaceBackdrop)') < chat.index('workspaceState.SaveableStateProvider(page)'))
# The static-only owner uses the `imported` selection flag; positively check
# that unselected artwork exits before decoding the full imported photo.
preview = appearance.split("val cached by produceState(AksaraWallpaperPhoto()", 1)[-1].split("// A first import", 1)[0]
check("bounded custom bitmap only when selected", 'val imported=wallpaper=="custom"' in appearance
    and 'if(!imported){value=AksaraWallpaperPhoto(revision=revision);return@produceState}' in preview
    and preview.index('return@produceState') < preview.index('BitmapFactory.decodeFile')
    and 'maxOf(bounds.outWidth,bounds.outHeight)/sample>2400' in preview
    and 'inSampleSize=sample' in preview and 'videoPoster' not in preview)
# V3 moves the shader layer into a source-only adapter. Prove that only the
# admitted runtime renderer owns that layer, and the old blur remains the actual fallback.
adapter = read("app/src/main/java/my/aksara/nativeapp/core/design/LiquidGlassBackdrop.kt")
sampling = design.split("else if(samplesBackdrop) {", 1)[-1].split("// Always draw the shared material", 1)[0]
active, sep, fallback = sampling.partition("} else {")
check("no optical render-effect layer in fallback",
    "val wantsShader = samplesBackdrop && !windowGlass && AksaraThemeState.isDefault && LocalWorkspaceOpticsReady.current && android.os.Build.VERSION.SDK_INT >= 33" in design
    and "val lens = if(wantsShader) lensCache?.value else null" in design
    and bool(sep) and "if(lens != null)" in active and active.count(".liquidGlassBackdrop(") == 1
    and ".hazeBlur(" not in active and ".graphicsLayer {" in adapter and "renderEffect = lens.effect(" in adapter
    and "Box(Modifier.matchParentSize().hazeBlur(HazeInput.Sources(haze),effectStyle,HazePerformanceMode.Quality))" in fallback
    and not any(token in fallback for token in ("liquidGlassBackdrop(", "graphicsLayer", "renderEffect", "lens.effect(")))
overview = read("app/src/main/java/my/aksara/nativeapp/feature/chat/AdaptiveMenuContent.kt")
check("AI Models never polls the agent filesystem", all(word not in provider + overview for word in ("rememberAgentHealth", "CortexAgentRuntime", "kotlinx.coroutines.delay(5000)")))
check("bounded composer layout probe", "AnnotatedString(draft.take(4096))" in composer and "currentDraft.value" in composer)
check("Listen cleanup and bounded initialization", "withTimeout(15_000L)" in listen and "abandonAudioFocusRequest" in listen and "it.shutdown()" in listen)
print("AKSARA preservation contracts: all passed.")
