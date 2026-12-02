plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Studio V3 is Cloud-only; obsolete SD-Turbo flags no longer package JNI.
// Linux preview is an isolated debug APK. Production remains targetSdk 35.
// Dedicated gateway accepted by live protocol and auxiliary probes. Legacy is explicit build-time rollback only.
val aksaraDedicatedGateway = providers.gradleProperty("aksaraDedicatedGateway").orNull?.let { it.toBooleanStrict() } ?: true
val dedicatedGatewayOrigin = "https://aksara-native-gateway.netlify.app"
val enableCortexPreview = providers.gradleProperty("enableCortexPreview").orNull == "true"
val enableLinuxPreview = providers.gradleProperty("enableLinuxPreview").orNull == "true"
// Compatibility research only; Android target 36 enforces W^X app-data execution.
// This probe is NOT a supported Linux delivery until on-device PRoot exec is solved.
val enableLinuxModernProbe = providers.gradleProperty("enableLinuxModernProbe").orNull == "true"
require(!enableCortexPreview || !enableLinuxPreview) { "Cortex and legacy PRoot preview are mutually exclusive" }
require(!enableLinuxModernProbe || enableLinuxPreview) {
    "Modern Linux compatibility probe must be isolated from production build"
}
// PR preview APKs use a SHA-scoped package ID to avoid colliding with an installed
// Android app signed by a different, ephemeral CI debug keystore.
// The normal merged/development app retains its original applicationId.
val stableCortex = enableCortexPreview && providers.gradleProperty("aksaraStableCortex").orNull == "true"
val aksaraPreviewSuffix = providers.gradleProperty("aksaraPreviewSuffix").orNull
require(!stableCortex || aksaraPreviewSuffix == null) { "Stable Cortex cannot use a preview suffix" }
require(aksaraPreviewSuffix == null || Regex("^\\.preview\\.p[0-9]+\\.c[a-f0-9]{8}$").matches(aksaraPreviewSuffix)) {
    "Invalid AKSARA preview package suffix"
}
val officialSkillsOutput = layout.buildDirectory.dir("generated/officialSkills/assets/official-skills")
// Official skills are generated at build time from pinned upstream sources.
// Android never contacts GitHub for skill installation.
val providerFaviconsOutput = layout.buildDirectory.dir("generated/providerFavicons/res")
val bundleProviderFavicons = tasks.register<Exec>("bundleProviderFavicons") {
    val script = rootProject.file("tools/bundle_provider_favicons.py")
    inputs.file(script)
    outputs.dir(providerFaviconsOutput)
    commandLine("python3", script.absolutePath, "--output", providerFaviconsOutput.get().asFile.absolutePath)
}
tasks.named("preBuild").configure { dependsOn(bundleProviderFavicons) }

