package my.aksara.nativeapp.core

import kotlin.coroutines.cancellation.CancellationException

/**
 * `runCatching` for code that may suspend. The stdlib version also captures
 * [CancellationException], so a cancelled coroutine keeps running as if the call had failed.
 * Cancellation is rethrown here; every other failure is still captured as a [Result].
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}
