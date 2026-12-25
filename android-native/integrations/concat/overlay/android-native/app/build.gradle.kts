// SPDX-License-Identifier: AGPL-3.0-or-later
// Upstream's application module as a library of Aksara, always with the native engine.
import javax.inject.Inject

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

val concatVersion: String = Regex("""(?m)^version\s*=\s*"([^"]+)"""")
    .find(file("../../src/Cargo.toml").readText())!!.groupValues[1]

android {
    namespace = "app.concat.editor"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "29.0.13113456"
    defaultConfig {
        minSdk = 26
        buildConfigField("String", "VERSION_NAME", "\"$concatVersion\"")
        buildConfigField("String", "VERSION_CODE", "\"08b59d72\"")
        consumerProguardFiles("consumer-rules.pro")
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
        kotlin.srcDir("src/native/java")
    }
}

val onnxRuntimeAar = configurations.create("onnxRuntimeAar") { isTransitive = false }

dependencies {
    implementation(project(path=":look"))
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    // UniFFI's Kotlin calls the engine through JNA.
    implementation("net.java.dev.jna:jna:5.15.0@aar")
    // The engine links the ONNX Runtime that Aksara already packages.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.1")
    onnxRuntimeAar("com.microsoft.onnxruntime:onnxruntime-android:1.31.1@aar")
}

/** The Rust engine and its Kotlin bindings, built from this checkout's locked sources. */
abstract class ConcatEngine @Inject constructor(
    private val processes: ExecOperations,
    private val storage: FileSystemOperations,
) : DefaultTask() {
    /** The same engine, already built from these inputs by CI; see `ci/native_engines.py`. */
    @get:Optional
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val prebuilt: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val script: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val crates: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val workspace: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val onnxRuntime: ConfigurableFileCollection

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:OutputDirectory
    abstract val libraries: DirectoryProperty

    @get:OutputDirectory
    abstract val bindings: DirectoryProperty

    @TaskAction
    fun build() {
        if (prebuilt.isPresent) {
            val engine = prebuilt.get().asFile
            for (abi in abis.get()) require(engine.resolve("jniLibs/$abi/libconcat_mobile.so").isFile) { "No built engine for $abi in $engine" }
            storage.sync { from(engine.resolve("jniLibs")) { abis.get().forEach { include("$it/**") } }; into(libraries) }
            storage.sync { from(engine.resolve("kotlin")); into(bindings) }
            return
        }
        processes.exec {
            commandLine(
                "bash", script.get().asFile.path, ndk.get().asFile.path, onnxRuntime.singleFile.path,
                libraries.get().asFile.path, bindings.get().asFile.path, *abis.get().toTypedArray(),
            )
        }
    }
}

val concatEngine = tasks.register<ConcatEngine>("concatEngine") {
    script.set(layout.projectDirectory.file("../build-engine.sh"))
    crates.set(layout.projectDirectory.dir("../../src/crates"))
    workspace.from(layout.projectDirectory.files("../../src/Cargo.toml", "../../src/Cargo.lock"))
    onnxRuntime.from(onnxRuntimeAar)
    prebuilt.set(layout.dir(providers.gradleProperty("aksaraConcatEngine").map(::File)))
    // Phones are arm64. The debug build that CI opens on an emulator also carries the engine for it; nothing distributed does.
    val emulator = providers.gradleProperty("aksaraEmulatorAbi").orNull == "true" && !providers.gradleProperty("aksaraTestBuildType").isPresent
    val both = listOf("arm64-v8a") + if (emulator) listOf("x86_64") else emptyList()
    abis.set(providers.gradleProperty("aksaraEngineAbi").map { listOf(it) }.orElse(both))
    ndk.set(androidComponents.sdkComponents.ndkDirectory)
    libraries.set(layout.buildDirectory.dir("generated/concatEngine/jniLibs"))
    bindings.set(layout.buildDirectory.dir("generated/concatEngine/kotlin"))
}

// The app's words: the same locale files the desktop reads
// (src/crates/concat/locales), turned into Android string resources at
// build time, so both apps speak the same 27 languages from one set of
// translations. A key `area.name` is R.string.area_name; `{0}` is the first
// argument of getString/stringResource. Only the keys the Kotlin asks for
// are written. Android then does the rest: the phone's language picks the
// file, and right-to-left languages lay out mirrored. The names are prefixed
// because every library in the APK shares one resource table.
abstract class ConcatLocales : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val locales: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val kotlin: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    // Android's resource folders take the old codes for Hebrew and
    // Indonesian on every version; the scripts of Chinese name the files
    // so that Hong Kong and Macau find Traditional too.
    private fun qualifier(code: String): String = when (code) {
        "en" -> "values"
        "he" -> "values-iw"
        "id" -> "values-in"
        "zh-Hans" -> "values-b+zh+Hans"
        "zh-TW" -> "values-b+zh+Hant"
        else -> if ('-' in code) "values-b+" + code.replace('-', '+') else "values-$code"
    }

    /** A modified build may not carry the upstream name; "Concat Hub" is still their service. */
    private fun renamed(text: String) = text
        .replace("github.com/jub0t/concat", "github.com/AksaraAgenticAI/MigrationAksaraCode")
        .replace(Regex("""\bConcat\b(?! Hub)"""), "Editor")

    private fun xml(text: String, formatted: Boolean): String {
        var out = text
            .replace("\\", "\\\\")
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("'", "\\'").replace("\"", "\\\"")
            .replace("\n", "\\n")
        if (formatted) {
            out = out.replace("%", "%%")
            out = Regex("""\{(\d+)\}""").replace(out) { "%${it.groupValues[1].toInt() + 1}\$s" }
        }
        if (out.startsWith("@") || out.startsWith("?")) out = "\\" + out
        return out
    }

    @TaskAction
    fun run() {
        val wanted = sortedSetOf<String>()
        val ref = Regex("""R\.string\.concat_([a-z][A-Za-z0-9]*(?:_[a-z][A-Za-z0-9]*)+)""")
        kotlin.asFileTree.matching { include("**/*.kt") }.forEach { file ->
            ref.findAll(file.readText()).forEach { wanted += it.groupValues[1].replace('_', '.') }
        }
        val slurper = groovy.json.JsonSlurper()
        val dir = locales.get().asFile
        val files = dir.listFiles { f -> f.extension == "json" }!!.sortedBy { it.nameWithoutExtension }
        @Suppress("UNCHECKED_CAST")
        val english = slurper.parse(dir.resolve("en.json")) as Map<String, Any>
        val missing = wanted.filter { english[it] !is String }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "no English for ${missing.joinToString()}: add it to src/crates/concat/locales/en.json " +
                    "and run scripts/locales.py"
            )
        }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val languages = mutableListOf<Pair<String, String>>()
        for (file in files) {
            val code = file.nameWithoutExtension
            @Suppress("UNCHECKED_CAST")
            val data = slurper.parse(file) as Map<String, Any>
            @Suppress("UNCHECKED_CAST")
            val name = ((data["_"] as? Map<String, Any>)?.get("name") as? String) ?: code
            languages += code to name
            val body = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- Made from src/crates/concat/locales/$code.json by the concatLocales task: edit that file. -->\n<resources>\n")
            for (key in wanted) {
                val value = renamed(data[key] as? String ?: continue)
                val formatted = Regex("""\{\d+\}""").containsMatchIn(english[key] as String)
                val attr = if (formatted) "" else " formatted=\"false\""
                body.append("    <string name=\"concat_${key.replace('.', '_')}\"$attr>${xml(value, formatted)}</string>\n")
            }
            body.append("</resources>\n")
            out.resolve(qualifier(code)).apply { mkdirs() }.resolve("strings.xml").writeText(body.toString())
        }
        // The languages, as the picker in Settings lists them: each in its
        // own words, English first.
        val ordered = languages.sortedBy { if (it.first == "en") "" else it.first }
        val list = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n    <string-array name=\"concat_language_tags\" translatable=\"false\">\n")
        ordered.forEach { list.append("        <item>${it.first}</item>\n") }
        list.append("    </string-array>\n    <string-array name=\"concat_language_names\" translatable=\"false\">\n")
        ordered.forEach { list.append("        <item>${xml(it.second, false)}</item>\n") }
        list.append("    </string-array>\n</resources>\n")
        out.resolve("values").resolve("languages.xml").writeText(list.toString())
    }
}

val concatLocales = tasks.register<ConcatLocales>("concatLocales") {
    locales.set(layout.projectDirectory.dir("../../src/crates/concat/locales"))
    kotlin.from(layout.projectDirectory.dir("src/main/java"), layout.projectDirectory.dir("src/native/java"))
    outputDir.set(layout.buildDirectory.dir("generated/concatLocales/res"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(concatLocales, ConcatLocales::outputDir)
        variant.sources.jniLibs?.addGeneratedSourceDirectory(concatEngine, ConcatEngine::libraries)
        variant.sources.kotlin?.addGeneratedSourceDirectory(concatEngine, ConcatEngine::bindings)
    }
}
