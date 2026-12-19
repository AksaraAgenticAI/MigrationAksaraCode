package my.aksara.nativeapp.core.concurrency

import kotlinx.coroutines.CancellationException

/**
 * Like [runCatching], but structured-concurrency safe: a [CancellationException] is rethrown instead of
 * being captured as a failure, so a cancelled coroutine stops instead of continuing with a fallback.
 * Use for any block that suspends.
 */
internal inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try { Result.success(block()) }
    catch (cancelled: CancellationException) { throw cancelled }
    catch (error: Throwable) { Result.failure(error) }
