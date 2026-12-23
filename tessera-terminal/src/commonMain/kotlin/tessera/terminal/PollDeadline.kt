package tessera.terminal

/** Return to the caller at its deadline, unless a pending escape is ready to be resolved now. */
internal fun pollDeadlineReached(
    timeoutMillis: Int,
    elapsedMillis: Long,
    pendingElapsedMillis: Long?,
    escapeTimeoutMillis: Long,
): Boolean = timeoutMillis >= 0 && elapsedMillis >= timeoutMillis &&
    (pendingElapsedMillis == null || pendingElapsedMillis < escapeTimeoutMillis)
