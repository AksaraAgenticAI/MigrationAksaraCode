/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
// Upstream's shared module with its Android target only.
plugins {
    id("com.android.kotlin.multiplatform.library")
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

compose.resources {
    publicResClass = false
    packageOfResClass = "com.aryan.reader.shared.generated.resources"
    generateResClass = always
}

kotlin {
    android {
        namespace = "com.aryan.reader.shared"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk { version = release(26) }
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
        androidResources { enable = true }
    }
    sourceSets {
        val commonMain by getting
        val mobileMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(compose.ui)
                implementation(compose.foundation)
                implementation(compose.material3)
            }
        }
        val readerJvmMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation("org.jsoup:jsoup:1.17.2")
                implementation("com.github.albfernandez:juniversalchardet:2.5.0")
            }
        }
        val androidMain by getting {
            dependsOn(mobileMain)
            dependsOn(readerJvmMain)
            dependencies {
                implementation(libs.androidx.core.ktx)
                implementation("io.coil-kt:coil:2.7.0")
                implementation("io.coil-kt:coil-svg:2.7.0")
                implementation("io.legere:pdfiumandroid:2.0.0")
            }
        }
        commonMain.dependencies {
            implementation(compose.foundation)
            implementation(compose.material3)
            // `compose.material3` still resolves the stable 1.9.0 line, which predates Material 3
            // Expressive; the iOS klib happens to arrive at 1.11.0-alpha03 through materialkolor
            // while Android and desktop stayed behind, so the same commonMain file compiled on one
            // target and not the others. One explicit version aligns all of them, and 1.11.0-alpha03
            // is what iOS was already building against.
            implementation(libs.compose.material3.multiplatform)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.7.3")
            implementation("com.materialkolor:material-kolor:5.0.0-alpha07")
        }
    }
}
