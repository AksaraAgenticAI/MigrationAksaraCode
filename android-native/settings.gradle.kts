pluginManagement {
    repositories {
        google()
        // Google-hosted Maven Central mirror avoids transient 429 responses from repo.maven.apache.org.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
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
                        artifactUrls("https://maven-central.storage-download.googleapis.com/maven2", "https://repo.maven.apache.org/maven2")
                        metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }
                    }
                }
                filter { includeVersion("org.opencv", "opencv", "4.12.0") }
            }
        }
        google()
        // Keep this before Maven Central so CI can resolve Kotlin compiler artifacts during rate limits.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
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
include(":engine:avatar")

include(":engine:chess")

// Hardware-only performance benchmarking, excluded from standard cloud preview CI.
if (providers.gradleProperty("aksaraPerformanceBenchmarks").orNull == "true") {
    include(":macrobenchmark")
}
