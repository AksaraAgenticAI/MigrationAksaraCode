/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
// Upstream's application module, in its open-source flavour, as a library of Aksara.
plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.ksp)
}

val ndk = "29.0.13113456"
val bridge = layout.projectDirectory.dir("../rust/office-oxide-bridge")

android {
    namespace = "com.aryan.reader"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = ndk
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        ndk { abiFilters += "arm64-v8a" }
        // Upstream's hosted services belong to its own build; a reader's own keys still work.
        listOf("AI_WORKER_URL", "VERIFIER_WORKER_URL", "FEEDBACK_WORKER_URL", "TTS_WORKER_URL")
            .forEach { buildConfigField("String", it, "\"\"") }
        buildConfigField("boolean", "IS_PRO", "false")
        buildConfigField("boolean", "IS_OFFLINE", "false")
        buildConfigField("String", "FLAVOR", "\"oss\"")
        buildConfigField("String", "VERSION_NAME", "\"1.0.62-oss\"")
        buildConfigField("int", "VERSION_CODE", "68")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets.getByName("main") {
        kotlin.directories.add("src/oss/java")
        jniLibs.directories.add(layout.buildDirectory.dir("office-oxide").get().asFile.path)
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

// The document parser upstream writes in Rust. Its own toolchain file pins the compiler.
val officeOxide = tasks.register<Exec>("officeOxide") {
    val sdk = androidComponents.sdkComponents.sdkDirectory
    val stage = layout.buildDirectory.dir("office-oxide/arm64-v8a")
    inputs.dir(bridge.dir("src"))
    inputs.files(bridge.file("Cargo.toml"), bridge.file("Cargo.lock"), bridge.file("rust-toolchain.toml"))
    inputs.property("ndk", ndk)
    outputs.dir(stage)
    outputs.file(bridge.file("target/aarch64-linux-android/release/liboffice_oxide_bridge.so"))
    workingDir = bridge.asFile
    val linker = "${sdk.get().asFile}/ndk/$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
    environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", linker)
    environment("CARGO_ENCODED_RUSTFLAGS", "-Clink-arg=-Wl,-z,max-page-size=16384")
    commandLine(
        "bash", "-c",
        "cargo build --release --locked --lib --target aarch64-linux-android --target-dir target && " +
            "mkdir -p '${stage.get().asFile}' && " +
            "cp target/aarch64-linux-android/release/liboffice_oxide_bridge.so '${stage.get().asFile}/'",
    )
}
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") || (it.name.startsWith("merge") && it.name.endsWith("JniLibFolders")) }
    .configureEach { dependsOn(officeOxide) }

//noinspection UseTomlInstead
dependencies {

    implementation(project(":episteme:shared"))

    implementation(libs.androidx.core.ktx)
    // Installs the bundled baseline profile on first run and lets Play/cloud profiles
    // refresh it without waiting for an app update.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material3.window.size.class1.android)
    implementation(libs.androidx.credentials)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)

    ksp(libs.androidx.room.compiler)

    implementation("androidx.appcompat:appcompat:1.7.1")

    //noinspection GradleDependency (Updating these might cause the custom toolbox in pagination to break)
    implementation("androidx.navigation:navigation-compose:2.10.0")
    //noinspection GradleDependency
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    //noinspection GradleDependency
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    //noinspection GradleDependency
    implementation("androidx.compose.material3.adaptive:adaptive:1.2.0-alpha11")

    implementation("org.jsoup:jsoup:1.17.2")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.7.3")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")

    implementation("androidx.media3:media3-exoplayer:1.10.1")
    implementation("androidx.media3:media3-session:1.10.1")
    implementation("androidx.media3:media3-ui:1.10.1")

    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.compose.runtime:runtime-livedata:1.9.3")

    implementation("org.slf4j:slf4j-android:1.7.36")

    // The same library that Markwon brings to Aksara and NewPipe, under its older coordinates.
    implementation("com.atlassian.commonmark:commonmark:0.13.0")

    implementation("com.jakewharton.timber:timber:5.0.1")

    implementation("me.zhanghai.android.libarchive:library:1.1.6")

    implementation("androidx.paging:paging-runtime-ktx:3.3.6")
    implementation("androidx.paging:paging-compose:3.3.6")
    implementation("androidx.room:room-paging:2.7.1")

    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.browser:browser:1.8.0")

    implementation("io.legere:pdfiumandroid:2.0.0")
    implementation("org.zwobble.mammoth:mammoth:1.4.2")

    implementation("com.materialkolor:material-kolor:5.0.0-alpha07")

    implementation("androidx.core:core-splashscreen:1.2.0")

}
