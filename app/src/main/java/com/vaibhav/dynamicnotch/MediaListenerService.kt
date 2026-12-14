package com.vaibhav.dynamicnotch

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService

data class LiveMediaState(
    val hasMedia: Boolean = false,
    val title: String = "No Media Playing",
    val artist: String = "Spotify / YT Music",
    val appLabel: String = "MUSIC",
    val accentColor: Int = Color.parseColor("#38BDF8"),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 180000L,
    val updateTimeMs: Long = SystemClock.elapsedRealtime()
)

class MediaListenerService : NotificationListenerService() {

    companion object {
        var currentState: LiveMediaState = LiveMediaState()
        var onMediaChanged: ((LiveMediaState) -> Unit)? = null
        private var activeController: MediaController? = null
        private var instance: MediaListenerService? = null

        fun togglePlayPause() {
            val ctrl = activeController ?: return
            val state = ctrl.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING) {
                ctrl.transportControls.pause()
            } else {
                ctrl.transportControls.play()
            }
        }

        fun skipNext() {
            activeController?.transportControls?.skipToNext()
        }

        fun skipPrev() {
            activeController?.transportControls?.skipToPrevious()
        }

        fun seekTo(posMs: Long) {
            activeController?.transportControls?.seekTo(posMs)
        }

        fun refreshNow() {
            instance?.syncActiveSessions()
        }
    }

    private var sessionManager: MediaSessionManager? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        bindController(controllers?.firstOrNull())
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushUpdate()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushUpdate()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, MediaListenerService::class.java)
        try {
            sessionManager?.addOnActiveSessionsChangedListener(sessionsListener, component)
            syncActiveSessions()
        } catch (_: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        instance = null
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
    }

    private fun syncActiveSessions() {
        val component = ComponentName(this, MediaListenerService::class.java)
        val list = try {
            sessionManager?.getActiveSessions(component)
        } catch (_: Exception) {
            null
        }
        val chosen = list?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: list?.firstOrNull()
        bindController(chosen)
    }

    private fun bindController(controller: MediaController?) {
        if (activeController?.sessionToken != controller?.sessionToken) {
            try {
                activeController?.unregisterCallback(controllerCallback)
            } catch (_: Exception) {
            }
            activeController = controller
            try {
                activeController?.registerCallback(controllerCallback)
            } catch (_: Exception) {
            }
        }
        pushUpdate()
    }

    private fun pushUpdate() {
        val ctrl = activeController
        if (ctrl == null) {
            currentState = LiveMediaState(hasMedia = false)
            onMediaChanged?.invoke(currentState)
            return
        }

        val meta = ctrl.metadata
        val pb = ctrl.playbackState
        val pkg = ctrl.packageName ?: ""

        val (label, color) = when {
            pkg.contains("spotify") -> "SPOTIFY" to Color.parseColor("#1DB954")
            pkg.contains("youtube.music") -> "YT MUSIC" to Color.parseColor("#FF0033")
            pkg.contains("youtube") -> "YOUTUBE" to Color.parseColor("#FF0000")
            pkg.contains("jio") || pkg.contains("saavn") -> "JIOSAAVN" to Color.parseColor("#2BC5B4")
            pkg.contains("apple") -> "APPLE MUSIC" to Color.parseColor("#FA243C")
            else -> "MEDIA" to Color.parseColor("#38BDF8")
        }

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: "Playing Audio"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: label
        val duration = (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 180000L).coerceAtLeast(1000L)
        val pos = (pb?.position ?: 0L).coerceIn(0L, duration)
        val playing = pb?.state == PlaybackState.STATE_PLAYING

        currentState = LiveMediaState(
            hasMedia = true,
            title = title,
            artist = artist,
            appLabel = label,
            accentColor = color,
            isPlaying = playing,
            positionMs = pos,
            durationMs = duration,
            updateTimeMs = SystemClock.elapsedRealtime()
        )
        onMediaChanged?.invoke(currentState)
    }
}
