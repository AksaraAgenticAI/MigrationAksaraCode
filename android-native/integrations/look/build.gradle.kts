/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
// Aksara's look for the integrated apps: the chosen theme, wallpaper and font, and Liquid Glass 2.0. The apps run in
// processes of their own and in different UI kits, so this module knows nothing of Aksara's main process or of any app.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "my.aksara.look"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig.minSdk = 26
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures.compose = true
}

dependencies {
    api(platform("androidx.compose:compose-bom:2026.09.00"))
    api("androidx.compose.foundation:foundation")
    api("androidx.compose.material3:material3")
    api("androidx.compose.ui:ui")
    api("androidx.activity:activity-compose:1.13.0")
}
