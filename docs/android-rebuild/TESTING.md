# Build and device testing

Use JDK 17, Android SDK 35 and the checked-in Gradle 8.13 wrapper with its SHA-256 verification.

The default build is Cortex. Prepare its pinned runtime once per checkout; this needs an authenticated GitHub CLI.

```sh
bash android-native/ci/prepare_cortex_online.sh
cd android-native
./gradlew testDebugUnitTest :engine:runtime:testDebugUnitTest assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n io.renaissance.dev/my.aksara.nativeapp.MainActivity
```

Android 12/API 31 or newer on ARM64 is required. The development application ID is `io.renaissance.dev`; it installs beside the public `io.renaissance` and never replaces it. A local build cannot download the Cortex workstation: only a published release carries a real download descriptor.

- `-PaksaraEmulatorAbi=true` adds x86_64 so that UI tests run on an emulator. Cortex itself is ARM64 only.
- `-PaksaraEmulatorAbi=true -PaksaraTestBuildType=benchmark :app:connectedBenchmarkAndroidTest` runs `ReflectiveLibrariesTest` against the minified application.
- `AKSARA_VERSION_CODE=1 ./gradlew :app:assembleRelease` packages the unsigned release; add `-PaksaraMinify=true` for the minified one. Signing is described in [Release signing](../RELEASE_SIGNING.md).

Practical acceptance checklist:

- Compare 360/390/412dp welcome, chat, streaming, Connection, Code Engine, Terminal, Portal, Thinking Mode, attachments and voice permission screenshots with the pinned web references. Inspect fonts, wrapping, glass clipping and icon alignment separately from the background score.
- Launch/re-enter without automatically opening the keyboard. Type a multiline message; open and dismiss every overlay; check IME resizing and Back behavior.
- Send real chat, cancel during response, disconnect the network, restore it and check that partial messages are not falsely marked complete. Validate server-side quota errors and retry timing.
- Verify original local journey starters and explicit provider handoff on a newly typed question.
- Close/reopen and rotate; restore the saved conversation. Validate encrypted storage and recovery from an unreadable session without overwriting it.
- Execute JS arithmetic, a timeout loop, SQL SELECT and Android shell `printf`. Verify isolated code cannot read the application's private test file. Do not classify this as a Linux distribution.
- Deny microphone permission; check no audio is sent. Then allow it, validate a real Gemini Live conversation, Aoede, mic mute, speaker mute, volume, interruption and timer. Background the app and confirm microphone shutdown.
- Test supported attachments and actual backend rejection paths. Large file and unsupported format errors must be explicit.
- Measure cold launch, memory PSS, installed footprint and crashes on an emulator and a physical phone. Emulator measurements are not claimed as physical-device measurements.

CI screenshots use labelled fixtures with backend inference intercepted. The actual live-chat smoke response is separately recorded in `test-evidence/`. The visual job intentionally fails if any screen or component is below 98% SSIM, missing, or uses a different viewport. That threshold does not waive manual inspection.

Do not merge the draft PR or claim full completion while the feature audit or visual report contains critical gaps.

## PR #173 regression acceptance

- Run all 28 tracked root Node suites, gateway suites and Android JVM tests through the existing source checks. Review the Forge manifest and reverse test map at the tested merge checkout, not a different PR head.
- Verify message gesture ownership on plain text and Markdown; explicit Select text, copy and link behavior; compare actual reply usage with connection probe usage and check missing metadata stays unknown.
- Verify no-web instructions, provider allowlists and consent boundaries, reduced vs full-context fallback, cancellation before output and after a partial stream. Do not forward private context to a new provider without the appropriate consent.
- Exercise exact Nara model selection and reported model metadata; separately test streaming, function execution and image understanding using the owner's authorized free account. A model name, HTTP 200 or successful image transport is not proof of correct image understanding.
- Check Quick Thinking, Autonomous and Deep Reasoning semantic ink in Light/Dark, message selection and all visible global modal/Island interactions on the phone.
- Review remaining Kotlin candidate gaps by risk; a wildcard-import candidate, source assertion or generated artifact is not a runtime test or line-coverage percentage.
