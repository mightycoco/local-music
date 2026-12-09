package com.localmusic.player.playback

import kotlin.math.min

/** Timing decisions contain no player state, Android clock, or scheduling side effects. */
internal object CrossfadePolicy {
    const val MIN_OVERLAP_MILLIS = 250L
    const val PREPARE_LEAD_MILLIS = 2_000L

    fun windowMillis(
        durationSeconds: Int,
        outgoingDurationMillis: Long,
        incomingDurationMillis: Long? = null,
        speed: Float = 1f
    ): Long {
        if (outgoingDurationMillis <= 0 || !speed.isFinite() || speed <= 0f) return 0
        val requested = durationSeconds.coerceIn(0, 30) * 1_000L
        val outgoingLimit = (outgoingDurationMillis / speed.toDouble() / 2).toLong()
        val incomingLimit = incomingDurationMillis?.let {
            if (it <= 0) return 0
            (it / speed.toDouble() / 2).toLong()
        } ?: Long.MAX_VALUE
        return min(requested, min(outgoingLimit, incomingLimit))
    }

    fun remainingMillis(durationMillis: Long, positionMillis: Long, speed: Float): Long =
        if (speed.isFinite() && speed > 0f) {
            ((durationMillis - positionMillis).coerceAtLeast(0) / speed.toDouble()).toLong()
        } else 0

    fun actualOverlapMillis(planned: Long, remaining: Long): Long =
        min(planned, remaining).takeIf { it >= MIN_OVERLAP_MILLIS } ?: 0L
}

/** Tracks elapsed *playing* time; a pause or delayed callback cannot consume a paused interval. */
internal class CrossfadeProgress(private val durationMillis: Long) {
    private var lastTimeMillis: Long? = null
    private var previouslyPlaying = false
    private var elapsedMillis = 0L

    fun advance(nowMillis: Long, bothPlaying: Boolean): Float {
        val previous = lastTimeMillis
        if (previous != null && previouslyPlaying && bothPlaying) {
            elapsedMillis = (elapsedMillis + (nowMillis - previous).coerceAtLeast(0))
                .coerceAtMost(durationMillis)
        }
        lastTimeMillis = nowMillis
        previouslyPlaying = bothPlaying
        return if (durationMillis <= 0) 1f else elapsedMillis.toFloat() / durationMillis
    }
}
