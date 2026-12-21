package com.radarway.app.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks the phone's active media sessions through Android's MediaSession API — no per-app
 * integration needed, so it works with YouTube Music, YT Music Morphe, Spotify, any player that
 * publishes a media session.
 *
 * Requires the user to grant **Notification access** to RadarWay ([hasAccess] / [refresh]); the
 * empty [MediaListenerService] puts the app in that settings list. Once granted, [refresh]
 * registers the active-sessions listener, [nowPlaying] reflects the current track, and
 * [bannerToken] ticks whenever the track changes so the map can flash its Now Playing banner.
 * Transport controls forward to the session: [playPause], [next], [previous].
 */
object MediaSessionHub {

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    /** Incremented every time a new track is announced (drives the banner's auto-hide timer). */
    private val _bannerToken = MutableStateFlow(0)
    val bannerToken: StateFlow<Int> = _bannerToken.asStateFlow()

    /** True when RadarWay is enabled under Android's Notification access settings. */
    private val _accessGranted = MutableStateFlow(false)
    val accessGranted: StateFlow<Boolean> = _accessGranted.asStateFlow()

    private var appContext: Context? = null
    private var manager: MediaSessionManager? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private val controllers = LinkedHashMap<MediaSession.Token, MediaController>()
    private val callbacks = HashMap<MediaSession.Token, MediaController.Callback>()
    private var currentToken: MediaSession.Token? = null
    private var announcedTitle: String? = null
    private var announcedArtist: String? = null
    private var announcedPackage: String? = null

    /** True when RadarWay holds notification access (required to see media sessions). */
    fun hasAccess(context: Context): Boolean = try {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    } catch (_: Throwable) {
        false
    }

    /**
     * (Re)checks notification access and starts or stops listening accordingly. Safe to call
     * often (app start, activity onStart, listener connected, Settings refresh).
     */
    @Synchronized
    fun refresh(context: Context) {
        val ctx = context.applicationContext ?: context
        appContext = ctx
        val granted = hasAccess(ctx)
        _accessGranted.value = granted
        if (granted) startLocked(ctx) else stopLocked()
    }

    /** Forwards play/pause to the current media session. */
    fun playPause() {
        val controller = currentController() ?: return
        try {
            val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
            if (playing) controller.transportControls.pause() else controller.transportControls.play()
        } catch (_: Throwable) {
        }
    }

    /** Forwards "next track" to the current media session. */
    fun next() {
        try {
            currentController()?.transportControls?.skipToNext()
        } catch (_: Throwable) {
        }
    }

    /** Forwards "previous track" to the current media session. */
    fun previous() {
        try {
            currentController()?.transportControls?.skipToPrevious()
        } catch (_: Throwable) {
        }
    }

    // --- internals ---------------------------------------------------------------------------

    @Synchronized
    private fun startLocked(context: Context) {
        if (sessionsListener != null) return
        val m = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        manager = m
        val component = ComponentName(context, MediaListenerService::class.java)
        val listener = MediaSessionManager.OnActiveSessionsChangedListener { list -> onActiveSessionsChanged(list) }
        try {
            m.addOnActiveSessionsChangedListener(listener, component, Handler(Looper.getMainLooper()))
            sessionsListener = listener
            onActiveSessionsChanged(m.getActiveSessions(component))
        } catch (_: Throwable) {
            sessionsListener = null
        }
    }

    private fun stopLocked() {
        try {
            sessionsListener?.let { manager?.removeOnActiveSessionsChangedListener(it) }
        } catch (_: Throwable) {
        }
        sessionsListener = null
        for ((token, cb) in callbacks) {
            try {
                controllers[token]?.unregisterCallback(cb)
            } catch (_: Throwable) {
            }
        }
        callbacks.clear()
        controllers.clear()
        currentToken = null
        if (_nowPlaying.value != null) _nowPlaying.value = null
    }

