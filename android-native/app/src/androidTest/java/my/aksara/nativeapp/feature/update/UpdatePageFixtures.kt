package my.aksara.nativeapp.feature.update

import okhttp3.HttpUrl.Companion.toHttpUrl

/** FIXTURES for emulator pictures only. The release, its notes, sizes, keys and address are invented and were never published. */
internal object UpdatePageFixtures {
    private val release=UpdateRelease(name="Fixture Release",versionCode=99_901,versionName="fixture",applicationId="fixture.package",asset="Fixture.apk",
        bytes=560_000_000,sha256="0".repeat(64),certificateSha256="0".repeat(64),abis=listOf("arm64-v8a"),minSdk=31,
        notes=listOf("Fixture note: first example line.","Fixture note: a second, longer example line that wraps on a narrow phone."),
        commit="0".repeat(40),url="https://fixture.invalid/Fixture.apk".toHttpUrl(),metadata="{}")
    /** Capture name to state, in the order a person meets them. */
    val states:Map<String,UpdateState> =linkedMapOf(
        "update-current" to UpdateState.Idle,
        "update-available" to UpdateState.Available(release),
        "update-downloading" to UpdateState.Downloading(release,received=196_000_000,bytesPerSecond=4_200_000),
        "update-up-to-date" to UpdateState.UpToDate(release))
}
