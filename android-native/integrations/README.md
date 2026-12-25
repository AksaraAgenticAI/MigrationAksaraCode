# Integrated upstream apps

The Dashboard opens open-source Android apps that are compiled into the Aksara APK. Their source is not copied into this repository. Gradle settings run `prepare.py`, which:

1. fetches the exact commit in `upstreams.json` (a Git commit ID addresses the whole tree, so the checkout is also the integrity check);
2. applies `<name>/patches/*.patch`, then copies `<name>/overlay/` over the result, and adds the `files` it names by URL and SHA-256;
3. adds the upstream's prefix to every resource it defines, because one APK has one resource table;
4. points its Gradle files at their own version catalog and module paths.

The result is in `checkouts/`, which is generated and ignored by Git. It is prepared again only when a pin, patch, overlay file or `prepare.py` changes.

## Rules for an integrated app

- It is an Android library with its own manifest process, for example `android:process=":warden"`. `AksaraApplication` starts what that process needs, and nothing in Aksara's main process.
- It has no launcher entry, updater, crash reporting to the upstream project, or analytics.
- It opens its own activity by class name, never through the package's launch intent.
- It has its own `FileProvider` subclass and authority.
- It keeps the upstream license notice. An upstream that reserves its name gets a neutral product name here.

## Stream's look

Stream's screens are Aksara's. `newpipe/overlay/` holds the complete layouts, drawables and styles, and the glass itself in `org.schabi.newpipe.aksara` and `net.newpipe.app.aksara`; `patches/0004-aksara-look.patch` connects them to the upstream code. The files use upstream's names without a prefix, because the prefix is added after the overlay. `AksaraApplication` passes the theme, wallpaper and font. The glass, wallpaper and font are the module `look`, which Browser, Warden, Mochy and Editor use too: their screens are connected to it by the patch named `aksara-look` (Browser: `0001-run-inside-aksara.patch`). When a new pin changes a layout that the overlay replaces, carry its new views and ids over: view binding fails to compile if one is missing.

## Stream's saved state

Upstream marks the fields that survive a recreated screen with `@State` from `com.evernote:android-state`. That library is under EPL-1.0, which does not fit the GPL, so `renamePackages` in `upstreams.json` points the import at `org.schabi.newpipe.aksara.State`, and `SavedFields` keeps those fields in Android's own `Bundle`. `StreamSavedStateTest` checks each screen, and `StreamSavedStateDeviceTest` the round trip.

## Updating a pin

Follow "Updating an upstream" in `docs/integrations/UPSTREAM_REGISTRY.md`. To remake a patch, check out the new commit in a separate clone, apply the old patch with `git apply --3way`, resolve it, and write `git diff --cached --binary` back to `patches/`.
