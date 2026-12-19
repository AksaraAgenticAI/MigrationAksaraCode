# Android microphone callback regression fixture
The fixture compiles the actual Aksara speech controller twice against deterministic
Android, PCM and offline-speech doubles. Run `bash run.sh` from any directory with
`KOTLIN_COMPILER_CP` set to the Kotlin 2.1.21 standalone compiler/runtime JARs
(including kotlinx-coroutines-core-jvm, without android.jar). Pass a different
baseline SHA as argument one if needed. Default baseline is the post-#253 main.
This is the archived Android-only #254 comparison, pinned to the exact historical patch.

This fake OEM simulates a speech-timeout/no-match terminal after a three-second
pause on its microphone-owned path. With descriptor support it emits segments,
does not terminate during quiet, and allows the user to close input. Tests count
real controller calls to `startListening`; they do not generate Android audio
or establish which callbacks the developer's phone emitted. SDK type-check,
JVM fixture, CI, and physical verification are separate evidence levels.
