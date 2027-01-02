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
// An explicit, owner-site Deploy Preview is a debug-only build input, never a
// production endpoint override or a general arbitrary-host credential recipient.
val netlifyPreviewGateway = providers.gradleProperty("aksaraNetlifyPreviewGateway").orNull?.also { origin ->
    require(origin.matches(Regex("https://deploy-preview-[1-9][0-9]{0,9}--aksara-native-gateway\\.netlify\\.app"))) {
        "aksaraNetlifyPreviewGateway must be an exact HTTPS Deploy Preview origin for aksara-native-gateway."
    }
}
val netlifyPreviewServer = providers.gradleProperty("aksaraNetlifyPreviewServer").orNull?.toBooleanStrict() ?: false
require(!netlifyPreviewServer || netlifyPreviewGateway != null) { "The preview Server route requires an explicit Netlify Deploy Preview." }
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
            // GitHub answers 503 for a minute at a time; wait it out. The checksum below still decides.
            for (wait in listOf(5L, 15L, 30L, 60L, 0L))
                if (runCatching { save() }.onFailure { if (wait == 0L) throw it }.isSuccess) break else Thread.sleep(wait * 1000)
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
        buildConfigField("boolean", "NETLIFY_PREVIEW_SERVER", "false")
        // Only display a source commit when CI supplies a verified 40-hex PR head.
        // An ordinary local build leaves this unknown; never imply APK matches GitHub.
        val sourceSha = providers.environmentVariable("AKSARA_PREVIEW_HEAD_SHA").orNull
            ?.takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) } ?: ""
        buildConfigField("String", "SOURCE_COMMIT_SHA", "\"$sourceSha\"")
    }
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".dev"
            netlifyPreviewGateway?.let {
                applicationIdSuffix = ".dev.preview"
                buildConfigField("String", "API_ORIGIN", quotedBuildConfig(it))
                buildConfigField("boolean", "NETLIFY_PREVIEW_SERVER", netlifyPreviewServer.toString())
            }
        }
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
        // Owner decision: 150 MB of code travels compressed, so every update is smaller to download. Android unpacks it
        // once while it installs.
        dex.useLegacyPackaging = true
        // Prefer the locally rebuilt Termux PTY library over the legacy 4 KB JitPack copy.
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
tasks.named("preBuild").configure { dependsOn(prepareE5SmallAssets) }

// The Open Source Journal shows what this very build contains. Components and their licences have one source,
// ci/license-rules.json, which the release ledger uses as well; the Android libraries are those that Gradle resolved.
abstract class OpenSourceInventory : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val rules: RegularFileProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val lists: DirectoryProperty
    @get:Input abstract val libraries: SetProperty<String>
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun write() {
        @Suppress("UNCHECKED_CAST")
        val known = groovy.json.JsonSlurper().parse(rules.get().asFile) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST") fun Any?.table() = this as Map<String, Map<String, Any?>>
        val target = output.get().asFile.resolve("open-source").apply { deleteRecursively(); mkdirs() }
        fun rows(name: String) = lists.get().asFile.resolve(name).readLines().drop(1).filter(String::isNotBlank).map { it.split('\t') }
        val ledger = rows("components.tsv").filter { it[0] == "APK" }
        val components = (known["components"].table() + known["on_request"].table()).values.mapNotNull { row ->
            @Suppress("UNCHECKED_CAST") val journal = row["journal"] as Map<String, String>? ?: return@mapNotNull null
            // The ledger names a work with what was packaged along: "Editor, from Concat".
            val packed = ledger.firstOrNull { it[1] == row["name"] || it[1].startsWith("${row["name"]}, ") }
            mapOf("name" to row["name"], "version" to row["version"], "licence" to row["licence"], "source" to row["source"],
                "files" to (packed?.get(4)?.toLong() ?: 0L), "bytes" to (packed?.get(5)?.toLong() ?: 0L)) + journal
        }
        // One form for every list: name, version, licence, where it belongs or comes from, and its address where one is stated.
        val counts = linkedMapOf<String, Int>()
        fun save(name: String, rows: List<List<String>>) {
            counts[name] = rows.size
            target.resolve("$name.tsv").writeText(rows.joinToString("") { it.joinToString("\t") + "\n" })
        }
        val read = rows("android-libraries.tsv").associate { it[0] to it[2] }
        @Suppress("UNCHECKED_CAST") val stated = (known["library_overrides"] as Map<String, String>).mapKeys { Regex(it.key) }
        val unread = mutableListOf<String>()
        save("libraries", libraries.get().sorted().map { id ->
            val name = id.substringBeforeLast(':')
            val licence = stated.entries.firstOrNull { it.key.matches(name) }?.value ?: read[name]
            if (licence == null) unread += name
            listOf(name, id.substringAfterLast(':'), licence.orEmpty(), "")
        })
        check(unread.isEmpty()) {
            "Read the licence of each of these libraries and add it to library_overrides in ci/license-rules.json:\n" + unread.joinToString("\n")
        }
        @Suppress("UNCHECKED_CAST")
        save("parts", (known["parts"] as List<Map<String, String>>).map { listOf(it.getValue("name"), "", it.getValue("licence"), it.getValue("inside"), it.getValue("source")) })
        save("modules", rows("embedded-native.tsv").map { listOf(it[1], it[2], it[3], it[0]) })
        save("ubuntu", rows("ubuntu-packages.tsv").map { listOf(it[0], it[1], it[3], "") })
        save("workstation", rows("workstation-packages.tsv").map { listOf(it[1], it[2], it[3], it[0]) })
        target.resolve("inventory.json").writeText(groovy.json.JsonOutput.toJson(mapOf("components" to components,
            "references" to known["references"], "examined" to known["examined"], "counts" to counts)))
    }
}
androidComponents.onVariants { variant ->
    val inventory = tasks.register<OpenSourceInventory>("${variant.name}OpenSourceInventory") {
        rules.set(rootProject.layout.projectDirectory.file("ci/license-rules.json"))
        lists.set(rootProject.layout.projectDirectory.dir("../docs/licenses"))
        libraries.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map { root ->
            val seen = linkedSetOf<org.gradle.api.artifacts.result.ResolvedComponentResult>()
            val left = ArrayDeque(listOf(root))
            while (left.isNotEmpty()) {
                val next = left.removeFirst()
                if (seen.add(next)) next.dependencies.forEach { if (it is org.gradle.api.artifacts.result.ResolvedDependencyResult) left.add(it.selected) }
            }
            seen.mapNotNull { (it.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier)?.let { id -> "${id.group}:${id.module}:${id.version}" } }.toSet()
        })
    }
    variant.sources.assets?.addGeneratedSourceDirectory(inventory, OpenSourceInventory::output)
}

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
    implementation(project(":look"))
    implementation(project(":warden:app"))
    implementation(project(":concat"))
    implementation(project(":newpipe:app"))
    implementation(project(":mochy:app"))
    implementation(project(":browser"))
    implementation("com.google.dagger:hilt-android:2.60.1")
    ksp("com.google.dagger:hilt-android-compiler:2.60.1")
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom); androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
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
    implementation("dev.chrisbanes.haze:haze:2.0.1")
    implementation("dev.chrisbanes.haze:haze-blur:2.0.1")
    // Official Termux PTY/native terminal renderer; no external Termux app needed.
    implementation("com.termux.termux-app:terminal-view:0.118.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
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

