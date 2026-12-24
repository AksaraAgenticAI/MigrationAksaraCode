plugins {
    id("com.android.library") version "9.5.2" apply false
    id("com.android.application") version "9.5.2" apply false
    id("com.android.test") version "9.5.2" apply false
    // AGP supplies Kotlin itself; this only selects the compiler version.
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.12" apply false
    id("com.android.legacy-kapt") version "9.5.2" apply false
    id("com.android.kotlin.multiplatform.library") version "9.5.2" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.parcelize") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
    id("org.jetbrains.compose") version "1.12.2" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
    id("com.google.dagger.hilt.android") version "2.60.1" apply false
    id("androidx.room3") version "3.0.3" apply false
    id("io.insert-koin.compiler.plugin") version "1.2.3" apply false
}

// One Material 3 ends up in the APK and its alphas change signatures. Every module is compiled against that one, or a
// screen fails with NoSuchMethodError when it is opened. ci/check_dex_linkage.py checks the result in the built APK.
subprojects {
    configurations.configureEach {
        resolutionStrategy.force("androidx.compose.material3:material3:1.6.0-alpha03", "androidx.compose.material3:material3-android:1.5.0-alpha22")
    }
}
