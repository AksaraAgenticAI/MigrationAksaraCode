# Release signing

The public application is **Aksara**, `io.renaissance`. Android accepts an update only when it carries the same application ID, the same signing certificate and a higher version code. Losing the key means no installed copy can ever be updated again.

| Item | Value |
|---|---|
| Application ID | `io.renaissance` |
| Key alias | `renaissance` |
| Keystore | PKCS12, RSA 4096, SHA256withRSA, 36,500 days |
| Schemes | APK Signature Scheme v2 and v3 (minimum Android 12) |
| Version code | `10000 + run number x 100 + attempt` of `aksara-cortex-preview.yml` |

## What each build does

Everything runs in one workflow, **Actions → Aksara Cortex Release** (`.github/workflows/aksara-cortex-preview.yml`).

| Trigger | Builds and verifies | Signs with | Publishes |
|---|---|---|---|
| Pull request (`android-source-check.yml`) | The unsigned release application | Throwaway keys, inside tests only | Never |
| Push or merge to `main` | Workstation, Cortex, release APK | Nothing | Never |
| Run workflow: *Build and verify only*, *QA certificate* (default, any branch) | The same | A certificate made for that build and discarded | Never |
| Run workflow: *Build and verify only*, *Release certificate* (`main` only) | The same | The owner's key | Never |
| Run workflow: *Publish release* (`main` only) | The same | The owner's key | A GitHub release |

A merge therefore stays green while signing is not configured. A request that needs the owner's key stops within a minute, naming what is missing, before the long build starts. Publication also requires the deployed gateway to match the application.

1. `cortex` builds a non-debuggable, **unsigned** release APK and runs the unit tests. It never sees a signing secret.
2. `sign-apk` runs only on `main`, on request. `android-native/ci/sign_release_apk.py` signs in a private temporary directory that is removed on success, failure and cancellation. Passwords reach `apksigner` through its environment, never as arguments. This job cannot write to the repository.
3. The finished file is checked: one signer, the expected certificate, not the Android debug certificate, v2/v3 present, `io.renaissance`, label `Aksara`, the expected version code, not debuggable, and contents identical to the unsigned build.
4. `release-apk` runs only for *Publish release*. It holds no signing secret, checks the gateway and the finished APK again, uploads everything to a draft, and only then makes the release visible. There is no fallback to a debug or differently signed APK.

Pull requests from forks never receive repository secrets. GitHub Environments are not required. Someone with write access to the repository could still change a workflow to read its secrets, so give write access only to people you trust with the key.

Do not rename or recreate `aksara-cortex-preview.yml`. GitHub counts run numbers per workflow file, so a new file would restart the version code and Android would refuse the update.

## Testing privately on a phone

No signing secret is needed.

1. Open **Actions → Aksara Cortex Release → Run workflow**, choose the branch, keep both defaults and start it. It appears there with these choices once the chosen branch contains them.
2. When the run finishes, open it and download the artifact **Aksara-QA-ARM64** (sign in to GitHub first; kept for 14 days). It is a ZIP with `Aksara-QA-arm64.apk`, its checksums and `INSTALL.txt`.
3. Install the APK. In Cortex, agree to the workstation download.

The workstation is about 1.8 GB and comes from an existing public release whose archive is **byte for byte** the one this source produces. The run downloads the whole archive once, without credentials, from the address inside the APK, and compares its size and SHA-256; the result is in `WORKSTATION-DOWNLOAD.txt`. If no public release carries an identical workstation the build stops instead of producing an APK that cannot install Cortex. That happens only after the workstation sources themselves change. Do not delete the release named in that file while a test build is in use.

Certificates decide what can replace what:

- Every QA build has its own certificate, so Android refuses to install one over another, or an official release over a QA build. **Uninstall first; that erases the data of that installation**, the downloaded workstation included.
- To test an update that keeps its data, build with the *Release certificate* on `main` after signing is configured, then update it with a later build or the published release.

This repository is public, so any signed-in GitHub user can download a workflow artifact. A QA build is unannounced, not secret.

## Checking the update path

`android-native/ci/validate_upgrade.py` installs one build over another on an emulator, using keys it creates and discards. It exits with an error unless every step behaves as required: it expects an update signed by another key to be rejected, the next version to be accepted as the same installation with its data intact, and an older version to be rejected. An emulator result does not replace step 8 of the owner checklist, which uses the real key on a real phone.

## Package size

**Owner decision, 2026-12-22: production releases are not minified.** Stability of JNI, ONNX Runtime, llama.cpp, Sherpa, Cortex and the terminal matters more than the 41 MB that R8 would save. About 562 MB is accepted, and size is not a release condition.

| ARM64 release | File | Inside the file |
|---|---|---|
| Before (last debug package) | 588.9 MB | debuggable, DEX 70.3 MB |
| **Release, not minified (what CI builds and publishes)** | 561.9 MB | DEX 53.1 MB |
| Experiment, minified (`-PaksaraMinify=true`) | 520.9 MB | DEX 12.4 MB, resources 4.9 MB |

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

