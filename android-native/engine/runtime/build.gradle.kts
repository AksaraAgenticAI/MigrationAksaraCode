plugins { id("com.android.library") }
android {
    namespace="my.aksara.engine.runtime"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk=31 }
    compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
}
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
