# Aksara AI Beta

Native Android application for the Aksara AI ecosystem. The Android project lives in `android-native/`; the standalone gateway runtime and its tests live in `gateway/`.

## Android build

Requirements: JDK 17, Android SDK 35, and Android 12 (API 31) or newer for installation.

```bash
cd android-native
./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest \
  :engine:runtime:testDebugUnitTest \
  :engine:voice:testDebugUnitTest \
  :engine:avatar:testDebugUnitTest \
  :engine:chess:test
```

See [Android build and device testing](docs/android-rebuild/TESTING.md) for installation and acceptance steps.

## CI and build ownership

- **Android Source Checks** validates source contracts, gateway regression, workflow syntax, and pull-request Android compilation/JVM tests.
- **Cortex APK QA** follows **Workstation → Cortex**: build the ARM64 Workstation payload, integrate it into the Android app, verify APK contents/signature, and publish a run-bound QA artifact.
- **Kali Linux** remains an in-app runtime. Its payload workflow is manual maintenance only and does not own the main APK pipeline.
- **Dedicated Gateway** workflows are migration/preflight utilities. Production-facing acceptance probes are serialized to avoid overlapping provider requests.

The current architecture, licensing, provenance and CI foundation review is documented in [P0 Foundation Audit](docs/P0-FOUNDATION-AUDIT.md). Distribution notices and upstream terms are tracked in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The earlier [CI Pipeline Audit](docs/CI-PIPELINE-AUDIT.md) records its historical baseline.

## Release status

Cortex artifacts are QA builds, not a claim of production or Google Play readiness. Physical-device acceptance, persistent signing configuration, and distribution/license review remain separate release requirements. See [Cortex Workstation delivery notes](docs/android-rebuild/cortex-full-workstation.md).
