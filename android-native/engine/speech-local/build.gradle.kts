plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
val sherpaBundle = providers.gradleProperty("aksaraSherpaBundle").orNull
android {
    namespace = "my.aksara.engine.speechlocal"
    compileSdk = 35
    defaultConfig { minSdk = 31 }
    if (sherpaBundle != null) {
        require(file("$sherpaBundle/jniLibs/arm64-v8a/libaksara_speech_local_jni.so").isFile &&
            file("$sherpaBundle/assets/speech/scicom-v1/encoder.int8.onnx").isFile) {
            "Prepare the pinned Sherpa bundle before assembling the test APK"
        }
        sourceSets.getByName("main").apply {
            assets.srcDir("$sherpaBundle/assets")
            jniLibs.srcDir("$sherpaBundle/jniLibs")
        }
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
