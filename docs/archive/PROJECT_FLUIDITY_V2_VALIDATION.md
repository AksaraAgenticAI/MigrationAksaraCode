# Project Fluidity V2 · validation
Scope: LOCK 01–10. No changes to Ubuntu Native ELF Loader, agent routing, credential policy, or literary source. The Ocean photograph is copied byte-for-byte; legacy art remains for literary routes. Font size arguments are preserved. Optical shader is an approximation using filtered backdrop pixels, not Apple's proprietary renderer; Android 12 and IME use cheaper glass.

## Hermes audit
Device evidence from build 125: OpenCode reported Python 3.14.4; Hermes reported Python 3.14.9; both reported exit 0 and the same workspace. Hermes greeting took 92 s, OpenCode greeting 25 s. This does not establish a bottleneck or which interpreter actually ran: wrappers, PATH, UV/venv and agent execution environment may differ. Source: aksara-agents exports HOME/.local/bin before existing PATH; Hermes bridge starts via python3 and managed dependency setup uses UV, while OpenCode uses standalone CLI or its native bridge. The free router has per-route cooldown, request timeouts (40 s, AI Horde 75 s) and stream deadline (150 s); none proves a particular run hit a timeout. No provider or Python upgrade, fallback change, forced timeout or routing change is justified from screenshots alone.

Read-only test in each Main Session, OpenCode and Hermes:
```sh
command -v python3
readlink -f "$(command -v python3)"
python3 -c 'import sys; print(sys.version); print(sys.executable); print(sys.prefix); print(sys.base_prefix)'
```
Record actual tool output, not model paraphrase. Compare five warm/cold greeting runs per agent; record total duration, route/model and tool evidence; do not report a latency stage unless instrumented. Settings now displays last operation duration and reported Python version only when evidence contains it.

## Device acceptance
- Main Chat and Cortex: IME open/close, fast typing, cursor/edit/paste, scroll while streaming, switch tabs with live PTY, stop/retry.
- Test 60/90/120 Hz as supported. Android 15+ receives a high frame-rate hint only during active chat/pager/IME work; system may ignore it. Android 12–14 uses native pacing. Check power saving, thermals, actual display refresh, no forced mode changes.
- Predictive back: cancel then complete on modal, Settings, Cortex. Android 14+ gesture support depends on system configuration; older/back button uses ordinary navigation. Verify literary routes retain previous visuals/behavior.
- Compare against build 125 using debug opt-in `aksara_perf_trace` and existing JankStats/benchmark; capture frame counts, jank ratio, max UI duration, typing latency and IME timing under same conditions. Do not claim FPS improvement before measuring.
- Glass: compare original photograph with actual device screenshots across bright lower and blue upper areas; check lens displacement at rounded corners, text contrast, press feedback, no GPU regressions. Verify Inter optical sizing, font scale and same SP sizes; JetBrains Mono for code and terminal.
- Check both agents still execute real commands, retain logs/settings/evidence, preserve provider attribution and workspace/session. Verify old literary screenshot parity.
- Host source tests are not an APK build or device validation. Merge only after CI and required device acceptance.

Material contrast is applied to the UI surfaces, not the image: deeper navy content panels protect readability of text, while compact lenses reduce glare using sampled pixel luminance. Contrast remains a device acceptance gate; no claim of WCAG compliance before screenshot measurement.
