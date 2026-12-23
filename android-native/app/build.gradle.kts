import java.io.File as IoFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.mozilla.rust-android-gradle.rust-android") version "0.9.6"
}
// Studio V3 is Cloud-only.
// Standalone Android: reject legacy website rollback explicitly.
require(providers.gradleProperty("aksaraDedicatedGateway").orNull?.toBooleanStrict() != false) { "Aksara requires its dedicated gateway." }
require(providers.gradleProperty("aksaraNativeCore").orNull?.toBooleanStrict() != false) { "Aksara requires Native Core." }
val dedicatedGatewayOrigin = "https://aksara-native-gateway.netlify.app"
fun quotedBuildConfig(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
// Public OAuth client identifiers only. Never include a client secret in the APK.
val connectorGitHubClientId = providers.gradleProperty("connectorGitHubClientId").orElse(providers.environmentVariable("AKSARA_GITHUB_MCP_CLIENT_ID")).getOrElse("")
val connectorGoogleClientId = providers.gradleProperty("connectorGoogleClientId").orElse(providers.environmentVariable("AKSARA_GOOGLE_MCP_ANDROID_CLIENT_ID")).getOrElse("")
// Cortex (Ubuntu ARM64) is the application. The Kali/PRoot build is a legacy opt-out:
// -PenableCortexPreview=false.
val enableCortexPreview = providers.gradleProperty("enableCortexPreview").orNull?.toBooleanStrict() ?: true
// Runtime included by default; model weights remain explicitly downloaded by the user.
val enableLocalGenerative = providers.gradleProperty("aksaraLocalGenerative").orNull != "false"
// The distributed application downloads the workstation; false embeds the archive in the APK.
val cortexBasic = enableCortexPreview && (providers.gradleProperty("aksaraCortexBasic").orNull?.toBooleanStrict() ?: true)
val enableLinuxPreview = providers.gradleProperty("enableLinuxPreview").orNull == "true"
// Compatibility research only; Android target 36 enforces W^X app-data execution.
// This probe is NOT a supported Linux delivery until on-device PRoot exec is solved.
val enableLinuxModernProbe = providers.gradleProperty("enableLinuxModernProbe").orNull == "true"
require(!enableCortexPreview || !enableLinuxPreview) { "Cortex and legacy PRoot preview are mutually exclusive" }
require(!enableLinuxModernProbe || enableLinuxPreview) {
    "Modern Linux compatibility probe must be isolated from production build"
}
// One permanent production identity. Development builds install beside it and can never replace it.
val productionApplicationId = "io.renaissance"
// Cortex payloads are ARM64-only. x86_64 is added for UI tests on an emulator, never for distribution.
val emulatorTestAbi = providers.gradleProperty("aksaraEmulatorAbi").orNull == "true"
val nativeAbis = if ((enableCortexPreview || enableLinuxPreview) && !emulatorTestAbi) listOf("arm64-v8a") else listOf("arm64-v8a", "x86_64")
// Owner decision: production releases are not minified. aksaraMinify is a local experiment that no workflow uses.
// -PaksaraTestBuildType=benchmark (minified) or release runs src/deviceTest against that build.
val deviceTestBuildType = providers.gradleProperty("aksaraTestBuildType").orNull
require(deviceTestBuildType in setOf(null, "benchmark", "release")) { "aksaraTestBuildType must be benchmark or release" }
val minifyRelease = providers.gradleProperty("aksaraMinify").orNull == "true"
// Local, checked-in owner-approved artwork; no favicon download or runtime network dependency.
val humanisticArtworkArchive = rootProject.file("artwork/humanistic-android-resources.zip")
val humanisticArtworkOutput = layout.buildDirectory.dir("generated/humanisticArtwork/res")
val bundleHumanisticArtwork = tasks.register<org.gradle.api.tasks.Sync>("bundleHumanisticArtwork") {
    from(zipTree(humanisticArtworkArchive))
    into(humanisticArtworkOutput)
}
tasks.named("preBuild").configure { dependsOn(bundleHumanisticArtwork) }

// E5-Small is shipped inside the APK. Artifacts are fetched only by the build,
// pinned to an immutable upstream revision and SHA-256 verified before packaging.
val malayTranslationAssets = layout.buildDirectory.dir("generated/malayTranslation/assets")
val prepareMalayTranslationAssets = tasks.register<Exec>("prepareMalayTranslationAssets") {
    val script = rootProject.file("tools/bundle_malay_translation.py")
    val pins = rootProject.file("tools/malay-translation-models.json")
    inputs.files(script, pins)
    outputs.dir(malayTranslationAssets)
    commandLine("python3", script.absolutePath, "--pins", pins.absolutePath, "--output", malayTranslationAssets.get().asFile.absolutePath)
}
tasks.named("preBuild").configure { dependsOn(prepareMalayTranslationAssets) }

val e5SmallAssetsOutput = layout.buildDirectory.dir("generated/e5Small/assets")
val prepareE5SmallAssets = tasks.register("prepareE5SmallAssets") {
    val output = e5SmallAssetsOutput.get().asFile
    outputs.dir(output)
    inputs.property("e5Revision", "ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3")
    inputs.property("e5ModelSha256", "4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0")
    inputs.property("e5TokenizerSha256", "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39")
    doLast {
        fun sha256(file: IoFile): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
        val artifacts = listOf(
            Triple(
                "e5-small/model_O4.onnx",
                "https://huggingface.co/intfloat/multilingual-e5-small/resolve/ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3/onnx/model_O4.onnx",
                "4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0"
            ),
            Triple(
                "e5-small/tokenizer.json",
                "https://huggingface.co/intfloat/multilingual-e5-small/resolve/ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3/onnx/tokenizer.json",
                "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"
            )
        )
        artifacts.forEach { (relativePath, url, expectedHash) ->
            val destination = output.resolve(relativePath)
            destination.parentFile.mkdirs()
            if (destination.isFile && sha256(destination) == expectedHash) return@forEach
            val temporary = IoFile(destination.parentFile, destination.name + ".partial")
            temporary.delete()
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.apply {
                    connectTimeout = 30_000
                    readTimeout = 180_000
                    useCaches = false
                }
                try {
                    connection.instanceFollowRedirects = true
                    connection.getInputStream().use { input ->
                        temporary.outputStream().buffered().use { target -> input.copyTo(target, 1024 * 1024) }
                    }
                } finally {
                    connection.disconnect()
                }
                check(sha256(temporary) == expectedHash) {
                    "E5-Small build asset checksum mismatch: $relativePath"
                }
                check(temporary.renameTo(destination)) {
                    "Unable to publish verified E5-Small build asset: $relativePath"
                }
            } finally {
                temporary.delete()
            }
        }
    }
}

