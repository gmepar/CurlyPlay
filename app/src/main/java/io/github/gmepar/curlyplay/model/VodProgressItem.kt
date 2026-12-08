package io.github.gmepar.curlyplay.model

data class VodProgressItem(
    val url: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val lastWatchedEpochMs: Long
) {
    fun progressPercent(): Int {
        if (durationMs <= 0L) return 0
        return ((positionMs * 100L) / durationMs).toInt().coerceIn(0, 100)
    }

    fun remainingMinutes(): Int {
        val remMs = (durationMs - positionMs).coerceAtLeast(0L)
        return ((remMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }
}
