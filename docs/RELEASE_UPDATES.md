# Release identity and in-app update

How a release gets its name, how an installed Aksara finds a newer one, and what it refuses.

## One identity

[`contracts/aksara-release.json`](../contracts/aksara-release.json) is the only place that states the public identity: product, release name, application ID, repository, asset names and the official signing certificate. Gradle compiles it into the application (About and Update read it), `sign_release_apk.py` checks APKs against it, and `release_metadata.py` writes the release title and metadata from it. The current release name is not repeated here or anywhere else.

- The release name stays the same through fixes and incremental releases. Only the owner changes it, by editing that file. No later name is reserved.
- There is no public version number. `versionCode` and `versionName` are internal. The Update page shows one number, **Build**, because releases share a name: it is the run number of the release workflow, for example 782 in `versionCode` 88201.
- `versionCode` is `10000 + run number x 100 + attempt` of the release workflow and always grows; see [Release signing](RELEASE_SIGNING.md). It alone decides which release is newer. Names, titles, tags and dates never do, so several releases may share one name.
- Each release has its own tag: `aksara-<commit>-<run>-<attempt>`.

## Metadata asset

Every published release carries `aksara-release.json`, generated from the finished, signed APK:

| Field | Meaning |
|---|---|
| `schema` | `1`. An installed copy refuses a schema it does not know, so add fields instead of raising it |
| `product`, `releaseName`, `applicationId` | From the identity file |
| `versionCode`, `versionName` | Read from the APK |
| `apk.asset`, `apk.bytes`, `apk.sha256` | The APK asset of the same release |
| `certificateSha256` | SHA-256 of the signing certificate |
| `abis`, `minSdk` | What the APK runs on |
| `notes` | Up to 12 lines of 200 characters, written by a person. Empty when none were given; the app then says so |
| `commit` | Full source commit |

## Publishing

**Actions → Aksara Cortex Release → Run workflow**, on `main`:

1. *action*: Publish release.
2. *channel*: **Prerelease** (default) or **Stable**. The application ignores prereleases and drafts, so only Stable reaches installed copies.
3. *release_notes*: your own short lines, separated by `|`. A line that starts with `Fixed:` appears under **Fix**, the others under **What's New**. At most 12 lines together.

A release published before this pipeline has no metadata asset. Marking one as stable by hand makes the application report an incomplete release.

## What the application does

Nothing happens until the user presses a button. There is no background check, download or installation.

1. **Check.** It asks the GitHub Releases API without a token: the latest stable release, then the recent list. It reads the metadata of at most five stable releases and offers the highest `versionCode` that fits the device. A rate limit shows when to try again. A failed or unreadable answer is never shown as "up to date".
2. **Download.** Into `noBackupFilesDir/aksara-update`, after checking space for the download, Android's own copy and a 128 MB margin. A foreground service keeps the process alive, as for model downloads. A partial file continues only when the server answers with the exact range and the same strong ETag. GitHub's asset storage ignores `If-Range`, so the ETag of the answer is compared as well.
3. **Verify.** See below.
4. **Install.** When a phone refuses a replacement without a question, Aksara asks Android for its usual question once, and shows Android's own reason if that is refused too. Through a `PackageInstaller` session, begun only by Download & Install. Android 12 and later let an app replace itself without a question of its own; when a phone still asks, the page offers a button that opens Android's confirmation. A version up to Build 789 asks once more, because the installed version does the installing. Afterwards a notification opens Aksara again. "Install unknown apps" is requested only here. Android may restart Aksara when that switch changes; the verified file is kept and Update continues from it.

The file is deleted when it fails verification, when another release replaces it, and after the update has been installed.

## Security model

The metadata comes from GitHub over HTTPS and is not signed. It says what to download; it is **not** proof of authenticity. The proof is the APK signature, checked by Android and compared with the certificate compiled into the installed application. Someone who could replace every asset of a release still could not produce an accepted APK without the signing key.

| Check | Refuses |
|---|---|
| HTTPS on port 443 and four GitHub hosts, at every redirect | Any other address |
| Asset size, and GitHub's digest when present, equal the metadata | A swapped asset or metadata |
| SHA-256 and exact size of the file | Damage or tampering |
| Package name is the official and the installed one | Another application |
| Exactly one signer, whose certificate is the official one or was rotated from it with Android's proof of rotation; the installed signer must be part of the same history | Any other key, and an old key after a rotation |
| `versionCode` equals the metadata and is greater than the installed one | Downgrades and mislabelled files |
| Not debuggable, and Android new enough | Development builds |
| The bytes streamed into the install session are hashed again, and the session is committed only when they match | A file changed between verification and installation |

A development build (`io.renaissance.dev`) or a QA build with its own certificate cannot be replaced by the official APK. The page says so and does not contact GitHub.

After a key rotation, sign with `--rotation-min-sdk-version 28`, so that Android 12 also sees the new certificate, and update `certificateSha256` only in the release that is signed with the new key.

## Code and tests

`feature/update`: `UpdateRelease` (metadata, selection, trust decisions), `UpdateTransport` (GitHub, download), `UpdateEngine` (state machine), `UpdateCenter` (Android installer and the process-wide state), `UpdatePage`. Tests: `UpdateReleaseTest`, `UpdateEngineTest`, `tests/aksara-update.test.cjs`, `android-native/ci/test_release_metadata.py`. Installation itself is not covered by automation; use section E of the [phone checklist](PHYSICAL-QA.md).
