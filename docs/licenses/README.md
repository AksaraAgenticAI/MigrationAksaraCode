# Licence inventory

Every file in a published release of Aksara has an owner, a licence and a source here. This is evidence, not legal advice, and no lawyer has reviewed it.

**Release examined:** Aksara Andromeda, the stable release of commit `219b840e861e6dea7ee03972477a54c13e7ff67a` (25 December 2026): the APK and the Ubuntu archive that the app downloads. 97,233 files, none without an owner.

| List | Contents |
|---|---|
| [components.tsv](components.tsv) | Start here. Every component with its licence, file count, size, source and note |
| [android-libraries.tsv](android-libraries.tsv) | 719 Android libraries |
| [embedded-native.tsv](embedded-native.tsv) | 364 Go and Rust modules compiled into the native libraries of Warden and Editor |
| [ubuntu-packages.tsv](ubuntu-packages.tsv) | 768 Ubuntu source packages behind 1,008 installed packages |
| [workstation-packages.tsv](workstation-packages.tsv) | 90 Node.js packages that come with the tools |

The app shows the same inventory. Each build writes it from `android-native/ci/license-rules.json`, these lists and the libraries it really packages, for Core → Open Source Journal; nothing is typed into the app a second time. A library whose licence nobody has read stops the build.

The licence of an Ubuntu package is quoted from its own copyright document. A package often names several, because its files differ.

## Removed since the first inventory

The first inventory examined commit `9785ae94b9cab2801eb154e73fb8213dce637fc9`, 183,902 files. It found four parts that may not be distributed or whose licence is unknown or in conflict. This release contains none of them.

| Component | Why it had to go | How it went |
|---|---|---|
| Google Widevine CDM, in the Chromium of Hermes | Its licence forbids distribution without an agreement with Google | Removed with Hermes |
| Bitwarden Secrets Manager CLI (`bws`), in the tools of Hermes | Section 3.4 of its licence forbids redistribution | Removed with Hermes |
| Bun module left in `/tmp` | A leftover of the build without a stated licence | The build deletes it |
| `com.evernote:android-state`, in Stream | EPL-1.0, which the FSF lists as incompatible with the GPL. It was linked into the same program as GPL and AGPL code | Replaced by Aksara's own `SavedFields`, on Android's saved state |

Hermes Agent is gone completely, with everything that only it brought: its Chromium, `iron-proxy`, `llama.cpp`, `cua-driver`, a static FFmpeg, ripgrep, its own CPython, Node.js, npm and pnpm, and its Python packages. MapLibre is gone with the map. `uv` stays, installed from its own release.

## Conditions to keep

- **Source of GPL and LGPL programs.** Whoever distributes them must also make the matching source available. This covers 274 Ubuntu source packages, the FFmpeg decoder for Media3, and Pebble. Each list links the upstream source. Those links are not under Aksara's control. Aksara does not yet keep copies.
- **AGPL for the whole app.** The source of the exact release must stay public.
- **Credit.** DB-IP asks for a visible credit. Aksara shows it in the Open Source Journal.
- **Licence texts.** Apache, BSD and MIT ask that their texts travel with the program. The packages inside OpenCode carry none in the archive.

## Not settled

- Provider and connector marks belong to their owners. They only name the service. A copyright licence is not a trademark permission.
- The repository holds no written origin for some older artwork and the interface sounds.
- 51 Ubuntu source packages have a copyright document without machine-readable licence names. Read the document at the path given.
- The binary of Tor says that its build is covered by the GPL, while its project states BSD-3-Clause. Both fit AGPL-3.0.

## Downloaded only when a person uses the feature

These are not in the release. The code engine, which downloaded Pyodide, TypeScript, sql.js and clang-wasm, was removed after the release examined.

| Material | Licence |
|---|---|
| SmolLM2-135M-Instruct, the Askesis model | Apache-2.0 |

## Repeat it for another release

1. Create the payload inventory with `android-native/ci/inventory_release_payload.py`, and the SBOM as `.github/workflows/android-sbom.yml` does.
2. Save the resource names: `aapt2 dump resources <apk> > resources.txt`.
3. Run `android-native/ci/license_ledger.py` with those files. It stops and names each file without an owner. Add the owner to `android-native/ci/license-rules.json` after reading its licence.

`embedded-native.tsv` comes from the module list inside `libgojni.so` and from Concat's `Cargo.lock`. The tool does not write it.