    @Synchronized
    private fun onActiveSessionsChanged(sessions: List<MediaController>?) {
        val list = sessions.orEmpty()
        val liveTokens = list.map { it.sessionToken }.toSet()
        // Drop callbacks of sessions that disappeared.
        val gone = controllers.keys.filter { it !in liveTokens }
        for (token in gone) {
            try {
                callbacks.remove(token)?.let { controllers[token]?.unregisterCallback(it) }
            } catch (_: Throwable) {
            }
            controllers.remove(token)
            if (currentToken == token) currentToken = null
        }
        // Register callbacks on new sessions.
        for (controller in list) {
            if (controller.packageName == appContext?.packageName) continue
            val token = controller.sessionToken
            if (controllers.containsKey(token)) continue
            controllers[token] = controller
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = onSessionChanged(token)
                override fun onPlaybackStateChanged(state: PlaybackState?) = onSessionChanged(token)
                override fun onSessionDestroyed() = onSessionChanged(token)
            }
            callbacks[token] = cb
            try {
                controller.registerCallback(cb, Handler(Looper.getMainLooper()))
            } catch (_: Throwable) {
            }
        }
        pickAndPublish()
    }

    /** A callback fired for one session: let it become the current one if it is playing. */
    @Synchronized
    private fun onSessionChanged(token: MediaSession.Token) {
        val controller = controllers[token] ?: return
        val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
        if (playing || currentToken == null || currentToken == token) {
            if (playing) currentToken = token
            publish(controller)
        }
    }

    /** Chooses which session to show: the playing one when there is one, else the current/first. */
    private fun pickAndPublish() {
        val playing = controllers.entries.firstOrNull { it.value.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (playing != null) {
            currentToken = playing.key
            publish(playing.value)
            return
        }
        val current = currentToken?.let { controllers[it] }
        if (current != null) {
            publish(current)
            return
        }
        val first = controllers.values.firstOrNull { metadataTitle(it.metadata).isNotBlank() } ?: return
        publish(first)
    }

    private fun publish(controller: MediaController) {
        val metadata = controller.metadata
        val title = metadataTitle(metadata)
        val artist = metadataArtist(metadata)
        val state = controller.playbackState
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val actions = TransportActions.fromMask(state?.actions ?: 0L)
        val hasTrack = title.isNotBlank() || artist.isNotBlank()
        val item = if (hasTrack) {
            val duration = try {
                metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            } catch (_: Throwable) {
                0L
            }
            NowPlaying(
                title = title.ifBlank { artist },
                artist = if (title.isBlank()) "" else artist,
                isPlaying = playing,
                packageName = controller.packageName.orEmpty(),
                actions = actions,
                positionMs = state?.position?.coerceAtLeast(0L) ?: 0L,
                durationMs = duration.coerceAtLeast(0L),
                positionUpdatedAtElapsedMs = state?.lastPositionUpdateTime ?: 0L,
                art = artworkOf(metadata)
            )
        } else {
            null
        }
        _nowPlaying.value = item
        // Announce once per new track (title + artist + app).
        if (item != null) {
            val changed = item.title != announcedTitle || item.artist != announcedArtist ||
                item.packageName != announcedPackage
            if (changed) {
                announcedTitle = item.title
                announcedArtist = item.artist
                announcedPackage = item.packageName
                _bannerToken.value = _bannerToken.value + 1
                try {
                    android.util.Log.i(
                        "RadarWayMusic",
                        "now playing: ${item.line} [${item.packageName}] playing=${item.isPlaying}"
                    )
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun currentController(): MediaController? {
        val token = currentToken
        if (token != null) controllers[token]?.let { return it }
        return controllers.values.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.values.firstOrNull()
    }

    private fun metadataTitle(metadata: MediaMetadata?): String =
        textOf(metadata, MediaMetadata.METADATA_KEY_TITLE)
            ?: textOf(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""

    private fun metadataArtist(metadata: MediaMetadata?): String =
        textOf(metadata, MediaMetadata.METADATA_KEY_ARTIST)
            ?: textOf(metadata, MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: textOf(metadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: textOf(metadata, MediaMetadata.METADATA_KEY_ALBUM)
            ?: ""

    private fun textOf(metadata: MediaMetadata?, key: String): String? = try {
        val raw = metadata?.getString(key) ?: metadata?.getText(key)?.toString()
        raw?.trim()?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    /** Album cover from the session metadata (ALBUM_ART, else ART), scaled down for the banner. */
    private fun artworkOf(metadata: MediaMetadata?): android.graphics.Bitmap? = try {
        val raw = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        when {
            raw == null -> null
            raw.width > ART_MAX_PX || raw.height > ART_MAX_PX -> {
                val scale = ART_MAX_PX.toFloat() / maxOf(raw.width, raw.height)
                val w = (raw.width * scale).toInt().coerceAtLeast(1)
                val h = (raw.height * scale).toInt().coerceAtLeast(1)
                android.graphics.Bitmap.createScaledBitmap(raw, w, h, true)
            }
            else -> raw
        }
    } catch (_: Throwable) {
        null
    }

    private const val ART_MAX_PX = 192
}
