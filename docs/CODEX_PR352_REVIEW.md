# Codex independent review — PR #352

Reviewed range: `5cdd3401ec6993c3894630f718f80d020f1857d9` → Muse handover `dea17811995d239ef4c324505c266921b4bf86fa`. 75 commits inspected at individual commit level (file inventory and available patches), with targeted security, test and UI tracing. Binary/oversized patches are not treated as line-reviewed. This is not an attestation that every changed line or production path is safe.

## Findings and verification

- **P1, SEC-01 open:** all four remote workflow files are byte-identical to the base. The current SBOM job has `contents: write`, persists checkout credentials and executes Gradle/Python from the PR. Passing SBOM does not close this exposure. The handover's proposed read-only build/write-only artifact job is directionally correct; before owner applies it, keep bundle comparison for fork/push runs (currently moved into the same-repository PR-only job), reject symlinked *destination and parent* paths as well as downloaded files, ensure the generation SHA matches the write checkout, and prevent untrusted git filters/hooks/config from executing with a write token. No workflow permission was escalated or bypassed.
- **P2, SEC-04 open:** source-check and native-engine workflow patches introduce explicit pinned prepare, but remote Gradle still prepares at configuration time by default. Validate explicit prepare on cold cache, release, engine matrix and SBOM; default inversion remains unimplemented.
- **P2, SEC-06 residual:** voice evaluation's proposed wheel-only/no-cache flags reduce build exposure but do not pin transitive hashes or fully verify package provenance. Remote has original pip command. Native-engine workflow proposed explicit prepare must not accidentally prepare unrelated upstreams; pin/patch checks and cold-cache validation needed.
- **P2, SEC-07:** benchmark auth condition was changed from unconditional installation to conditional when auth mode is not off; production auth must be enforced. Fixture authentication is not evidence of production enrollment or deployment.
- **Test integrity:** 56 distinct one-path removals (commits 3–58); 56/56 verified as removed in final compare. Includes retired Video/Office/Learning/World tests and fixtures. The two Stage 4/5 source files contain 24 assertion-bearing lines total, all 24 present verbatim in additions of commit 72, before deleting the standalone files. Commit 66/67 security suite migration preserved 16/16 assertion-bearing lines. Counts are assertion lines, not executed test counts. Stage 4 appearance tests legitimately change policy from swatches to automatic ink; restore independent contrast threshold in the dark-theme test without restoring retired swatches. New Global Settings owner decision explicitly supersedes former Code contextual settings test.
- **CI at `4bd3c886dd4fc26ee40c7cc9330494b62eebf420`:** scope and all three native-engine checks succeeded; resolved-dependency SBOM succeeded after the narrow JitPack correction; source-check failed on stale exact Brain wording, corrected here. Android debug subsequently completed at 4bd3c886: 1,826 tests, 3 failed, 2 skipped (1,821 passed). The three failures are BackupTest.kt lines 71, 92 and 103, caused by the modern fixture still including the now-retired swatch keys. The corrective commit keeps exact modern round-trip/fingerprint assertions, injects retired keys only in a legacy archive, and explicitly verifies all six retired video/swatch keys are excluded while supported theme/sound/content/media remain intact. Android release and new exact-head CI remain unverified. No claim of a verified APK. Brain regenerated with real generator and `--check` passed locally. Full Node suite and Android build require CI (no complete local checkout/SDK).
- **Core/Explore:** keep Persona label (`Persona.md` remains file), Dreaming Memory, Askesis/E5 and Journal; retain fixed unified header, original shared scroll effect and bottom nav; retired workspaces remain removed. Dashboard lock implemented in earlier Codex batch. Global Settings from all four roots and shared Keyboard/System Monitor/About implemented in this batch; actual device behavior remains to verify.
- **Physical gates:** settings from every root returns to origin, keyboard toggle persists across Explore/Code, monitoring reports actual metrics without starting Ubuntu, saved output access, About cards and licences, Core/Explore scroll, Dashboard gestures, actual signed APK, performance measurements. No merge/deploy.

## Individual commit ledger

