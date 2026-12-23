import java.io.File as IoFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    // An APK has one Hilt root. AksaraApplication is it, for Mochy, whose process alone builds anything with it.
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}
// Studio V3 is Cloud-only.
// Standalone Android: reject legacy website rollback explicitly.
require(providers.gradleProperty("aksaraDedicatedGateway").orNull?.toBooleanStrict() != false) { "Aksara requires its dedicated gateway." }
require(providers.gradleProperty("aksaraNativeCore").orNull?.toBooleanStrict() != false) { "Aksara requires Native Core." }
val dedicatedGatewayOrigin = "https://aksara-native-gateway.netlify.app"
fun quotedBuildConfig(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
// Public OAuth client identifiers only. Never include a client secret in the APK.
val connectorGitHubClientId = providers.gradleProperty("connectorGitHubClientId").orElse(providers.environmentVariable("AKSARA_GITHUB_MCP_CLIENT_ID")).getOrElse("")
// The distributed application downloads the workstation; false embeds the archive in the APK.
val cortexBasic = providers.gradleProperty("aksaraCortexBasic").orNull?.toBooleanStrict() ?: true
// One permanent production identity. Development builds install beside it and can never replace it.
val releaseIdentity = groovy.json.JsonSlurper().parseText(providers.fileContents(
    rootProject.layout.projectDirectory.file("../contracts/aksara-release.json")).asText.get()) as Map<String, Any>
val productionApplicationId = releaseIdentity.getValue("applicationId").toString()
// Cortex payloads are ARM64-only. x86_64 is added for UI tests on an emulator, never for distribution.
val emulatorTestAbi = providers.gradleProperty("aksaraEmulatorAbi").orNull == "true"
val nativeAbis = listOf("arm64-v8a") + if (emulatorTestAbi) listOf("x86_64") else emptyList()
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
val ocrAssets = layout.buildDirectory.dir("generated/ocr/assets")
val prepareOcrAssets = tasks.register("prepareOcrAssets") {
    // tesseract-ocr/tessdata_fast 4.1.0, Apache-2.0.
    val models = mapOf(
        "eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        "msa.traineddata" to "e41a3e5febfec50c90371eb1cbb17a48b10cad387900e3420b1f134c1b766cba")
    inputs.property("models", models)
    outputs.dir(ocrAssets)
    val target = ocrAssets.map { it.dir("tessdata").asFile }
    doLast {
        val dir = target.get().apply { mkdirs() }
        val manifest = StringBuilder()
        models.forEach { (name, sha) ->
            val file = dir.resolve(name)
            val url = URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/$name")
            fun save() = url.openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
            // One dropped connection must not fail a build; the checksum below still decides.
            runCatching { save() }.getOrElse { Thread.sleep(5000); save() }
            val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
            check(digest == sha) { "Checksum mismatch: $name" }
            manifest.append("$name\t${file.length()}\t$sha\n")
        }
        dir.resolve("manifest.tsv").writeText(manifest.toString())
    }
}
tasks.named("preBuild").configure { dependsOn(prepareOcrAssets) }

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

val rustTokenizerJni = layout.buildDirectory.dir("generated/rustTokenizer/jniLibs")
android {
    externalNativeBuild {
        ndkBuild {
            path = file("src/main/jni/termux/Android.mk")
        }
    }
    ndkVersion = "29.0.13113456"
    namespace = "my.aksara.nativeapp"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        ndk { abiFilters.addAll(nativeAbis) }
        applicationId = productionApplicationId
        minSdk = 31
        targetSdk = 35
        versionCode = 5 // Development builds only; a release must supply its own (see onVariants).
        versionName = "Aksara-Beta-Cortex-Engine"
        buildConfigField("String", "BUILD_RUN_NUMBER", quotedBuildConfig(providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }.orEmpty()))
        mapOf("RELEASE_PRODUCT" to "product", "RELEASE_NAME" to "releaseName", "RELEASE_APPLICATION_ID" to "applicationId",
            "RELEASE_REPOSITORY" to "repository", "RELEASE_METADATA_ASSET" to "metadataAsset",
            "RELEASE_CERTIFICATE_SHA256" to "certificateSha256").forEach { (field, key) ->
            buildConfigField("String", field, quotedBuildConfig(releaseIdentity.getValue(key).toString()))
        }
        buildConfigField("String", "GITHUB_MCP_CLIENT_ID", quotedBuildConfig(connectorGitHubClientId))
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
    sourceSets.getByName("androidTest").kotlin.srcDir("src/deviceTest/java")
    if (deviceTestBuildType != null) {
        testBuildType = deviceTestBuildType
        // The other instrumented tests need the debug-only host activity.
        sourceSets.getByName("androidTest").java.setSrcDirs(listOf("src/deviceTest/java"))
        sourceSets.getByName("androidTest").kotlin.setSrcDirs(listOf("src/deviceTest/java"))
    }
    sourceSets.getByName("main").jniLibs.srcDir(rustTokenizerJni.get().asFile)
    sourceSets.getByName("main").res.srcDir(humanisticArtworkOutput.get().asFile)
    sourceSets.getByName("main").assets.srcDir(e5SmallAssetsOutput.get().asFile)
    sourceSets.getByName("main").assets.srcDir(malayTranslationAssets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(ocrAssets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(cameraNeuralAssets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(cameraRawAssets.get().asFile)
    sourceSets.getByName("main").jniLibs.srcDir(cameraRawJni.get().asFile)
    sourceSets.getByName("main").jniLibs.srcDir(cameraAcceleratorJni.get().asFile)
    sourceSets.getByName("main").assets.srcDir(cameraAcceleratorAssets.get().asFile)
    sourceSets.getByName("main").apply {
        java.srcDir("src/cortex/java"); kotlin.srcDir("src/cortex/java")
        java.srcDir("src/localGenerative/java"); kotlin.srcDir("src/localGenerative/java")
        assets.srcDir("src/cortex/assets")
        // Prepared by ci/prepare_cortex_online.sh.
        java.srcDir("build/generated/cortex/java"); kotlin.srcDir("build/generated/cortex/java")
        assets.srcDir("build/generated/cortex/assets")
        jniLibs.srcDir("build/generated/cortex/jniLibs")
    }
    sourceSets.getByName("test").java.srcDir("src/cortexTest/java")
    sourceSets.getByName("test").kotlin.srcDir("src/cortexTest/java")
    androidResources.noCompress += listOf("zst", "gz", "tgz", "gpg")
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { animationsDisabled = true }
    packaging {
        jniLibs.useLegacyPackaging = true
        // Prefer the locally rebuilt Termux PTY library over the legacy 4 KB JitPack copy.
        // OpenCV also brings libc++; the video engine's newer one from this NDK serves both.
        jniLibs.pickFirsts += setOf("**/libtermux.so", "**/libc++_shared.so")
        jniLibs.keepDebugSymbols += setOf("**/libcortex-exec.so", "**/libcortex-pty.so")
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/{AL2.0,LGPL2.1}",
            // Several of Mochy's libraries carry these; none is read at run time.
            "META-INF/CONTRIBUTORS.md", "META-INF/README.md", "META-INF/CHANGES", "META-INF/io.netty.versions.properties")
    }
}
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

// Hugging Face tokenizer bridge, built from the locked Rust sources for each packaged ABI.
val buildRustTokenizer = tasks.register<Exec>("buildRustTokenizer") {
    val crate = project.file("src/main/rust")
    val output = rustTokenizerJni.get().asFile
    val ndk = androidComponents.sdkComponents.ndkDirectory
    val targets = nativeAbis.map { if (it == "arm64-v8a") "aarch64-linux-android" else "x86_64-linux-android" }
    inputs.dir(crate.resolve("src"))
    inputs.files(crate.resolve("Cargo.toml"), crate.resolve("Cargo.lock"), crate.resolve(".cargo/config.toml"))
    inputs.property("ndkVersion", "29.0.13113456")
    inputs.property("targets", targets)
    outputs.dir(output)
    workingDir(crate)
    commandLine(listOf("cargo", "build", "--locked", "--release") + targets.flatMap { listOf("--target", it) })
    doFirst {
        val bin = ndk.get().asFile.resolve("toolchains/llvm/prebuilt").listFiles().orEmpty().single { it.isDirectory }.resolve("bin")
        targets.forEach { target ->
            val name = target.replace('-', '_')
            environment("CARGO_TARGET_${name.uppercase()}_LINKER", bin.resolve("${target}31-clang").path)
            environment("CC_$name", bin.resolve("${target}31-clang").path)
            environment("CXX_$name", bin.resolve("${target}31-clang++").path)
            environment("AR_$name", bin.resolve("llvm-ar").path)
        }
    }
    doLast {
        output.deleteRecursively()
        targets.forEach { target ->
            val abi = if (target.startsWith("aarch64")) "arm64-v8a" else "x86_64"
            val library = output.resolve("$abi/libaksara_hf_tokenizer.so")
            library.parentFile.mkdirs()
            crate.resolve("target/$target/release/libaksara_hf_tokenizer.so").copyTo(library)
        }
    }
}
tasks.named("preBuild").configure { dependsOn(buildRustTokenizer) }

// The runtime classpath resolves to Kotlin 2.5, whose metadata the reader bundled with Hilt 2.60.1 refuses.
configurations.configureEach {
    if (name.startsWith("hiltAnnotationProcessor")) resolutionStrategy.force("org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0")
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    // Offline Tesseract OCR (Apache-2.0) with packaged tessdata_fast models.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("com.duckduckgo.translatekit:translate-kit-android:0.4.2")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.metrics:metrics-performance:1.0.0")
    implementation(project(":engine:runtime"))
    implementation(project(":engine:knowledge-graph"))
    implementation(project(":engine:speech-local"))
    implementation(project(":engine:local-inference"))
    implementation(project(":engine:voice"))
    implementation(project(":warden:app"))
    implementation(project(":concat"))
    implementation(project(":newpipe:app"))
    implementation(project(":episteme:app"))
    implementation(project(":mochy:app"))
    implementation("com.google.dagger:hilt-android:2.60.1")
    ksp("com.google.dagger:hilt-android-compiler:2.60.1")
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom); androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("androidx.camera:camera-video:1.7.0")
    implementation("androidx.camera:camera-extensions:1.7.0")
    implementation("androidx.camera.media3:media3-effect:1.0.0-alpha04")
    // Built-in offline computer vision; lazily initialize native OpenCV only on explicit processing.
    implementation("org.opencv:opencv:4.12.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.32")
    implementation("com.google.zxing:core:3.5.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    // Lazy, CPU-first local embedding inference. Pinned E5-Small model/tokenizer are packaged as generated APK assets.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.1")
    // Hugging Face tokenizers are compiled from pinned Rust sources for Android ARM64.
    // The linker enforces 16 KB ELF page alignment; tokenizer.json stays in app-private storage.
    // Media3 Transformer and effects for local edits.
    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-transformer:$media3Version")
    implementation("androidx.media3:media3-effect:$media3Version")
    implementation("dev.chrisbanes.haze:haze:2.0.1")
    implementation("dev.chrisbanes.haze:haze-blur:2.0.1")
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
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // Certificates for the scripted TLS server of the chat journeys.
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:5.5.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

