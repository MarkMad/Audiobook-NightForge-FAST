package com.forge.nightforgefast.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.forge.nightforgefast.ForgeApp
import com.forge.nightforgefast.MainActivity
import com.forge.nightforgefast.R
import com.forge.nightforgefast.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

private fun formatTime(ms: Long): String {
    val totalSec = ms.coerceAtLeast(0L) / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/**
 * Foreground media service shared by both playback engines.
 *
 * Live listening ([RealtimePlayerController], AudioTrack) and forged-audiobook
 * playback ([PlayerController], Media3 ExoPlayer) keep their own state in
 * [RealtimePlayerController.ui] and [PlayerController.ui]. This service watches
 * both StateFlows and exposes whichever is active through a platform
 * [MediaSession] plus a [Notification.MediaStyle] notification, so transport
 * controls work from the notification shade, lock screen, Quick Settings media
 * player, Bluetooth/headset buttons and system media controls. It starts at the
 * end of either controller's `playBook` and tears itself down as soon as
 * neither UI is visible any more.
 *
 * Live listening takes precedence when both are somehow active. Pausing keeps
 * the notification (and service) alive so the user can resume; stopping or
 * dismissing the media controls stops playback and removes the notification.
 */
class PlaybackNotificationService : Service() {

    private enum class Mode { LIVE, FORGED }

    private data class NowPlaying(
        val mode: Mode,
        val bookId: String?,
        val bookTitle: String,
        val chapterIndex: Int,
        val chapterTitle: String,
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val sentenceIndex: Int,
        val sentenceCount: Int,
    ) {
        val chapterLabel: String
            get() = chapterTitle.ifBlank {
                if (chapterIndex >= 0) "Chapter ${chapterIndex + 1}" else ""
            }

        val detailLabel: String
            get() = when (mode) {
                Mode.LIVE -> {
                    val count = sentenceCount.coerceAtLeast(1)
                    val number = (sentenceIndex + 1).coerceIn(1, count)
                    "Sentence $number of $count · ${formatTime(positionMs)}"
                }
                Mode.FORGED -> if (durationMs > 0L) {
                    "${formatTime(positionMs)} / ${formatTime(durationMs)}"
                } else {
                    formatTime(positionMs)
                }
            }

        /** Second line of the notification and the artist line of the media session. */
        val subtitleLine: String
            get() = listOf(chapterLabel, detailLabel).filter { it.isNotBlank() }.joinToString(" · ")

        /**
         * Changes only when something visible changes (or the displayed second
         * ticks over); used to avoid re-posting the notification on every
         * position ticker update.
         */
        val renderKey: String
            get() = listOf(
                mode.name,
                bookTitle,
                chapterIndex,
                chapterTitle,
                playing,
                sentenceIndex,
                sentenceCount,
                positionMs / 1000L,
                durationMs / 1000L,
            ).joinToString("|")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val container: AppContainer
        get() = (application as ForgeApp).container

    private lateinit var session: MediaSession
    private lateinit var notificationManager: NotificationManager
    private var collectorJob: Job? = null
    private var isForeground = false
    private var lastAppliedKey: String? = null
    private var lastSessionKey: String? = null

    // ----------------------------------------------------------------- service

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureChannel()
        session = MediaSession(this, SESSION_TAG).apply {
            setCallback(sessionCallback, mainHandler)
            setPlaybackToLocal(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            setSessionActivity(contentIntent())
            isActive = false
        }
        startCollecting()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (val action = intent?.action) {
            // Controllers start us with ContextCompat.startForegroundService.
            null, ACTION_START -> handleStart()
            else -> handleActionCommand(action)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        collectorJob?.cancel()
        collectorJob = null
        scope.cancel()
        if (isForeground) {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            isForeground = false
        }
        runCatching { notificationManager.cancel(NOTIFICATION_ID) }
        runCatching {
            session.isActive = false
            session.release()
        }
        super.onDestroy()
    }

    // --------------------------------------------------------------- watching

    private fun startCollecting() {
        collectorJob?.cancel()
        collectorJob = scope.launch {
            // Re-read both flows on every emission; snapshot() picks the active
            // engine (live normally wins when both are visible).
            combine(container.realtime.ui, container.player.ui) { _, _ -> snapshot() }
                .collect { state ->
                    if (state == null) stopEverything() else applyState(state)
                }
        }
    }

    private fun snapshot(): NowPlaying? {
        val c = container
        val live = c.realtime.ui.value
        val forged = c.player.ui.value
        // Normally only one engine is visible. If both are, live listening
        // takes precedence (matching the app chrome), except when live is
        // paused and forged playback is actually playing: control the audio
        // the user is hearing.
        val showLive = live.visible && (!forged.visible || live.playing || !forged.playing)
        if (showLive) {
            return NowPlaying(
                mode = Mode.LIVE,
                bookId = live.bookId,
                bookTitle = live.bookTitle.ifBlank { APP_TITLE },
                chapterIndex = live.chapterIndex,
                chapterTitle = live.chapterTitle,
                playing = live.playing,
                positionMs = live.elapsedMs.coerceAtLeast(0L),
                durationMs = 0L,
                sentenceIndex = live.sentenceIndex,
                sentenceCount = live.sentenceCount.coerceAtLeast(1),
            )
        }
        if (forged.visible) {
            return NowPlaying(
                mode = Mode.FORGED,
                bookId = forged.bookId,
                bookTitle = forged.bookTitle.ifBlank { APP_TITLE },
                chapterIndex = forged.chapterIndex,
                chapterTitle = forged.chapterTitle,
                playing = forged.playing,
                positionMs = forged.positionMs.coerceAtLeast(0L),
                durationMs = forged.durationMs.coerceAtLeast(0L),
                sentenceIndex = 0,
                sentenceCount = 0,
            )
        }
        return null
    }

    // -------------------------------------------------------------- rendering

    private fun applyState(state: NowPlaying) {
        val key = state.renderKey
        if (isForeground && key == lastAppliedKey) return
        updateSession(state, key)
        val notification = buildNotification(state)
        if (!isForeground) {
            val started = runCatching {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            }.onFailure { Log.e(TAG, "startForeground failed", it) }.isSuccess
            if (started) {
                isForeground = true
                Log.i(
                    TAG,
                    "Media controls active: mode=${state.mode} chapter=${state.chapterIndex} " +
                        "playing=${state.playing}",
                )
            } else {
                // Best effort: at least keep the notification + media session.
                runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
            }
        } else {
            runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
        }
        lastAppliedKey = key
    }

    private fun updateSession(state: NowPlaying, key: String) {
        if (key == lastSessionKey) return
        lastSessionKey = key

        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, state.bookTitle)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, state.bookTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, state.subtitleLine)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, state.bookTitle)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, state.chapterLabel)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, state.detailLabel)
            .apply {
                // Live listening has no known chapter duration (elapsed only), so
                // leave it unset and let SystemUI hide the seek bar. Forged
                // playback knows the chapter duration and is seekable.
                if (state.mode == Mode.FORGED && state.durationMs > 0L) {
                    putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
                }
            }
            .build()
        session.setMetadata(metadata)

        var actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_STOP
        if (state.mode == Mode.FORGED) actions = actions or PlaybackState.ACTION_SEEK_TO

        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (state.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                state.positionMs.coerceAtLeast(0L),
                if (state.playing) 1f else 0f,
            )
            // Android 13+ SystemUI only maps play/pause/previous/next from
            // PlaybackState; extra buttons must be custom actions to appear in
            // the system media player. Android 10-12 use the notification
            // actions below, and AVRCP/Bluetooth use ACTION_REWIND/FAST_FORWARD.
            .addCustomAction(
                PlaybackState.CustomAction.Builder(
                    CUSTOM_ACTION_REWIND,
                    rewindLabel(state),
                    R.drawable.ic_notif_rewind,
                ).build()
            )
            .addCustomAction(
                PlaybackState.CustomAction.Builder(
                    CUSTOM_ACTION_FORWARD,
                    forwardLabel(state),
                    R.drawable.ic_notif_forward,
                ).build()
            )
            .build()
        session.setPlaybackState(playbackState)
        session.isActive = true
    }

    private fun buildNotification(state: NowPlaying): Notification {
        val toggleLabel = if (state.playing) "Pause" else "Play"
        val toggleIcon =
            if (state.playing) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_playback)
            .setContentTitle(state.bookTitle)
            .setContentText(state.subtitleLine)
            .setContentIntent(contentIntent())
            .setDeleteIntent(serviceIntent(ACTION_STOP, REQUEST_STOP))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            // While playing the notification stays put (ongoing); pause makes it
            // dismissible, and swiping it away sends deleteIntent -> stop.
            // Android 13+ media controls route dismissal through MediaSession
            // onStop as well.
            .setOngoing(state.playing)
            .setAutoCancel(false)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    // Compact view: previous chapter, play/pause, next chapter.
                    .setShowActionsInCompactView(0, 2, 4)
            )
            .addAction(
                R.drawable.ic_notif_previous,
                "Previous chapter",
                serviceIntent(ACTION_PREV_CHAPTER, REQUEST_PREV_CHAPTER),
            )
            .addAction(
                R.drawable.ic_notif_rewind,
                rewindLabel(state),
                serviceIntent(ACTION_REWIND, REQUEST_REWIND),
            )
            .addAction(
                toggleIcon,
                toggleLabel,
                serviceIntent(ACTION_TOGGLE, REQUEST_TOGGLE),
            )
            .addAction(
                R.drawable.ic_notif_forward,
                forwardLabel(state),
                serviceIntent(ACTION_FORWARD, REQUEST_FORWARD),
            )
            .addAction(
                R.drawable.ic_notif_next,
                "Next chapter",
                serviceIntent(ACTION_NEXT_CHAPTER, REQUEST_NEXT_CHAPTER),
            )
            .apply {
                // Android 12+ may defer foreground-service notifications; media
                // controls should appear as soon as playback starts.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    private fun buildFallbackNotification(): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_playback)
            .setContentTitle(APP_TITLE)
            .setContentText("Starting playback")
            .setContentIntent(contentIntent())
            .setDeleteIntent(serviceIntent(ACTION_STOP, REQUEST_STOP))
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()

    private fun ensureChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Playback",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Audiobook and live listening controls"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    // ----------------------------------------------------------------- intents

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            REQUEST_CONTENT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackNotificationService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // ---------------------------------------------------------------- commands

    private fun handleStart() {
        val state = snapshot()
        if (state != null) {
            applyState(state)
            return
        }
        // Started through startForegroundService but playback finished before
        // the service ran: satisfy the startForeground contract, then stop.
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildFallbackNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        }.onFailure { Log.e(TAG, "startForeground (fallback) failed", it) }.isSuccess
        if (started) isForeground = true
        stopEverything()
    }

    private fun handleActionCommand(action: String) {
        if (action == ACTION_STOP) {
            stopAllPlayback()
            stopEverything()
            return
        }
        val before = snapshot()
        if (before == null) {
            stopEverything()
            return
        }
        if (!isForeground) applyState(before)
        performAction(action, before)
        val after = snapshot()
        if (after != null) applyState(after) else stopEverything()
    }

    private fun performAction(action: String, state: NowPlaying) {
        Log.i(TAG, "Media action $action (mode=${state.mode}, playing=${state.playing})")
        val c = container
        when (action) {
            ACTION_TOGGLE -> when (state.mode) {
                Mode.LIVE -> c.realtime.toggle()
                Mode.FORGED -> c.player.togglePlayPause()
            }
            ACTION_PLAY -> when (state.mode) {
                Mode.LIVE -> if (!state.playing) c.realtime.resume()
                Mode.FORGED -> if (!state.playing) c.player.togglePlayPause()
            }
            ACTION_PAUSE -> when (state.mode) {
                Mode.LIVE -> if (state.playing) c.realtime.pause()
                Mode.FORGED -> if (state.playing) c.player.togglePlayPause()
            }
            ACTION_PREV_CHAPTER -> when (state.mode) {
                Mode.LIVE -> c.realtime.skipChapter(-1)
                Mode.FORGED -> c.player.previous()
            }
            ACTION_NEXT_CHAPTER -> when (state.mode) {
                Mode.LIVE -> c.realtime.skipChapter(1)
                Mode.FORGED -> c.player.next()
            }
            ACTION_REWIND -> when (state.mode) {
                Mode.LIVE -> c.realtime.skipSentence(-1)
                Mode.FORGED -> c.player.seekRelative(-SEEK_STEP_MS)
            }
            ACTION_FORWARD -> when (state.mode) {
                Mode.LIVE -> c.realtime.skipSentence(1)
                Mode.FORGED -> c.player.seekRelative(SEEK_STEP_MS)
            }
        }
    }

    private fun handleMediaAction(action: String) {
        val state = snapshot()
        if (state == null) {
            stopEverything()
            return
        }
        if (!isForeground) applyState(state)
        performAction(action, state)
        val after = snapshot()
        if (after != null) applyState(after) else stopEverything()
    }

    private fun handleSeekTo(positionMs: Long) {
        val state = snapshot() ?: return
        if (state.mode != Mode.FORGED) return
        val upper = if (state.durationMs > 0L) state.durationMs else Long.MAX_VALUE
        container.player.seekTo(positionMs.coerceIn(0L, upper))
    }

    /** Stops whichever engine(s) are active; UI updates feed back into [snapshot]. */
    private fun stopAllPlayback() {
        val c = container
        runCatching {
            if (c.realtime.ui.value.visible) c.realtime.stop()
        }.onFailure { Log.w(TAG, "Failed to stop live playback", it) }
        runCatching {
            if (c.player.ui.value.visible) c.player.dismiss()
        }.onFailure { Log.w(TAG, "Failed to stop forged playback", it) }
    }

    private fun stopEverything() {
        Log.i(TAG, "Media controls stopped")
        lastAppliedKey = null
        lastSessionKey = null
        runCatching {
            session.isActive = false
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_NONE, 0L, 0f)
                    .build()
            )
        }
        if (isForeground) {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            isForeground = false
        }
        runCatching { notificationManager.cancel(NOTIFICATION_ID) }
        stopSelf()
    }

    // ----------------------------------------------------------- media session

    private val sessionCallback = object : MediaSession.Callback() {
        override fun onPlay() = handleMediaAction(ACTION_PLAY)

        override fun onPause() = handleMediaAction(ACTION_PAUSE)

        override fun onStop() {
            stopAllPlayback()
            stopEverything()
        }

        override fun onSkipToPrevious() = handleMediaAction(ACTION_PREV_CHAPTER)

        override fun onSkipToNext() = handleMediaAction(ACTION_NEXT_CHAPTER)

        override fun onRewind() = handleMediaAction(ACTION_REWIND)

        override fun onFastForward() = handleMediaAction(ACTION_FORWARD)

        override fun onSeekTo(pos: Long) = handleSeekTo(pos)

        override fun onCustomAction(action: String, extras: Bundle?) {
            when (action) {
                CUSTOM_ACTION_REWIND -> handleMediaAction(ACTION_REWIND)
                CUSTOM_ACTION_FORWARD -> handleMediaAction(ACTION_FORWARD)
            }
        }
    }

    companion object {
        private const val TAG = "PlaybackNotif"
        private const val APP_TITLE = "NightForge FAST"
        private const val SESSION_TAG = "NightForgePlayback"

        const val CHANNEL_ID = "playback"
        const val NOTIFICATION_ID = 43

        private const val SEEK_STEP_MS = 15_000L

        private const val ACTION_START = "com.forge.nightforgefast.action.PLAYBACK_START"
        private const val ACTION_TOGGLE = "com.forge.nightforgefast.action.PLAYBACK_TOGGLE"
        private const val ACTION_PLAY = "com.forge.nightforgefast.action.PLAYBACK_PLAY"
        private const val ACTION_PAUSE = "com.forge.nightforgefast.action.PLAYBACK_PAUSE"
        private const val ACTION_PREV_CHAPTER = "com.forge.nightforgefast.action.PLAYBACK_PREV_CHAPTER"
        private const val ACTION_NEXT_CHAPTER = "com.forge.nightforgefast.action.PLAYBACK_NEXT_CHAPTER"
        private const val ACTION_REWIND = "com.forge.nightforgefast.action.PLAYBACK_REWIND"
        private const val ACTION_FORWARD = "com.forge.nightforgefast.action.PLAYBACK_FORWARD"
        private const val ACTION_STOP = "com.forge.nightforgefast.action.PLAYBACK_STOP"

        private const val CUSTOM_ACTION_REWIND = "com.forge.nightforgefast.action.CUSTOM_REWIND"
        private const val CUSTOM_ACTION_FORWARD = "com.forge.nightforgefast.action.CUSTOM_FORWARD"

        private const val REQUEST_CONTENT = 100
        private const val REQUEST_PREV_CHAPTER = 101
        private const val REQUEST_REWIND = 102
        private const val REQUEST_TOGGLE = 103
        private const val REQUEST_FORWARD = 104
        private const val REQUEST_NEXT_CHAPTER = 105
        private const val REQUEST_STOP = 106

        /**
         * Starts (or reuses) the foreground media service for an active
         * playback session. Best-effort: if Android refuses a foreground
         * service start (e.g. background start restrictions), playback itself
         * must keep working, so the failure is only logged.
         */
        fun start(context: Context) {
            val app = context.applicationContext
            val intent = Intent(app, PlaybackNotificationService::class.java).setAction(ACTION_START)
            try {
                ContextCompat.startForegroundService(app, intent)
            } catch (e: IllegalStateException) {
                // Covers ForegroundServiceStartNotAllowedException on API 31+.
                Log.w(TAG, "Cannot start playback notification service", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "Playback notification service not permitted", e)
            }
        }

        private fun rewindLabel(state: NowPlaying): String =
            if (state.mode == Mode.LIVE) "Previous sentence" else "Rewind 15 seconds"

        private fun forwardLabel(state: NowPlaying): String =
            if (state.mode == Mode.LIVE) "Next sentence" else "Forward 15 seconds"
    }
}