val bundleOfficialSkillsTask = tasks.register<Exec>("bundleOfficialSkills") {
    val script = rootProject.file("tools/bundle_official_skills.py")
    val pins = rootProject.file("tools/official-skills-sources.json")
    inputs.files(script, pins)
    outputs.dir(officialSkillsOutput)
    commandLine("python3", script.absolutePath, "--output", officialSkillsOutput.get().asFile.absolutePath)
}
android {
    namespace = "my.aksara.nativeapp"
    compileSdk = if (enableLinuxModernProbe) 36 else 35
    defaultConfig {
        if (enableLinuxPreview || enableCortexPreview) {
            ndk { abiFilters.add("arm64-v8a") }
        }
        applicationId = "my.aksara.nativeapp"
        minSdk = 31
        // SDK 28 is required by the *unmerged, sideload-only* rootless
        // Linux preview to exec package binaries from app-private storage.
        // Do not use this configuration for production/Play Store releases.
        targetSdk = when {
            enableLinuxModernProbe -> 36
            enableLinuxPreview -> 28
            else -> 35
        }
        versionCode = if (stableCortex) (providers.environmentVariable("AKSARA_CORTEX_VERSION_CODE").orNull?.toIntOrNull() ?: error("Stable Cortex version code required")) else 5
        versionName = if (enableCortexPreview) "Aksara-AI-Beta-Cortex-Engine" else "Aksara-AI-Beta-Kali-Linux"
        buildConfigField("boolean", "CORTEX_PREVIEW", enableCortexPreview.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_ORIGIN", "\""+(if (aksaraDedicatedGateway) dedicatedGatewayOrigin else "https://shaifulridhwan-penulispuisigayabebas.netlify.app")+"\"")
        buildConfigField("String", "NATIVE_API_ORIGIN", "\""+(if (aksaraDedicatedGateway) dedicatedGatewayOrigin else "https://native-gateway--shaifulridhwan-penulispuisigayabebas.netlify.app")+"\"")
        // Activate only the owner QA build after its live gateway preflight passes.
        buildConfigField("boolean", "NATIVE_CORE_ENABLED", (aksaraDedicatedGateway || providers.gradleProperty("aksaraNativeCore").orNull == "true").toString())
        buildConfigField("String", "WEB_REFERENCE_COMMIT", "\"f482b8ed393fe0eb4277ae3eaf3938f1593489c4\"")
        // Only display a source commit when CI supplies a verified 40-hex PR head.
        // An ordinary local build leaves this unknown; never imply APK matches GitHub.
        val sourceSha = providers.environmentVariable("AKSARA_PREVIEW_HEAD_SHA").orNull
            ?.takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) } ?: ""
        buildConfigField("String", "SOURCE_COMMIT_SHA", "\"$sourceSha\"")
    }
    buildTypes {
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            // Capture ART profiles before R8 obfuscates benchmark classes.
            isMinifyEnabled = providers.gradleProperty("aksaraGenerateBaseline").orNull != "true"
            isShrinkResources = isMinifyEnabled
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        getByName("debug") {
            if (stableCortex) {
                applicationIdSuffix = ".cortex"
            } else if (aksaraPreviewSuffix != null) {
                applicationIdSuffix = aksaraPreviewSuffix
                versionNameSuffix = "-preview-" + aksaraPreviewSuffix.removePrefix(".").replace('.', '-')
            }
        }
    }
    sourceSets.getByName("main").res.srcDir(providerFaviconsOutput)
    sourceSets.getByName("main").apply {
        assets.srcDir("build/generated/officialSkills/assets")
        java.srcDir(if (enableCortexPreview) "src/cortex/java" else "src/noCortex/java")
        if (enableCortexPreview) {
            java.srcDir("build/generated/cortex/java")
            assets.srcDir("build/generated/cortex/assets")
            jniLibs.srcDir("build/generated/cortex/jniLibs")
        }
    }
    if (enableCortexPreview) {
        sourceSets.getByName("debug").manifest.srcFile("src/cortex/AndroidManifest.xml")
        sourceSets.getByName("main").assets.srcDir("src/cortex/assets")
        sourceSets.getByName("test").java.srcDir("src/cortexTest/java")
        require(file("build/generated/cortex/assets/bootstrap-arm64.tar.zst").isFile) { "Run scripts/prepare-cortex-preview.sh before building Cortex" }
        androidResources.noCompress += listOf("zst", "gz", "tgz", "gpg")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { animationsDisabled = true }
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.keepDebugSymbols += setOf("**/libstockfish.so", "**/libaksara_proot*.so", "**/libcortex-exec.so", "**/libcortex-pty.so")
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}
tasks.named("preBuild").configure { dependsOn(bundleOfficialSkillsTask) }
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(project(":engine:chess"))
    implementation("androidx.webkit:webkit:1.12.1")
    // Bundled Latin-script OCR; no dynamic model download required.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.metrics:metrics-performance:1.0.0")
    implementation(project(":engine:runtime"))
    implementation(project(":engine:voice"))
    implementation(project(":engine:avatar"))
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom); androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("dev.chrisbanes.haze:haze:1.5.4")
    // Official Termux PTY/native terminal renderer; no external Termux app needed.
    implementation("com.termux.termux-app:terminal-view:0.118.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    // Native OpenGL MapLibre for broad Android GPU compatibility; OpenFreeMap needs no paid key.
    implementation("org.maplibre.gl:android-sdk-opengl:13.7.1")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

val bundleOfficialSkills = tasks.register<Exec>("bundleOfficialSkills") {
    val script = rootProject.file("tools/bundle_official_skills.py")
    val pins = rootProject.file("tools/official-skills-sources.json")
    inputs.files(script, pins)
    outputs.dir(officialSkillsOutput)
    commandLine("python3", script.absolutePath, "--output", officialSkillsOutput.get().asFile.absolutePath)
}
android {
    namespace = "my.aksara.nativeapp"
    compileSdk = if (enableLinuxModernProbe) 36 else 35
    defaultConfig {
        if (enableLinuxPreview || enableCortexPreview) {
            ndk { abiFilters.add("arm64-v8a") }
        }
        applicationId = "my.aksara.nativeapp"
        minSdk = 31
        // SDK 28 is required by the *unmerged, sideload-only* rootless
        // Linux preview to exec package binaries from app-private storage.
        // Do not use this configuration for production/Play Store releases.
        targetSdk = when {
            enableLinuxModernProbe -> 36
            enableLinuxPreview -> 28
            else -> 35
        }
        versionCode = if (stableCortex) (providers.environmentVariable("AKSARA_CORTEX_VERSION_CODE").orNull?.toIntOrNull() ?: error("Stable Cortex version code required")) else 5
        versionName = if (enableCortexPreview) "Aksara-AI-Beta-Cortex-Engine" else "Aksara-AI-Beta-Kali-Linux"
        buildConfigField("boolean", "CORTEX_PREVIEW", enableCortexPreview.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_ORIGIN", "\""+(if (aksaraDedicatedGateway) dedicatedGatewayOrigin else "https://shaifulridhwan-penulispuisigayabebas.netlify.app")+"\"")
        buildConfigField("String", "NATIVE_API_ORIGIN", "\""+(if (aksaraDedicatedGateway) dedicatedGatewayOrigin else "https://native-gateway--shaifulridhwan-penulispuisigayabebas.netlify.app")+"\"")
        // Activate only the owner QA build after its live gateway preflight passes.
        buildConfigField("boolean", "NATIVE_CORE_ENABLED", (aksaraDedicatedGateway || providers.gradleProperty("aksaraNativeCore").orNull == "true").toString())
        buildConfigField("String", "WEB_REFERENCE_COMMIT", "\"f482b8ed393fe0eb4277ae3eaf3938f1593489c4\"")
        // Only display a source commit when CI supplies a verified 40-hex PR head.
        // An ordinary local build leaves this unknown; never imply APK matches GitHub.
        val sourceSha = providers.environmentVariable("AKSARA_PREVIEW_HEAD_SHA").orNull
            ?.takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) } ?: ""
        buildConfigField("String", "SOURCE_COMMIT_SHA", "\"$sourceSha\"")
    }
    buildTypes {
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            // Capture ART profiles before R8 obfuscates benchmark classes.
            isMinifyEnabled = providers.gradleProperty("aksaraGenerateBaseline").orNull != "true"
            isShrinkResources = isMinifyEnabled
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        getByName("debug") {
            if (stableCortex) {
                applicationIdSuffix = ".cortex"
            } else if (aksaraPreviewSuffix != null) {
                applicationIdSuffix = aksaraPreviewSuffix
                versionNameSuffix = "-preview-" + aksaraPreviewSuffix.removePrefix(".").replace('.', '-')
            }
        }
    }
    sourceSets.getByName("main").apply {
        assets.srcDir("build/generated/officialSkills/assets")
        java.srcDir(if (enableCortexPreview) "src/cortex/java" else "src/noCortex/java")
        if (enableCortexPreview) {
            java.srcDir("build/generated/cortex/java")
            assets.srcDir("build/generated/cortex/assets")
            jniLibs.srcDir("build/generated/cortex/jniLibs")
        }
    }
    if (enableCortexPreview) {
        sourceSets.getByName("debug").manifest.srcFile("src/cortex/AndroidManifest.xml")
        sourceSets.getByName("main").assets.srcDir("src/cortex/assets")
        sourceSets.getByName("test").java.srcDir("src/cortexTest/java")
        require(file("build/generated/cortex/assets/bootstrap-arm64.tar.zst").isFile) { "Run scripts/prepare-cortex-preview.sh before building Cortex" }
        androidResources.noCompress += listOf("zst", "gz", "tgz", "gpg")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { animationsDisabled = true }
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.keepDebugSymbols += setOf("**/libstockfish.so", "**/libaksara_proot*.so", "**/libcortex-exec.so", "**/libcortex-pty.so")
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}
tasks.named("preBuild").configure { dependsOn(bundleOfficialSkills) }
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(project(":engine:chess"))
    implementation("androidx.webkit:webkit:1.12.1")
    // Bundled Latin-script OCR; no dynamic model download required.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.metrics:metrics-performance:1.0.0")
    implementation(project(":engine:runtime"))
    implementation(project(":engine:voice"))
    implementation(project(":engine:avatar"))
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom); androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("dev.chrisbanes.haze:haze:1.5.4")
    // Official Termux PTY/native terminal renderer; no external Termux app needed.
    implementation("com.termux.termux-app:terminal-view:0.118.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    // Native OpenGL MapLibre for broad Android GPU compatibility; OpenFreeMap needs no paid key.
    implementation("org.maplibre.gl:android-sdk-opengl:13.7.1")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
