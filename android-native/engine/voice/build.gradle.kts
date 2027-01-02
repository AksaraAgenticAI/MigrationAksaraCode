import java.net.URI
import java.security.MessageDigest

plugins { id("com.android.library") }
// Silero VAD 6.3 (MIT), 16 kHz. Measured against the detector of the speech recogniser in docs/VOICE_CHAT.md.
val speechDetectorAssets = layout.buildDirectory.dir("generated/speechDetector/assets")
val prepareSpeechDetector = tasks.register("prepareSpeechDetector") {
    val revision = "63d4a2a7bfce8cd9bb39ed8fa0afcb5236d73e01"
    val files = mapOf(
        "src/silero_vad/data/silero_vad_16k_op15.onnx" to "59892301a48e373121ff29ef512598b4e5ff7ebba1a461e05d490fb3c21b354b",
        "LICENSE" to "2e63e9a38b6e8fc0c7bc37ce174caca1862870856c6daf5697cfb785e925520b")
    val output = speechDetectorAssets.map { it.dir("speech/silero-vad") }
    inputs.property("revision", revision)
    inputs.property("files", files)
    outputs.dir(speechDetectorAssets)
    doLast {
        fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        files.forEach { (path, expected) ->
            val target = output.get().asFile.resolve(if (path == "LICENSE") "SILERO-MIT.txt" else path.substringAfterLast('/'))
            if (target.isFile && sha(target.readBytes()) == expected) return@forEach
            val connection = URI("https://raw.githubusercontent.com/snakers4/silero-vad/$revision/$path").toURL().openConnection()
            connection.connectTimeout = 30_000;connection.readTimeout = 60_000
            val bytes = connection.getInputStream().use { it.readBytes() }
            check(sha(bytes) == expected) { "Speech detector checksum mismatch: $path" }
            target.parentFile.mkdirs()
            target.writeBytes(bytes)
        }
    }
}
android {
    namespace="my.aksara.engine.voice";compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk=31 }
    sourceSets.getByName("main").assets.srcDir(speechDetectorAssets.get().asFile)
    compileOptions { sourceCompatibility=JavaVersion.VERSION_17;targetCompatibility=JavaVersion.VERSION_17 }
}
tasks.named("preBuild").configure { dependsOn(prepareSpeechDetector) }
tasks.withType<Test>().configureEach {
    dependsOn(prepareSpeechDetector)
    systemProperty("aksara.speechDetector", speechDetectorAssets.get().file("speech/silero-vad/silero_vad_16k_op15.onnx").asFile.path)
}
dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.31.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20250517")
}
