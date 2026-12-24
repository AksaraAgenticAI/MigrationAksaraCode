# Aksara Master Refinement Sprint — final acceptance

## Evidence boundary
Source checks are static contracts, not Android compilation or physical-device results.
The release workflow must compile the Cortex APK and execute the JVM suite before publishing.
All on-device acceptance below remains pending until performed. Never use synthetic performance numbers.

## Device acceptance after final release
- Record APK source SHA, APK SHA-256, Android version, refresh rate, battery and thermal condition.
- Import a custom wallpaper. Switch Chat/Linux 100 times (50 round trips), then restart. Verify no default wallpaper flash, stale frame, blank panel or blocked touch.
- Open Dashboard/Settings/Search/Hub/Thinking/Voice and all literary dialogs; compare blur/tint/outline. Check all Linux slots and GitHub/Packages/Doctor/Storage. Confirm no rectangular backing or clipped text.
- Change Customize text and icon colors, restart, check ordinary text/Send and original semantic status/warning/provider colors. Verify selected color readability.
- In Chat, OpenCode and Hermes: type long wrapped text, paste multiline text, delete, exceed height cap, submit/clear and retry. Ubuntu keeps terminal input and long-press interrupt. Verify no duplicate commands.
- Check short and long user/agent bubbles, Markdown, tables, code, media and streaming. Verify four-line welcome and clean Search previews without changing original archive.
- Check Dashboard automatic/manual prayer zones and date rollover; verify actual provider/date, offline cache and refresh errors. Compare GitHub SHA with installed APK SHA, not an unrelated workflow.
- Open Voice with granted microphone permission, revoke permission, retry and end using either control. Check Bluetooth input/output, volume, audio focus and Listen stop/Voice coordination. Check Malay TTS and Aoede endpoint availability. Confirm code blocks are not spoken.
- Check Thinking Mode inline provider controls, Search footer order, kernel display, package counts and read-only literary protection.
- Confirm Ubuntu/OpenCode/Hermes continue active work through workspace navigation and background/foreground; no automatic duplicate execution.
- Capture RAM, CPU and frame pacing before and after the 100 switches. Use adb dumpsys meminfo/gfxinfo, thermalservice, and a GPU/Perfetto trace where available. Record actual values and repeat under equivalent conditions. CPU scope must be labelled correctly; unsupported GPU counters are unavailable, not zero.

## Gate
PASS only with evidence from the applicable test. Record failures with device/build ID and reproduction steps.
No need to install intermediate APKs.
