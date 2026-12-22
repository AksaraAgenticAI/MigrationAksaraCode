# Release signing

The public application is **Aksara**, `io.renaissance`. Android accepts an update only when it carries the same application ID, the same signing certificate and a higher version code. Losing the key means no installed copy can ever be updated again.

| Item | Value |
|---|---|
| Application ID | `io.renaissance` |
| Key alias | `renaissance` |
| Keystore | PKCS12, RSA 4096, SHA256withRSA, 36,500 days |
| Schemes | APK Signature Scheme v2 and v3 (minimum Android 12) |
| Version code | `10000 + run number x 100 + attempt` of `aksara-cortex-preview.yml` |

## How a release is made

1. `cortex` builds a non-debuggable, **unsigned** release APK and runs the unit tests. It never sees a signing secret.
2. `release-apk` runs only on `main`. Its first step stops the release, listing the missing names, if any secret or the certificate variable is absent.
3. `android-native/ci/sign_release_apk.py` signs in a private temporary directory that is removed on success, failure and cancellation. Passwords reach `apksigner` through its environment, never as arguments.
4. The finished file is checked again: one signer, the expected certificate, not the Android debug certificate, v2/v3 present, `io.renaissance`, label `Aksara`, the expected version code, not debuggable, and contents identical to the unsigned build.
5. Only then is a GitHub release created. There is no fallback to a debug or differently signed APK.

Pull requests build, check and package the same unsigned release, and exercise the signer with throwaway keys.

Do not rename or recreate `aksara-cortex-preview.yml`. GitHub counts run numbers per workflow file, so a new file would restart the version code and Android would refuse the update.

## Checking the update path

`android-native/ci/validate_upgrade.py` installs one build over another on an emulator, using keys it creates and discards. It expects an update signed by another key to be rejected, the next version to be accepted as the same installation with its data intact, and an older version to be rejected. An emulator result does not replace step 7 of the owner checklist, which uses the real key on a real phone.

## Package size

530 MB is a target, not a limit. Everything below stays in the package so that it works without a download.

| ARM64 release | File | Inside the file |
|---|---|---|
| Before (last debug package) | 588.9 MB | debuggable, DEX 70.3 MB |
| Release, not minified (what CI builds) | 561.9 MB | DEX 53.1 MB |
| Release, minified (`-PaksaraMinify=true`) | 520.9 MB | DEX 12.4 MB, resources 4.9 MB |

| Compressed content | MB |
|---|---|
| E5 embedding model | 221.0 |
| Camera restoration models | 101.2 |
| Native ARM64 libraries | 57.8 |
| Speech models | 35.9 |
| Camera accelerator model | 31.0 |
| Offline Malay translation model | 30.6 |
| Cortex workstation payload | 20.7 |
| DEX, resources, fonts, OCR and the rest | about 22 |

The minified build stays opt-in until it has been used on an ARM64 phone. `ci/check_jni_classes.py` compares the two packages and lists classes that native code names but minification removed; run it before turning minification on.

## Owner checklist

Do this on your own computer. Nobody else needs the keystore, its Base64 text or its passwords, and they must never be pasted into a chat, an issue or a commit.

1. Decide on the final key first; see the next section.
2. Keep two offline copies of the keystore and its passwords in separate places. Open one of the copies to prove that it works.
3. Read the certificate fingerprint: `keytool -list -v -keystore renaissance.keystore -storetype PKCS12 -alias renaissance`, line `SHA256:`.
4. In GitHub, open Settings, Secrets and variables, Actions, and add these **secrets**:
   - `CORTEX_KEYSTORE_B64`: the output of `base64 -w0 renaissance.keystore`
   - `CORTEX_KEYSTORE_PASSWORD`
   - `CORTEX_KEY_ALIAS`: `renaissance`
   - `CORTEX_KEY_PASSWORD`: for PKCS12 this is normally the same as the keystore password
5. On the Variables tab add `CORTEX_CERT_SHA256` with the fingerprint from step 3. Colons are accepted. Leave `AKSARA_GITHUB_MCP_CLIENT_ID` as it is.
6. Register the new identity with Google: the Android OAuth client behind `AKSARA_GOOGLE_MCP_ANDROID_CLIENT_ID` is bound to a package name and a certificate SHA-1, so it needs `io.renaissance` and this certificate. Until then Google sign-in fails in the released app. The GitHub callback keeps its address and needs no change.
7. After the first release, compare the fingerprint in its `APK-SIGNATURE.txt` with step 3, install it on the phone, and keep it installed so that the next release proves the update path.

Existing experimental installations have other application IDs and certificates. They stay on the phone as separate applications and can be removed by hand.

## Before choosing the final key

The current candidate was generated inside a **debuggable** build of the application. Android lets a computer with authorised USB debugging read the private files and memory of a debuggable application, so the key and its password were less protected while they existed there, and copies may remain in that workspace, its terminal history or a backup. There is no evidence that anyone read them.

**Recommendation:** generate a new key of the same specification with `keytool`, on a trusted computer, before the first public release, and delete the candidate. No public installation of `io.renaissance` exists yet, so replacing the key costs nothing today. After the first release it would strand every installed copy that Android cannot move with key rotation. If you keep the candidate, treat it as acceptable only when USB debugging was never authorised for another computer, and remove every copy from the workspace.

The choice is the owner's. The pipeline works the same with either key.
