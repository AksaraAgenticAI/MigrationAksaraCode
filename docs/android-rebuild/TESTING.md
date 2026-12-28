# Build and device testing

Use JDK 17, Android SDK 37.2 (the application targets 35) and the checked-in Gradle 9.9.1 wrapper with its SHA-256 verification.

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

## Source checks

```sh
node --test tests/*.test.cjs
(cd gateway && npm test)
node scripts/global-ui-audit.cjs
node forge/forge.cjs plan <changed-path> ...
```

## On a phone

An emulator or a source check does not replace these. Record the device, the Android version and the package you installed.

- Check Main Chat, streaming, Connection, Terminal, Thinking Mode, attachments and permission screens at 360, 390 and 412 dp, in Light, Dark and wallpaper themes.
- Open the app without the keyboard appearing. Type a multiline message, open and dismiss every overlay, and check resizing and Back.
- Send a message, stop it while it streams, disconnect and restore the network, and check that a partial reply is never marked complete and that Retry works.
- Close, reopen and rotate the app; the conversation must return.
- Refuse the microphone and check that nothing is recorded. Allow it, then test Voice Chat, mute, speaker, interruption and the timer. Leave the app and confirm that recording stops.
- Test supported attachments and files that are too large or unsupported. The error must say what is wrong.
- Attachments → Camera opens the phone's own camera; check that the picture returns to Main Chat as an attachment.
- Start Cortex, run a command, and open OpenCode.
- Measure cold launch, memory and installed size. An emulator number is not a phone number.
