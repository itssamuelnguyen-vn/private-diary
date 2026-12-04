package app.privatediary.desktop.security

/**
 * The only time source of the lock logic (SPEC 5.5, 6.6): monotonic, never the wall clock, which the user can
 * change. It restarts with every run of the app, so nothing measured with it is kept across runs.
 */
fun interface MonotonicClock {
    /** Milliseconds from an arbitrary origin fixed for this run of the app. */
    fun nowMs(): Long

    companion object {
        private const val NANOS_PER_MS = 1_000_000L

        /** `System.nanoTime`, in milliseconds. */
        val SYSTEM: MonotonicClock = MonotonicClock { System.nanoTime() / NANOS_PER_MS }
    }
}
