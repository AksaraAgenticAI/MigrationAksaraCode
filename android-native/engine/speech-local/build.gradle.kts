plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
val whisperSource=providers.gradleProperty("aksaraWhisperSource").orNull
android {
    namespace = "my.aksara.engine.speechlocal"
    compileSdk = 35
    defaultConfig {
        minSdk = 31
        if(whisperSource!=null){
            ndk { abiFilters += "arm64-v8a" }
            externalNativeBuild { cmake { arguments += listOf("-DWHISPER_SOURCE_DIR=$whisperSource","-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"); targets += "aksara_whisper_jni" } }
        }
    }
    if(whisperSource!=null){
        ndkVersion="29.0.13113456"
        externalNativeBuild { cmake { path=file("src/main/cpp/whisper/CMakeLists.txt");version="3.22.1" } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}
