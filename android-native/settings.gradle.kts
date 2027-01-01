pluginManagement {
    repositories {
        google()
        // Google-hosted Maven Central mirror avoids transient 429 responses from repo.maven.apache.org.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}

// Each integrated upstream is checked out at its pinned commit with the Aksara patches applied.
// See integrations/README.md; an unchanged checkout is left as it is.
val upstreams = rootDir.resolve("integrations")
// SEC-04 phase 1: CI prepares checkouts explicitly, then skips the
// configuration-time fetch/exec. Local/IDE behaviour is unchanged by default.
val skipPrepare = providers.gradleProperty("aksaraSkipPrepare").orNull == "true" ||
    providers.environmentVariable("AKSARA_SKIP_PREPARE").orNull == "1"
if (skipPrepare) {
    val missing = listOf("warden", "newpipe", "mochy", "concat", "browser")
        .filter { !upstreams.resolve("checkouts/$it.recipe").isFile }
    if (missing.isNotEmpty()) error(
        "aksaraSkipPrepare set but integrated checkouts are not prepared: $missing. " +
            "Run: python3 android-native/integrations/prepare.py"
    )
} else {
    val prepared = providers.exec { commandLine("python3", upstreams.resolve("prepare.py").path); isIgnoreExitValue = true }
    if (prepared.result.get().exitValue != 0) error("integrations/prepare.py failed:\n" + prepared.standardError.asText.get())
}

dependencyResolutionManagement {
    versionCatalogs {
        create("wardenLibs") {
            from(files(upstreams.resolve("checkouts/warden/gradle/libs.versions.toml")))
            version("agp", "9.5.2")
        }
        create("mochyLibs") {
            from(files(upstreams.resolve("checkouts/mochy/gradle/libs.versions.toml")))
            version("kotlin", "2.4.21")
            version("ksp", "2.3.12")
            // One version of each library ends up in the APK, so upstream is compiled against that one.
            version("compose", "1.12.1")
            version("material3", "1.5.0-alpha22")
            version("media3", "1.11.1")
        }
        create("newpipeLibs") { from(files(upstreams.resolve("checkouts/newpipe/gradle/libs.versions.toml"))) }
    }
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Keep this before Maven Central so CI can resolve Kotlin compiler artifacts during rate limits.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        // One of Mochy's libraries only exists on JitPack, and a rate limited Maven Central would end the search before it.
        mavenCentral { content { excludeGroup("com.github.racra") } }
        maven {
            url = uri("https://jitpack.io")
            content {
                includeModule("com.github.racra","smooth-corner-rect-android-compose")
                includeModule("com.github.TeamNewPipe","NewPipeExtractor")
                includeModule("com.github.TeamNewPipe","NoNonsense-FilePicker")
                includeModule("com.github.TeamNewPipe","nanojson")
                includeModule("com.github.livefront","bridge")
                includeModule("com.github.lisawray.groupie","groupie")
                includeModule("com.github.lisawray.groupie","groupie-viewbinding")
                includeModule("cz.adaptech.tesseract4android","tesseract4android")
                includeModule("com.termux.termux-app","terminal-view")
                includeModule("com.termux.termux-app","terminal-emulator")
            }
        }
    }
}
rootProject.name = "AksaraNative"
include(":app")

include(":engine:runtime")
include(":engine:voice")
include(":engine:local-inference")
include(":engine:speech-local")
include(":engine:knowledge-graph")

fun integrate(name: String, vararg modules: String) {
    include(":$name")
    project(":$name").projectDir = upstreams.resolve(name)
    modules.forEach { module ->
        val path = ":$name:${module.substringAfterLast('/')}"
        include(path)
        project(path).projectDir = upstreams.resolve("checkouts/$name/$module")
    }
}
integrate(
    "warden", "app", "core-engine", "core-rules", "core-data", "core-design",
    "feature-dashboard", "feature-apps", "feature-map", "feature-logs", "feature-settings",
)
integrate("newpipe", "app", "shared")
// Upstream groups its modules in folders; here they are all direct children of :mochy.
integrate("mochy", "app", "providers/lastfm", "providers/shazamkit", "modules/api", "modules/pack", "modules/bridge", "modules/monochrome", "modules/jiosaavn")
// What the integrated apps share: Aksara's theme, wallpaper, font and glass.
include(":look")
project(":look").projectDir = upstreams.resolve("look")
include(":concat")
project(":concat").projectDir = upstreams.resolve("checkouts/concat/android-native/app")
include(":browser")
project(":browser").projectDir = upstreams.resolve("checkouts/browser/app")

// Hardware-only performance benchmarking, excluded from standard cloud preview CI.
if (providers.gradleProperty("aksaraPerformanceBenchmarks").orNull == "true") {
    include(":macrobenchmark")
}