| # | Commit | Files | Scope |
|---:|---|---:|---|
| 1 | `a41e2cbbd4e1` | 1 | docs: stage 0 baseline and security protocol for modernization programme |
| 2 | `4d32a518c310` | 43 | Aksara Engineering Modernization stages 1-8 implementation snapshot |
| 3 | `d08070b2c2e8` | 1 | Retired workspace: android-native/app/src/androidTest/assets/explore-video-fixture.mp4 |
| 4 | `3d4dacb9222b` | 1 | Retired workspace: android-native/app/src/androidTest/java/my/aksara/nativeapp/feature/explore/ExploreAdvancedDeviceTest.kt |
| 5 | `60edb9731d3f` | 1 | Retired workspace: android-native/app/src/androidTest/java/my/aksara/nativeapp/feature/explore/LearningWorkspaceDeviceTest.kt |
| 6 | `d127a936a144` | 1 | Retired workspace: android-native/app/src/androidTest/java/my/aksara/nativeapp/feature/explore/OfficeFilesDeviceTest.kt |
| 7 | `91592d834baf` | 1 | Retired workspace: android-native/app/src/androidTest/java/my/aksara/nativeapp/feature/explore/OfficeWorkspaceUiTest.kt |
| 8 | `d1d1c5aeadca` | 1 | Retired workspace: android-native/app/src/androidTest/java/my/aksara/nativeapp/feature/explore/VideoExportDeviceTest.kt |
| 9 | `119cf8a99b4c` | 1 | Retired workspace: android-native/app/src/androidTest/java/my/aksara/nativeapp/feature/explore/VideoWorkspaceDeviceTest.kt |
| 10 | `32704ea39c49` | 1 | Retired workspace: android-native/app/src/androidTest/java/my/aksara/nativeapp/feature/explore/WorldWorkspaceDeviceTest.kt |
| 11 | `bdefc9697d39` | 1 | Retired workspace: android-native/app/src/main/assets/licenses/EXPLORE-PORTS.txt |
| 12 | `806af7291467` | 1 | Retired workspace: android-native/app/src/main/assets/world/ne_110m_land.geojson |
| 13 | `bef30e636f51` | 1 | Retired workspace: android-native/app/src/main/assets/world/populated_places.json |
| 14 | `8b424b245764` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ClassroomChatReceipt.kt |
| 15 | `72109f5dd3bb` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/Classroom.kt |
| 16 | `47382bab0826` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/ClipExport.kt |
| 17 | `7ae894b88a18` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/ExploreApps.kt |
| 18 | `fb2695e8b4f4` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/ExploreEngines.kt |
| 19 | `b17818999695` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/ExploreStore.kt |
| 20 | `233f22c22699` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/LearningLibrary.kt |
| 21 | `3f5e90501506` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/LearningLibraryStore.kt |
| 22 | `386c492bb966` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/LearningWorkspace.kt |
| 23 | `5ab0bc300eb7` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/OfficeCalculation.kt |
| 24 | `3b057188243d` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/OfficeEditPlan.kt |
| 25 | `72c0f64bd548` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/OfficeFiles.kt |
| 26 | `de4b285ef9f8` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/OfficeGrid.kt |
| 27 | `bc8893235262` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/OfficeTransfer.kt |
| 28 | `003bd23a0a8a` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/OfficeWorkspace.kt |
| 29 | `b6de4a558f6b` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/OfficeWorkspaceModel.kt |
| 30 | `c72e2d5d9bdd` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/PreciseVideoExport.kt |
| 31 | `a58bec6e4d98` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/VideoEditPlan.kt |
| 32 | `f4a9db59c37e` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/VideoProjects.kt |
| 33 | `884f6df1c1f9` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/VideoTimeline.kt |
| 34 | `cc8bed00eb98` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/VideoWorkspace.kt |
| 35 | `ac5233b59de7` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/WorldLand.kt |
| 36 | `387adee26039` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/WorldNavigation.kt |
| 37 | `f9ac54905b34` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/WorldSnapshot.kt |
| 38 | `a0babbb1e0d8` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/WorldThermal.kt |
| 39 | `fd87f309e625` | 1 | Retired workspace: android-native/app/src/main/java/my/aksara/nativeapp/feature/explore/WorldWorkspace.kt |
| 40 | `181297ea5830` | 1 | Retired workspace: android-native/app/src/main/res/drawable/dashboard_learning.xml |
| 41 | `2fa1d0e1e976` | 1 | Retired workspace: android-native/app/src/main/res/drawable/dashboard_office.xml |
| 42 | `2e732452048a` | 1 | Retired workspace: android-native/app/src/main/res/drawable/dashboard_video.xml |
| 43 | `2a2b65508ee8` | 1 | Retired workspace: android-native/app/src/main/res/drawable/dashboard_world.xml |
| 44 | `88d08328989a` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/chat/ClassroomChatReceiptTest.kt |
| 45 | `1bf0ae6ec293` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/ExploreAdvancedTest.kt |
| 46 | `24818191dc0e` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/ExploreEnginesTest.kt |
| 47 | `58cb0a29f4ae` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/LearningLibraryTest.kt |
| 48 | `b0cfc2d165c1` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/OfficeGridTest.kt |
| 49 | `beb51bffae59` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/OfficeWorkspaceTest.kt |
| 50 | `b62d12298bb0` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/VideoTimelineTest.kt |
| 51 | `0ea36bf73cba` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/VideoWorkspaceTest.kt |
| 52 | `f05a9a68877f` | 1 | Retired workspace: android-native/app/src/test/java/my/aksara/nativeapp/feature/explore/WorldNavigationTest.kt |
| 53 | `feb421fb34da` | 1 | Retired workspace: docs/integrations/EXPLORE_MILESTONES.md |
| 54 | `a19888ca6c98` | 1 | Retired workspace: docs/integrations/EXPLORE_PORTS.md |
| 55 | `1c8ae63e0ce4` | 1 | Retired workspace: docs/integrations/LEARNING_PARITY.md |
| 56 | `42feb110dda2` | 1 | Retired workspace: docs/integrations/OFFICE_WORKSPACE_PARITY.md |
| 57 | `dffc046f03ae` | 1 | Retired workspace: docs/integrations/VIDEO_PRODUCTION_PARITY.md |
| 58 | `b0e951d4a347` | 1 | Retired workspace: docs/integrations/WORLD_PRODUCTION_PARITY.md |
| 59 | `e4da0e193413` | 12 | fix(security): close SEC-01 to SEC-07 verified gaps |
| 60 | `7eb01b318800` | 3 | test: align contracts with removed workspaces and programme ledger |
| 61 | `75afdf45dc99` | 1 | test(gateway): authenticate detailed health diagnostics fixture |
| 62 | `ef4919051404` | 9 | fix(brain): remove retired workspaces from overview (revision 61) |
| 63 | `f2736447a05b` | 3 | fix(ui): return to origin and unify Core/Explore/Cortex scroll edge |
| 64 | `bbbab11f85f5` | 4 | docs(forge): route engineering skills and verify retired workspaces absent from APK |
| 65 | `ab463dfbef9f` | 1 | docs: honest Stage 0-9 status, owner decisions and blocked workflow writes |
| 66 | `9e75c260fd46` | 1 | test: schedule security regressions inside existing source-check suite |
| 67 | `a09d37ae4f76` | 1 | test: schedule security regressions inside existing source-check suite |
| 68 | `5772fff62864` | 2 | test(gateway): authenticate detailed health and expect 22 Explore readers |
| 69 | `d39aa9c7dfc0` | 3 | fix: address independent review P2 (benchmark auth-off, mint lock, panel edge geometry) |
| 70 | `47d99f69874a` | 35 | feat: Stage 4-6 owner decisions (appearance, Persona header, Journal refresh) |
| 71 | `e9b160699c9c` | 8 | fix: address Stage 4-6 independent review |
| 72 | `7b726c4b32eb` | 8 | fix(ci): regenerate corrupt NewPipe 0007 patch, remove Stream Theme UI, schedule Stage 4-5 tests |
| 73 | `93c81354fa47` | 1 | test: fold Stage 4-5 tests into scheduled suites |
| 74 | `23cf0477b293` | 1 | test: fold Stage 4-5 tests into scheduled suites |
| 75 | `dea17811995d` | 1 | docs: engineering handover checkpoint for Codex (PR #352) |

Owner must resolve workflow permission through an authorized maintainer, not an integration workaround. Keep PR draft until exact-head CI and required acceptance are known.

## Android artifact guard correction (2027-01-01)

At head `1796c2d9c04d5fba5e7ca25f8bf0db53ecf5a78b`, Android Debug Gradle compilation, unit tests and APK assembly succeeded; debug artifact 18375428460 was uploaded and DEX linkage reported zero failing calls. The retired asset guard failed on six DEX entries without identifying the matched tokens. The resolved SBOM artifact 18375906173 (same head) explicitly resolves `androidx.media3:media3-transformer:1.11.1` from the retained `:mochy:app` module; its overlay declares `implementation(libs.media3.transformer)`. Host app Gradle does not declare that dependency. The tracked tree contains no retired `feature/explore/` source paths. Therefore the library namespace is not evidence of a retired Aksara workspace and must not itself fail the guard. Corrected the guard to reject all retired Aksara descriptors and asset paths as before, report exact matched descriptors, and exercise both retained library + retired workspace rejection plus host dependency scope. Five Python guard tests passed locally. The 534 MB artifact download timed out; exact DEX membership and corrected exact-head APK guard remain to be confirmed by CI. No workflow permissions or runtime dependencies changed.