No workflow passes `-PaksaraMinify=true`, and a test keeps it so. The switch remains only for local experiments and is not part of any release check.

## Owner checklist

Do this on your own computer. Nobody else needs the keystore, its Base64 text or its passwords, and they must never be pasted into a chat, an issue or a commit.

1. Decide on the final key first; see the next section.
2. Keep two offline copies of the keystore and its passwords in separate places. Open one of the copies to prove that it works.
3. Read the certificate fingerprint: `keytool -list -v -keystore renaissance.keystore -storetype PKCS12 -alias renaissance`, line `SHA256:`.
4. In GitHub, open Settings, Secrets and variables, Actions, and add these **repository secrets** (not Environment secrets):
   - `CORTEX_KEYSTORE_B64`: the output of `base64 -w0 renaissance.keystore`
   - `CORTEX_KEYSTORE_PASSWORD`
   - `CORTEX_KEY_ALIAS`: `renaissance`
   - `CORTEX_KEY_PASSWORD`: for PKCS12 this is normally the same as the keystore password
5. On the Variables tab add the **repository variable** `CORTEX_CERT_SHA256` with the fingerprint from step 3. Colons are accepted. Leave `AKSARA_GITHUB_MCP_CLIENT_ID` as it is.
6. Register the new identity with Google; see the next section. It is needed only for the Google Workspace connectors and can be done after the release.
7. Run the workflow on `main` with *Build and verify only* and *Release certificate*. It proves the secrets, and publishes nothing.
8. When you are satisfied, run it with *Publish release*. Then compare the fingerprint in its `APK-SIGNATURE.txt` with step 3, install it on the phone, and keep it installed so that the next release proves the update path.

Existing experimental installations have other application IDs and certificates. They stay on the phone as separate applications and can be removed by hand.

## External accounts and the application identity

Installing Aksara, Main Chat, the thirteen Adaptive providers, BYOK keys, Voice, Camera, Askesis and Cortex do not depend on any registration. Only one integration is bound to the package name and the certificate.

| Integration | Bound to | Owner action |
|---|---|---|
| **Google Workspace connectors** (Gmail, Drive, Calendar, Docs, Sheets, Slides, Chat, Tasks, Contacts) | Package name **and** certificate SHA-1 | **Yes, before these connectors can be used**; see below |
| GitHub connector | The GitHub App client ID only. Sign-in uses a device code | None. Keep the variable `AKSARA_GITHUB_MCP_CLIENT_ID` |
| Other MCP connectors | The redirect `my.aksara.nativeapp.mcp:/oauth/callback`, registered by the application itself | None. Remove an older experimental Aksara first: it claims the same address, and Android would ask which application should receive the answer |
| ChatGPT / Codex account | A temporary address on the phone | None |
| Gateway | An anonymous installation token | None. A new installation gets a new token |
| BYOK keys | The key's own restrictions at its provider | Only if you restricted a key to an Android application: add `io.renaissance` and the certificate there |
| Links that open Aksara (App Links), push, maps, Play Integrity | Not used | None |

For Google, in the [Google Cloud console](https://console.cloud.google.com/apis/credentials), in the project that holds the existing Aksara OAuth client:

1. Create an OAuth client ID of type **Android**: package name `io.renaissance`, and the **SHA-1** fingerprint of the release certificate (line `SHA1:` of the `keytool -list -v` command above; Google asks for SHA-1, the build uses SHA-256). Keep the old client if you still use an experimental build.
2. On the OAuth consent screen, check that the Workspace scopes are listed, and that your account is a test user while the screen is in *Testing*.
3. Put the new client ID, which ends in `.apps.googleusercontent.com`, in the repository **variable** `AKSARA_GOOGLE_MCP_ANDROID_CLIENT_ID`. It is a public identifier, not a secret. The next build uses it.

Until then the connector page says that the Google configuration is missing, or Google refuses the sign-in. Nothing else is affected. A QA build has a new certificate every time, so Google sign-in is tested with the *Release certificate*.

## Before choosing the final key

The current candidate was generated inside a **debuggable** build of the application. Android lets a computer with authorised USB debugging read the private files and memory of a debuggable application, so the key and its password were less protected while they existed there, and copies may remain in that workspace, its terminal history or a backup. There is no evidence that anyone read them.

**Recommendation:** generate a new key of the same specification with `keytool`, on a trusted computer, before the first public release, and delete the candidate. No public installation of `io.renaissance` exists yet, so replacing the key costs nothing today. After the first release it would strand every installed copy that Android cannot move with key rotation. If you keep the candidate, treat it as acceptable only when USB debugging was never authorised for another computer, and remove every copy from the workspace.

The choice is the owner's. The pipeline works the same with either key.
