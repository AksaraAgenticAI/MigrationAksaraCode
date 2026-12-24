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
providers.exec { commandLine("python3", upstreams.resolve("prepare.py").path) }.result.get().assertNormalExitValue()

dependencyResolutionManagement {
    versionCatalogs {
        create("wardenLibs") {
            from(files(upstreams.resolve("checkouts/warden/gradle/libs.versions.toml")))
            version("agp", "9.5.2")
        }
        create("epistemeLibs") {
            from(files(upstreams.resolve("checkouts/episteme/gradle/libs.versions.toml")))
            // The compiler is Aksara's, so its plugins are too.
            version("agp", "9.5.2")
            version("kotlin", "2.4.21")
            version("ksp", "2.3.12")
            version("composeMultiplatform", "1.12.2")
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
        // CycloneDX's strict Maven parser rejects OpenCV 4.12.0's upstream organization element.
        // Only the SBOM workflow opts into the metadata-only correction. Binary is unchanged.
        if (providers.gradleProperty("aksaraSbomMetadataRepair").orNull == "true") {
            exclusiveContent {
                forRepository {
                    maven {
                        name = "OpenCvSbomMetadataRepair"
                        url = uri(rootDir.resolve("ci/sbom-metadata"))
                        metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }
                    }
                }
                filter { includeVersion("org.opencv", "opencv", "4.12.0") }
            }
        }
        google()
        // Keep this before Maven Central so CI can resolve Kotlin compiler artifacts during rate limits.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        // One of Mochy's libraries only exists on JitPack, and a rate limited Maven Central would end the search before it.
        mavenCentral { content { excludeGroup("com.github.racra") } }
        maven { url = uri("https://jitpack.io") }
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
integrate("episteme", "app", "shared")
// Upstream groups its modules in folders; here they are all direct children of :mochy.
integrate("mochy", "app", "providers/lastfm", "providers/shazamkit", "modules/api", "modules/pack", "modules/bridge", "modules/monochrome", "modules/jiosaavn")
include(":concat")
project(":concat").projectDir = upstreams.resolve("checkouts/concat/android-native/app")

// Hardware-only performance benchmarking, excluded from standard cloud preview CI.
if (providers.gradleProperty("aksaraPerformanceBenchmarks").orNull == "true") {
    include(":macrobenchmark")
}
