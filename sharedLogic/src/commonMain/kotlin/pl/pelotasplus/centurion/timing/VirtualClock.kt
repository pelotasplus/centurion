package pl.pelotasplus.centurion.timing

/** Converts elapsed wall millis into whole PIT ticks (default 1193182/16383 ≈ 72.83 Hz), carrying the remainder. */
class VirtualClock(
    val numerator: Long = 1193182,
    val denominator: Long = 16383,
    val maxTicksPerFrame: Int = 5,
) {
    init {
        require(numerator > 0 && denominator in 1..Long.MAX_VALUE / 1000 && maxTicksPerFrame >= 0)
    }

    var tick: Long = 0
        private set
    private var acc = 0L
    private var paused = false
    private val unit = denominator * 1000L

    fun paused(paused: Boolean) {
        this.paused = paused
    }

    /** Ticks to run this frame; a stall above [maxTicksPerFrame] is capped and its backlog dropped. */
    fun advanceMillis(ms: Long): Int {
        if (paused || ms <= 0) return 0
        val whole = if (ms > (Long.MAX_VALUE - acc) / numerator) Long.MAX_VALUE else (acc + ms * numerator) / unit
        val ticks: Int
        if (whole > maxTicksPerFrame) {
            ticks = maxTicksPerFrame
            acc = 0L
        } else {
            ticks = whole.toInt()
            acc = acc + ms * numerator - whole * unit
        }
        tick += ticks
        return ticks
    }
}
