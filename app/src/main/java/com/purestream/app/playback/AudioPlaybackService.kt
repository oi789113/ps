package com.purestream.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.purestream.app.MainActivity
import com.purestream.app.PureStreamApp
import com.purestream.app.R
import com.purestream.app.data.remote.DownloaderImpl

/**
 * Native background & lock-screen audio playback engine built on AndroidX Media3 [MediaSessionService].
 *
 * Capabilities:
 * - Automatic audio focus handling (pauses on phone calls or competing media)
 * - Auto-pause when headphones disconnect (`setHandleAudioBecomingNoisy(true)`)
 * - Network wake lock for stable screen-off streaming
 * - Lock screen & notification media controls: Play/Pause, Previous/Next, draggable Seek Bar,
 *   and custom -15s / +15s skip buttons.
 */
@OptIn(UnstableApi::class)
class AudioPlaybackService : MediaSessionService() {

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    private val queueManager: PlaybackQueueManager
        get() = (application as PureStreamApp).playbackQueueManager

    override fun onCreate() {
        super.onCreate()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_music_notification)
            }
        setMediaNotificationProvider(notificationProvider)

        val okHttpDataSourceFactory = OkHttpDataSource.Factory(
            DownloaderImpl.getInstance().okHttpClient
        ).setUserAgent(DownloaderImpl.USER_AGENT)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(okHttpDataSourceFactory))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .build()

        exoPlayer = player

        val forwardingPlayer = QueueForwardingPlayer(player, queueManager)

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val rewindButton = CommandButton.Builder()
            .setDisplayName("快退 15 秒")
            .setIconResId(android.R.drawable.ic_media_rew)
            .setSessionCommand(SessionCommand(ACTION_REWIND_15, Bundle.EMPTY))
            .build()

        val fastForwardButton = CommandButton.Builder()
            .setDisplayName("快进 15 秒")
            .setIconResId(android.R.drawable.ic_media_ff)
            .setSessionCommand(SessionCommand(ACTION_FORWARD_15, Bundle.EMPTY))
            .build()

        val customButtons = listOf(rewindButton, fastForwardButton)

        val session = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .setCustomLayout(customButtons)
            .setCallback(
                object : MediaSession.Callback {
                    override fun onConnect(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo
                    ): MediaSession.ConnectionResult {
                        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                            .buildUpon()
                            .add(SessionCommand(ACTION_REWIND_15, Bundle.EMPTY))
                            .add(SessionCommand(ACTION_FORWARD_15, Bundle.EMPTY))
                            .build()

                        val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                            .buildUpon()
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                            .add(Player.COMMAND_SEEK_TO_NEXT)
                            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                            .add(Player.COMMAND_SEEK_BACK)
                            .add(Player.COMMAND_SEEK_FORWARD)
                            .build()

                        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                            .setAvailableSessionCommands(sessionCommands)
                            .setAvailablePlayerCommands(playerCommands)
                            .setCustomLayout(customButtons)
                            .build()
                    }

                    override fun onCustomCommand(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo,
                        customCommand: SessionCommand,
                        args: Bundle
                    ): ListenableFuture<SessionResult> {
                        when (customCommand.customAction) {
                            ACTION_REWIND_15 -> queueManager.seekByDelta(-SEEK_INCREMENT_MS)
                            ACTION_FORWARD_15 -> queueManager.seekByDelta(SEEK_INCREMENT_MS)
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                }
            )
            .build()

        mediaSession = session

        queueManager.attachServicePlayer(player) {
            // Notify connected system controllers whenever queue hasNext/hasPrevious state changes
            mediaSession?.setCustomLayout(customButtons)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        exoPlayer?.let { player ->
            queueManager.detachServicePlayer(player)
            player.release()
        }
        exoPlayer = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    /**
     * Bridges MediaSession transport controls (lock screen / Bluetooth / notification Previous,
     * Next, Rewind 15s, Fast-Forward 15s) directly to [PlaybackQueueManager], which dynamically
     * resolves fresh YouTube audio stream URLs per track.
     */
    private class QueueForwardingPlayer(
        wrapped: Player,
        private val queueManager: PlaybackQueueManager
    ) : ForwardingPlayer(wrapped) {

        override fun getAvailableCommands(): Player.Commands {
            val state = queueManager.uiState.value
            val builder = super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_SEEK_BACK)
                .add(Player.COMMAND_SEEK_FORWARD)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)

            if (state.hasNext) {
                builder
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            }
            return builder.build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return availableCommands.contains(command)
        }

        override fun hasPreviousMediaItem(): Boolean = true

        override fun hasNextMediaItem(): Boolean = queueManager.uiState.value.hasNext

        override fun seekToNext() {
            queueManager.skipToNext()
        }

        override fun seekToNextMediaItem() {
            queueManager.skipToNext()
        }

        override fun seekToPrevious() {
            queueManager.skipToPrevious()
        }

        override fun seekToPreviousMediaItem() {
            queueManager.skipToPrevious()
        }

        override fun seekBack() {
            queueManager.seekByDelta(-SEEK_INCREMENT_MS)
        }

        override fun seekForward() {
            queueManager.seekByDelta(SEEK_INCREMENT_MS)
        }
    }

    companion object {
        private const val SEEK_INCREMENT_MS = 15_000L
        private const val ACTION_REWIND_15 = "com.purestream.app.ACTION_REWIND_15"
        private const val ACTION_FORWARD_15 = "com.purestream.app.ACTION_FORWARD_15"
    }
}
