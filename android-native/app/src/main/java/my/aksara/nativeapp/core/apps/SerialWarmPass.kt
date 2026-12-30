package my.aksara.nativeapp.core.apps

/** The next optional process is not admitted unless the previous one reported ready. */
internal suspend fun <T> serialWarmPass(targets: List<T>, before: suspend () -> Boolean, warm: suspend (T) -> Boolean) {
    for (target in targets) if (!before() || !warm(target)) return
}
