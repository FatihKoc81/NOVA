package com.nova.translator

/**
 * Timeline-based dubbing synchronizer.
 *
 * The caller supplies the source player's current media position whenever it can
 * observe it (for example, from an exposed MediaSession or a supported player
 * integration). It deliberately does not capture audio.
 */
data class DubbingCue(
    val startMs: Long,
    val endMs: Long,
    val audioFile: String,
    val speakerId: String
) {
    init {
        require(startMs >= 0 && endMs > startMs)
    }
}

data class SyncDecision(
    val mediaPositionMs: Long,
    val cue: DubbingCue?,
    val offsetWithinCueMs: Long,
    val shouldPlay: Boolean,
    val restartTrack: Boolean
)

class DubbingTimelineSynchronizer(
    private val cues: List<DubbingCue>,
    private val seekToleranceMs: Long = 1200L
) {
    private var wasPlaying = false

    init {
        require(seekToleranceMs >= 0L) { "seekToleranceMs must not be negative" }
        require(cues.zipWithNext().all { (a, b) -> a.startMs <= b.startMs }) {
            "Dubbing cues must be sorted by startMs"
        }
    }
    private var lastMediaPositionMs: Long? = null
    private var currentAudioFile: String? = null

    /** Call on play/pause and periodically while the source movie is playing. */
    @Synchronized
    fun update(mediaPositionMs: Long, isPlaying: Boolean): SyncDecision {
        val safePosition = mediaPositionMs.coerceAtLeast(0L)
        val previous = lastMediaPositionMs
        val jumped = previous != null && kotlin.math.abs(safePosition - previous) > seekToleranceMs
        val resumed = isPlaying && !wasPlaying
        val cue = findCue(safePosition)
        val changedCue = cue?.audioFile != currentAudioFile
        val offset = cue?.let { (safePosition - it.startMs).coerceAtLeast(0L) } ?: 0L
        val restart = isPlaying && (resumed || jumped || changedCue)
        currentAudioFile = cue?.audioFile
        wasPlaying = isPlaying
        lastMediaPositionMs = safePosition
        return SyncDecision(
            mediaPositionMs = safePosition,
            cue = cue,
            offsetWithinCueMs = offset,
            shouldPlay = isPlaying && cue != null,
            restartTrack = restart
        )
    }

    /** Explicit resync after a seek, player restart, or manual correction. */
    @Synchronized
    fun forceResync(mediaPositionMs: Long, isPlaying: Boolean): SyncDecision {
        lastMediaPositionMs = null
        currentAudioFile = null
        wasPlaying = false
        return update(mediaPositionMs, isPlaying).copy(restartTrack = isPlaying)
    }

    private fun findCue(positionMs: Long): DubbingCue? =
        cues.binarySearchBy(positionMs) { it.startMs }.let { index ->
            val candidateIndex = if (index >= 0) index else (-index - 2)
            cues.getOrNull(candidateIndex)?.takeIf { positionMs < it.endMs }
        }
}
