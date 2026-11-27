package com.nova.translator

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.provider.Settings
import android.content.Context
import android.os.SystemClock

data class ExternalPlaybackSnapshot(
    val packageName: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean
)

/**
 * Reads playback metadata/position exposed by other apps' MediaSession.
 * It never captures microphone, speaker output, or decoded audio.
 */
class PlaybackSessionListener : NotificationListenerService() {
    companion object {
        @Volatile private var active: PlaybackSessionListener? = null

        fun hasNotificationAccess(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, "enabled_notification_listeners"
            ).orEmpty()
            return enabled.contains(context.packageName)
        }

        fun currentPlayback(): ExternalPlaybackSnapshot? = active?.readCurrentPlayback()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        active = this
    }

    override fun onListenerDisconnected() {
        if (active === this) active = null
        super.onListenerDisconnected()
    }

    private fun readCurrentPlayback(): ExternalPlaybackSnapshot? {
        val manager = getSystemService(android.media.session.MediaSessionManager::class.java) ?: return null
        val controllers = runCatching {
            manager.getActiveSessions(ComponentName(this, PlaybackSessionListener::class.java))
        }.getOrNull() ?: return null

        val selected = controllers
            .mapNotNull { controller -> snapshot(controller) }
            .filter { it.isPlaying || it.positionMs > 0L }
            .maxByOrNull { it.isPlaying }
        return selected
    }

    private fun snapshot(controller: MediaController): ExternalPlaybackSnapshot? {
        val state = controller.playbackState ?: return null
        if (state.state == PlaybackState.STATE_NONE || state.state == PlaybackState.STATE_STOPPED) return null
        val metadata = controller.metadata ?: MediaMetadata.EMPTY
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: controller.packageName
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        val now = SystemClock.elapsedRealtime()
        val estimated = if (state.state == PlaybackState.STATE_PLAYING) {
            state.position + ((now - state.lastPositionUpdateTime).coerceAtLeast(0L) * state.playbackSpeed).toLong()
        } else state.position
        return ExternalPlaybackSnapshot(
            packageName = controller.packageName,
            title = title,
            positionMs = estimated.coerceAtLeast(0L).let { if (duration > 0L) it.coerceAtMost(duration) else it },
            durationMs = duration,
            isPlaying = state.state == PlaybackState.STATE_PLAYING
        )
    }
}