// Small camera neural model: immutable upstream revision + mandatory content hash.
// This is a separate generated asset; the E5 text embedding model is not changed.
val cameraNeuralAssets = layout.buildDirectory.dir("generated/cameraNeural/assets")
val prepareCameraNeuralAssets = tasks.register("prepareCameraNeuralAssets") {
    val expected = "85f36ff88cc504a24af5e0602148bc56a8aa09a58eca8c0da2756f3e8186035e"
    val revision = "395472c4b6b92f788357237983d83fd913cfe7e3"
    val output = cameraNeuralAssets.get().asFile.resolve("camera-neural/super-resolution-10.onnx")
    inputs.property("revision", revision)
    inputs.property("sha256", expected)
    outputs.file(output)
    doLast {
        fun sha(file: IoFile) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        output.parentFile.mkdirs()
        if (!output.isFile || output.length() !in 1L..1_048_576L || sha(output) != expected) {
            val tmp = IoFile(output.parentFile, output.name + ".partial")
            try {
                val conn = URL("https://huggingface.co/onnxmodelzoo/super-resolution-10/resolve/$revision/super-resolution-10.onnx").openConnection() as HttpURLConnection
                conn.connectTimeout = 30_000
                conn.readTimeout = 60_000
                conn.instanceFollowRedirects = true
                try {
                    conn.inputStream.use { input ->
                        val data = input.readNBytes(1_048_577)
                        check(data.size in 1..1_048_576) { "Unexpected camera model size" }
                        tmp.writeBytes(data)
                    }
                } finally { conn.disconnect() }
                check(sha(tmp) == expected) { "Camera neural model checksum mismatch" }
                Files.move(tmp.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { tmp.delete() }
        }
    }
}

val prepareCameraObjectModel = tasks.register("prepareCameraObjectModel") {
    val expected = "0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb"
    val output = cameraNeuralAssets.get().asFile.resolve("camera-neural/efficientdet-lite0-int8.tflite")
    inputs.property("sha256", expected)
    outputs.file(output)
    doLast {
        fun sha(file: IoFile) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
        output.parentFile.mkdirs()
        if (!output.isFile || output.length() != 4_602_795L || sha(output) != expected) {
            val tmp = IoFile(output.parentFile, output.name + ".partial")
            try {
                val conn = URL("https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite").openConnection() as HttpURLConnection
                conn.connectTimeout = 30_000
                conn.readTimeout = 120_000
                try {
                    val data = conn.inputStream.use { it.readNBytes(4_602_796) }
                    check(data.size == 4_602_795) { "Object model size mismatch" }
                    tmp.writeBytes(data)
                } finally { conn.disconnect() }
                check(sha(tmp) == expected) { "Object model checksum mismatch" }
                Files.move(tmp.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { tmp.delete() }
        }
    }
}

val prepareCameraEsrgan = tasks.register("prepareCameraEsrgan") {
    val revision = "fe119b62b7cb27c3fa5fd3d992122f8e5a3a52c4"
    val expected = "bea98dff749104082449888501454b85a05ace135c89249599caec7ef2dace23"
    val output = cameraNeuralAssets.get().asFile.resolve("camera-neural/Real-ESRGAN-General-x4v3.onnx")
    inputs.property("revision", revision)
    inputs.property("sha256", expected)
    outputs.file(output)
    doLast {
        fun sha(file: IoFile) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
        output.parentFile.mkdirs()
        if (!output.isFile || output.length() !in 1L..8_388_608L || sha(output) != expected) {
            val tmp = IoFile(output.parentFile, output.name + ".partial")
            try {
                val conn = URL("https://huggingface.co/qualcomm/Real-ESRGAN-General-x4v3/resolve/$revision/Real-ESRGAN-General-x4v3.onnx").openConnection() as HttpURLConnection
                conn.connectTimeout = 30_000
                conn.readTimeout = 120_000
                conn.instanceFollowRedirects = true
                try {
                    val data = conn.inputStream.use { it.readNBytes(8_388_609) }
                    check(data.size in 1..8_388_608) { "ESRGAN model size mismatch" }
                    tmp.writeBytes(data)
                } finally { conn.disconnect() }
                check(sha(tmp) == expected) { "ESRGAN model checksum mismatch" }
                Files.move(tmp.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { tmp.delete() }
        }
    }
}

// Independent camera RAW native library; does not modify the existing Termux ndk-build target.
val cameraAcceleratorJni = layout.buildDirectory.dir("generated/cameraAccelerator/jniLibs")
val cameraAcceleratorAssets = layout.buildDirectory.dir("generated/cameraAccelerator/assets")
val cameraRawJni = layout.buildDirectory.dir("generated/cameraRaw/jniLibs")
val cameraRawAssets = layout.buildDirectory.dir("generated/cameraRaw/assets")
val cameraRawCache = layout.buildDirectory.dir("intermediates/cameraRaw")
val prepareCameraDepthModel = tasks.register("prepareCameraDepthModel") {
    val revision = "bedc26a908ca81b9dea0eec00897b710d7fb4b3c"
    val expected = "fcd4fe05c792a3c2dd455618e69a9b2ec123b51c20125398b7dd2c03f916cbda"
    val output = cameraNeuralAssets.get().asFile.resolve("camera-neural/Depth-Anything-V2.onnx")
    inputs.property("revision", revision)
    inputs.property("sha256", expected)
    outputs.file(output)
    doLast {
        fun sha(file: IoFile): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(1024*1024)
                while (true) {
                    val size = input.read(buf)
                    if (size < 0) break
                    digest.update(buf,0,size)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        output.parentFile.mkdirs()
        if (!output.isFile || output.length() !in 1L..110_000_000L || sha(output) != expected) {
            val tmp = IoFile(output.parentFile,output.name+".partial")
            try {
                val conn = URL("https://huggingface.co/qualcomm/Depth-Anything-V2/resolve/$revision/Depth-Anything-V2.onnx").openConnection() as HttpURLConnection
                conn.connectTimeout = 30_000
                conn.readTimeout = 120_000
                conn.instanceFollowRedirects = true
                try {
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(1024*1024)
                            var total = 0L
                            while (true) {
                                val size = input.read(buf)
                                if (size < 0) break
                                total += size
                                check(total <= 110_000_000L) { "Depth model too large" }
                                out.write(buf,0,size)
                            }
                        }
                    }
                } finally { conn.disconnect() }
                check(sha(tmp)==expected) { "Depth model checksum mismatch" }
                Files.move(tmp.toPath(),output.toPath(),StandardCopyOption.REPLACE_EXISTING)
            } finally { tmp.delete() }
        }
    }
}

android {
    externalNativeBuild {
        ndkBuild {
            path = file("src/main/jni/termux/Android.mk")
        }
    }
    ndkVersion = "29.0.13113456"
    namespace = "my.aksara.nativeapp"
    compileSdk = 36
    defaultConfig {
        if (enableLinuxPreview || enableCortexPreview) {
            ndk { abiFilters.addAll(nativeAbis) }
        }
        applicationId = productionApplicationId
        minSdk = 31
        // SDK 28 is required by the *unmerged, sideload-only* rootless
        // Linux preview to exec package binaries from app-private storage.
        // Do not use this configuration for production/Play Store releases.
        targetSdk = when {
            enableLinuxModernProbe -> 36
            enableLinuxPreview -> 28
            else -> 35
        }
        versionCode = 5 // Development builds only; a release must supply its own (see onVariants).
        versionName = if (enableCortexPreview) "Aksara-Beta-Cortex-Engine" else "Aksara-Beta-Kali-Linux"
        buildConfigField("boolean", "CORTEX_PREVIEW", enableCortexPreview.toString())
        buildConfigField("String", "BUILD_RUN_NUMBER", quotedBuildConfig(providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }.orEmpty()))
        buildConfigField("String", "GITHUB_MCP_CLIENT_ID", quotedBuildConfig(connectorGitHubClientId))
        buildConfigField("String", "GOOGLE_MCP_ANDROID_CLIENT_ID", quotedBuildConfig(connectorGoogleClientId))
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_ORIGIN", quotedBuildConfig(dedicatedGatewayOrigin))
        buildConfigField("String", "NATIVE_API_ORIGIN", quotedBuildConfig(dedicatedGatewayOrigin))
        buildConfigField("String", "WEB_REFERENCE_COMMIT", "\"f482b8ed393fe0eb4277ae3eaf3938f1593489c4\"")
        // Only display a source commit when CI supplies a verified 40-hex PR head.
        // An ordinary local build leaves this unknown; never imply APK matches GitHub.
        val sourceSha = providers.environmentVariable("AKSARA_PREVIEW_HEAD_SHA").orNull
            ?.takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) } ?: ""
        buildConfigField("String", "SOURCE_COMMIT_SHA", "\"$sourceSha\"")
    }
    buildTypes {
        getByName("debug") { applicationIdSuffix = ".dev" }
        // Packaged unsigned. The trusted release workflow signs it, or publishes nothing.
        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = minifyRelease
            isShrinkResources = minifyRelease
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            // Capture ART profiles before R8 obfuscates benchmark classes.
            isMinifyEnabled = providers.gradleProperty("aksaraGenerateBaseline").orNull != "true"
            isShrinkResources = isMinifyEnabled
            if (deviceTestBuildType != null) proguardFile("proguard-test-rules.pro")
        }
    }
    sourceSets.getByName("androidTest").java.srcDir("src/deviceTest/java")
    if (deviceTestBuildType != null) {
        testBuildType = deviceTestBuildType
        // The other instrumented tests need the debug-only host activity.
        sourceSets.getByName("androidTest").java.setSrcDirs(listOf("src/deviceTest/java"))
        sourceSets.getByName("androidTest").kotlin.setSrcDirs(listOf("src/deviceTest/java"))
    }
    sourceSets.getByName("main").res.srcDir(humanisticArtworkOutput)
    sourceSets.getByName("main").assets.srcDir(e5SmallAssetsOutput)
    sourceSets.getByName("main").assets.srcDir(malayTranslationAssets)
    sourceSets.getByName("main").assets.srcDir(cameraNeuralAssets)
    sourceSets.getByName("main").assets.srcDir(cameraRawAssets)
    sourceSets.getByName("main").jniLibs.srcDir(cameraRawJni)
    sourceSets.getByName("main").jniLibs.srcDir(cameraAcceleratorJni)
    sourceSets.getByName("main").assets.srcDir(cameraAcceleratorAssets)
    sourceSets.getByName("main").apply {
        java.srcDir(if (enableCortexPreview) "src/cortex/java" else "src/noCortex/java")
        java.srcDir(if (enableLocalGenerative) "src/localGenerative/java" else "src/noLocalGenerative/java")
        if (enableCortexPreview) {
            java.srcDir("build/generated/cortex/java")
            assets.srcDir("build/generated/cortex/assets")
            jniLibs.srcDir("build/generated/cortex/jniLibs")
        }
    }
    if (enableCortexPreview) {
        sourceSets.getByName("main").assets.srcDir("src/cortex/assets")
        sourceSets.getByName("test").java.srcDir("src/cortexTest/java")
        androidResources.noCompress += listOf("zst", "gz", "tgz", "gpg")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { animationsDisabled = true }
    packaging {
        jniLibs.useLegacyPackaging = true
        // Prefer the locally rebuilt Termux PTY library over the legacy 4 KB JitPack copy.
        jniLibs.pickFirsts += setOf("**/libtermux.so")
        jniLibs.keepDebugSymbols += setOf("**/libaksara_proot*.so", "**/libcortex-exec.so", "**/libcortex-pty.so")
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}
if (enableCortexPreview) {
    val verifyCortexPayload = tasks.register("verifyCortexPayload") {
        val assets = file("build/generated/cortex/assets")
        val online = cortexBasic
        doLast {
            val embedded = assets.resolve("bootstrap-arm64.tar.zst").isFile
            val descriptor = assets.resolve("workstation-download.json").isFile
            check(if (online) descriptor && !embedded else embedded && !descriptor) {
                "Cortex payload is not prepared. Run: bash android-native/ci/prepare_cortex_online.sh"
            }
        }
    }
    tasks.named("preBuild").configure { dependsOn(verifyCortexPayload) }
}
androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    val releaseVersionCode = providers.environmentVariable("AKSARA_VERSION_CODE").map { value ->
        requireNotNull(value.toIntOrNull()?.takeIf { it > 0 }) { "AKSARA_VERSION_CODE must be a positive integer" }
    }.orElse(providers.provider { error("A release build needs AKSARA_VERSION_CODE") })
    variant.outputs.forEach { it.versionCode.set(releaseVersionCode) }
}
val prepareCameraRaw = tasks.register<Exec>("prepareCameraRaw") {
    val script = rootProject.file("tools/build_camera_raw.py")
    val bridge = project.file("src/main/jni/camera/CameraRawBridge.cpp")
    val ndk = androidComponents.sdkComponents.ndkDirectory
    val abis = nativeAbis.joinToString(",")
    inputs.files(script, bridge)
    inputs.property("abiList", abis)
    inputs.property("libRawVersion", "0.21.5")
    inputs.property("ndkVersion", "29.0.13113456")
    outputs.dir(cameraRawJni)
    outputs.dir(cameraRawAssets)
    doFirst {
        commandLine("python3", script.absolutePath, "--ndk", ndk.get().asFile.absolutePath,
            "--cache", cameraRawCache.get().asFile.absolutePath, "--jni", cameraRawJni.get().asFile.absolutePath,
            "--assets", cameraRawAssets.get().asFile.absolutePath, "--bridge", bridge.absolutePath, "--abis", abis)
    }
}
val prepareCameraAccelerators = tasks.register<Exec>("prepareCameraAccelerators") {
    val script = rootProject.file("tools/build_camera_accelerators.py")
    val sources = project.file("src/main/jni/camera_accelerator")
    val ndk = androidComponents.sdkComponents.ndkDirectory
    val abis = nativeAbis.joinToString(",")
    inputs.file(script)
    inputs.dir(sources)
    inputs.property("abis", abis)
    inputs.property("ndkVersion", "29.0.13113456")
    outputs.dir(cameraAcceleratorJni)
    outputs.dir(cameraAcceleratorAssets)
    doFirst {
        commandLine("python3",script.absolutePath,"--ndk",ndk.get().asFile.absolutePath,
            "--cache",layout.buildDirectory.dir("intermediates/cameraAccelerator").get().asFile.absolutePath,
            "--jni",cameraAcceleratorJni.get().asFile.absolutePath,"--assets",cameraAcceleratorAssets.get().asFile.absolutePath,
            "--sources",sources.absolutePath,"--abis",abis)
    }
}
tasks.named("preBuild").configure { dependsOn(prepareE5SmallAssets, prepareCameraNeuralAssets, prepareCameraObjectModel, prepareCameraEsrgan, prepareCameraRaw, prepareCameraAccelerators, prepareCameraDepthModel) }

cargo {
    module = "src/main/rust"
    libname = "aksara_hf_tokenizer"
    prebuiltToolchains = true
    targets = if (emulatorTestAbi) listOf("arm64", "x86_64") else listOf("arm64")
    profile = "release"
}

// The Rust Android plugin exposes cargoBuild but does not automatically attach it
// to Android application compilation in this project configuration. Ensure JNI is
// built before Java/Kotlin compile so the generated ARM64 .so is merged into APK.
tasks.whenTaskAdded {
    // The merge must also wait, or it packages whatever an earlier build left behind.
    if (name.matches(Regex("(javaPreCompile|merge)(Debug|Release|Benchmark)(JniLibFolders)?"))) {
        dependsOn("cargoBuild")
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation("androidx.webkit:webkit:1.12.1")
    // Bundled Latin-script OCR; no dynamic model download required.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.duckduckgo.translatekit:translate-kit-android:0.4.2")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.metrics:metrics-performance:1.0.0")
    implementation(project(":engine:runtime"))
    implementation(project(":engine:knowledge-graph"))
    implementation(project(":engine:speech-local"))
    if (enableLocalGenerative) implementation(project(":engine:local-inference"))
    implementation(project(":engine:voice"))
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom); androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("androidx.camera:camera-video:1.5.3")
    implementation("androidx.camera:camera-extensions:1.5.3")
    implementation("androidx.camera.media3:media3-effect:1.0.0-alpha04")
    // Built-in offline computer vision; lazily initialize native OpenCV only on explicit processing.
    implementation("org.opencv:opencv:4.12.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.32")
    implementation("com.google.ar:core:1.51.0")
    implementation("com.google.zxing:core:3.5.4")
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
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    // Lazy, CPU-first local embedding inference. Pinned E5-Small model/tokenizer are packaged as generated APK assets.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.1")
    // Hugging Face tokenizers are compiled from pinned Rust sources for Android ARM64.
    // The linker enforces 16 KB ELF page alignment; tokenizer.json stays in app-private storage.
    // Shared native media stack: one ExoPlayer engine for music/video and Transformer for local edits.
    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-transformer:$media3Version")
    implementation("androidx.media3:media3-effect:$media3Version")
    implementation("dev.chrisbanes.haze:haze:1.5.4")
    // Official Termux PTY/native terminal renderer; no external Termux app needed.
    implementation("com.termux.termux-app:terminal-view:0.118.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    // Native OpenGL MapLibre for broad Android GPU compatibility; OpenFreeMap needs no paid key.
    implementation("org.maplibre.gl:android-sdk-opengl:13.7.1")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:inline-parser:4.6.2")
    implementation("io.noties.markwon:ext-latex:4.6.2")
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

