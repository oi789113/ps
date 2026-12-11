package com.purestream.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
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
import com.purestream.app.data.model.ResolvedStream
import com.purestream.app.data.model.VideoStreamOption
import com.purestream.app.data.remote.DownloaderImpl

/**
 * Controller contract linking [AudioPlaybackService]'s [ExoPlayer] and MediaSource factories
 * with [PlaybackQueueManager] for seamless Pure-Audio <-> Merged-Video switching.
 */
@OptIn(UnstableApi::class)
interface ServicePlayerController {
    val player: ExoPlayer

    fun loadPureAudioSource(
        resolved: ResolvedStream,
        metadata: MediaMetadata,
        startPositionMs: Long,
        playWhenReady: Boolean
    )

    fun loadMergedVideoSource(
        resolved: ResolvedStream,
        videoOption: VideoStreamOption,
        metadata: MediaMetadata,
        startPositionMs: Long,
        playWhenReady: Boolean
    )

    fun setVideoTrackDisabled(disabled: Boolean)

    fun invalidateSessionCommands()
}

/**
 * Native background, lock-screen, and HD video playback engine built on Media3 [MediaSessionService].
 *
 * Capabilities:
 * - Pure audio mode: loads audio-only stream for minimum data & battery usage
 * - Video mode: uses [MergingMediaSource] to combine adaptive HD `videoOnlyStream` (1080p/720p/480p/360p)
 *   with high-bitrate `audioStream` (or falls back to muxed `videoStreams` / HLS)
 * - Zero-interruption background/audio switch via `TrackSelectionParameters.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)`
 * - Automatic audio focus handling, becoming-noisy headphone disconnect auto-pause, and lock-screen transport controls.
 */
@OptIn(UnstableApi::class)
class AudioPlaybackService : MediaSessionService() {

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var serviceController: ServicePlayerController? = null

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

        val defaultMediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(okHttpDataSourceFactory)
        val progressiveMediaSourceFactory = ProgressiveMediaSource.Factory(okHttpDataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(defaultMediaSourceFactory)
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

        val controllerImpl = object : ServicePlayerController {
            override val player: ExoPlayer = player

            override fun loadPureAudioSource(
                resolved: ResolvedStream,
                metadata: MediaMetadata,
                startPositionMs: Long,
                playWhenReady: Boolean
            ) {
                setVideoTrackDisabled(false)
                val audioItemBuilder = MediaItem.Builder()
                    .setMediaId(resolved.track.videoUrl)
                    .setUri(resolved.audioStreamUrl)
                    .setMediaMetadata(metadata)
                resolved.mimeType?.let { audioItemBuilder.setMimeType(it) }

                val audioSource = defaultMediaSourceFactory.createMediaSource(audioItemBuilder.build())
                player.setMediaSource(audioSource, startPositionMs)
                player.playWhenReady = playWhenReady
                player.prepare()
            }

            override fun loadMergedVideoSource(
                resolved: ResolvedStream,
                videoOption: VideoStreamOption,
                metadata: MediaMetadata,
                startPositionMs: Long,
                playWhenReady: Boolean
            ) {
                setVideoTrackDisabled(false)

                val mediaSource = if (videoOption.isVideoOnly) {
                    val videoItemBuilder = MediaItem.Builder()
                        .setMediaId(resolved.track.videoUrl)
                        .setUri(videoOption.videoUrl)
                        .setMediaMetadata(metadata)
                    videoOption.mimeType?.let { videoItemBuilder.setMimeType(it) }

                    val audioItemBuilder = MediaItem.Builder()
                        .setMediaId(resolved.track.videoUrl)
                        .setUri(resolved.audioStreamUrl)
                        .setMediaMetadata(metadata)
                    resolved.mimeType?.let { audioItemBuilder.setMimeType(it) }

                    val videoSource = progressiveMediaSourceFactory.createMediaSource(videoItemBuilder.build())
                    val audioSource = progressiveMediaSourceFactory.createMediaSource(audioItemBuilder.build())

                    // Merge video-only stream with pure audio stream with period offset & duration clipping
                    MergingMediaSource(true, true, videoSource, audioSource)
                } else {
                    // Fallback to muxed video+audio stream or live HLS stream
                    val muxedItemBuilder = MediaItem.Builder()
                        .setMediaId(resolved.track.videoUrl)
                        .setUri(videoOption.videoUrl)
                        .setMediaMetadata(metadata)
                    videoOption.mimeType?.let { muxedItemBuilder.setMimeType(it) }
                    defaultMediaSourceFactory.createMediaSource(muxedItemBuilder.build())
                }

                player.setMediaSource(mediaSource, startPositionMs)
                player.playWhenReady = playWhenReady
                player.prepare()
            }

            override fun setVideoTrackDisabled(disabled: Boolean) {
                val currentlyDisabled = player.trackSelectionParameters
                    .disabledTrackTypes
                    .contains(C.TRACK_TYPE_VIDEO)
                if (currentlyDisabled == disabled) return

                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)
                    .build()
            }

            override fun invalidateSessionCommands() {
                mediaSession?.setCustomLayout(customButtons)
            }
        }

        serviceController = controllerImpl
        queueManager.attachServiceController(controllerImpl)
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
        serviceController?.let { queueManager.detachServiceController(it) }
        serviceController = null
        exoPlayer?.release()
        exoPlayer = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    /**
     * Bridges MediaSession transport controls (lock screen / Bluetooth / notification Previous,
     * Next, Rewind 15s, Fast-Forward 15s) directly to [PlaybackQueueManager].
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
