package com.purestream.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.purestream.app.data.model.PlayerDisplayMode
import com.purestream.app.data.model.ResolvedStream
import com.purestream.app.data.model.SubtitleTrack
import com.purestream.app.data.model.TrackItem
import com.purestream.app.data.model.VideoStreamOption
import com.purestream.app.data.remote.YouTubeRepository
import com.purestream.app.data.repository.LocalRepository
import com.purestream.app.util.FormatUtils
import com.purestream.app.util.YouTubeUrlParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

data class PlaybackUiState(
    val currentTrack: TrackItem? = null,
    val queue: List<TrackItem> = emptyList(),
    val currentIndex: Int = -1,
    val isResolving: Boolean = false,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingSec: Long? = null,
    val audioFormatInfo: String? = null,
    val availableSubtitles: List<SubtitleTrack> = emptyList(),
    val displayMode: PlayerDisplayMode = PlayerDisplayMode.AUDIO,
    val availableVideoOptions: List<VideoStreamOption> = emptyList(),
    val selectedVideoQuality: String? = null,
    val isVideoTrackActive: Boolean = false,
    val resolutionGeneration: Long = 0L
) {
    val hasPrevious: Boolean get() = currentIndex > 0
    val hasNext: Boolean get() = currentIndex >= 0 && currentIndex < queue.lastIndex
}

/**
 * Application-scoped playback queue, dynamic stream resolution, and seamless
 * Audio <-> HD Video (`MergingMediaSource` + `TrackSelectionParameters`) coordinator.
 */
@OptIn(UnstableApi::class)
class PlaybackQueueManager(
    private val appContext: Context,
    private val youTubeRepository: YouTubeRepository,
    private val localRepository: LocalRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _exoPlayerFlow = MutableStateFlow<ExoPlayer?>(null)
    val exoPlayerFlow: StateFlow<ExoPlayer?> = _exoPlayerFlow.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var serviceController: ServicePlayerController? = null
    private val servicePlayer: ExoPlayer? get() = serviceController?.player
    private var mediaController: MediaController? = null

    private var resolveJob: Job? = null
    private var preResolveJob: Job? = null
    private var progressTickerJob: Job? = null
    private var sleepTimerJob: Job? = null

    // Ephemeral in-memory active resolved stream (used for instant Audio <-> Video & quality switching)
    private var activeResolvedStream: ResolvedStream? = null
    private var loadedSourceHasVideo: Boolean = false
    private var loadedVideoQuality: String? = null
    private var isAppInForeground: Boolean = true
    private var preferredVideoQuality: String = "720p"

    // Ephemeral in-memory pre-resolved next stream (valid max 8 min, NEVER persisted to disk/Room)
    private data class PreResolvedSlot(
        val videoUrl: String,
        val resolved: ResolvedStream,
        val timestampMs: Long
    )

    private var preResolvedSlot: PreResolvedSlot? = null
    private var autoRetryUrl: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncPlayerState()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncPlayerState()
            if (playbackState == Player.STATE_ENDED) {
                onCurrentTrackEnded()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val current = _uiState.value.currentTrack
            val resumePos = servicePlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
            // Auto-recover once if direct stream URL expired while paused
            if (current != null && autoRetryUrl != current.videoUrl) {
                autoRetryUrl = current.videoUrl
                emitMessage("媒体直链已过期，正在重新解析最新流...")
                resolveAndStartIndex(
                    index = _uiState.value.currentIndex.coerceAtLeast(0),
                    forceRefresh = true,
                    startPositionMs = resumePos
                )
            } else {
                _uiState.update { it.copy(isPlaying = false, isBuffering = false, isResolving = false) }
                emitMessage("播放出错：${error.localizedMessage ?: "媒体流加载失败"}")
            }
        }
    }

    init {
        startProgressTicker()
    }

    /**
     * Binds a Media3 [MediaController] to [AudioPlaybackService] so the service starts
     * and stays synchronized with system media controls.
     */
    fun ensureMediaControllerConnected() {
        if (mediaController != null) return
        scope.launch {
            try {
                val sessionToken = SessionToken(
                    appContext,
                    ComponentName(appContext, AudioPlaybackService::class.java)
                )
                mediaController = MediaController.Builder(appContext, sessionToken)
                    .buildAsync()
                    .await()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }

    internal fun attachServiceController(controller: ServicePlayerController) {
        serviceController?.player?.removeListener(playerListener)
        serviceController = controller
        _exoPlayerFlow.value = controller.player
        controller.player.addListener(playerListener)
        controller.player.setPlaybackSpeed(_uiState.value.playbackSpeed)
        syncPlayerState()
    }

    internal fun detachServiceController(controller: ServicePlayerController) {
        if (serviceController === controller) {
            controller.player.removeListener(playerListener)
            serviceController = null
            _exoPlayerFlow.value = null
        }
    }

    private suspend fun awaitServiceController(): ServicePlayerController? {
        serviceController?.let { return it }
        ensureMediaControllerConnected()
        repeat(40) {
            serviceController?.let { return it }
            delay(50)
        }
        return serviceController
    }

    // --- Seamless Mode, Quality & Foreground/Background Switching ---

    /**
     * Switches between [PlayerDisplayMode.VIDEO], [PlayerDisplayMode.AUDIO], and [PlayerDisplayMode.SUBTITLE].
     * - Video -> Audio/Subtitle: dynamically disables `C.TRACK_TYPE_VIDEO` via `TrackSelectionParameters`
     *   so audio plays without interruption while stopping video bandwidth immediately.
     * - Audio/Subtitle -> Video: if already loaded with video source, re-enables `C.TRACK_TYPE_VIDEO`;
     *   if started as pure audio, records `currentPosition` and seamlessly swaps to `MergingMediaSource`.
     */
    fun setDisplayMode(newMode: PlayerDisplayMode) {
        val currentState = _uiState.value
        if (currentState.displayMode == newMode) return

        _uiState.update { it.copy(displayMode = newMode) }

        if (currentState.isResolving) return
        val controller = serviceController ?: return
        val resolved = activeResolvedStream ?: return

        if (newMode == PlayerDisplayMode.VIDEO) {
            if (!isAppInForeground) return
            val targetOption = findChosenVideoOption(resolved)
            if (targetOption == null) {
                emitMessage("该内容暂无可用视频画面流，保持纯音频播放")
                _uiState.update { it.copy(displayMode = PlayerDisplayMode.AUDIO, isVideoTrackActive = false) }
                return
            }

            if (loadedSourceHasVideo && loadedVideoQuality == targetOption.qualityLabel) {
                controller.setVideoTrackDisabled(false)
                _uiState.update {
                    it.copy(
                        selectedVideoQuality = targetOption.qualityLabel,
                        isVideoTrackActive = true
                    )
                }
            } else {
                val savedPos = controller.player.currentPosition
                    .coerceAtLeast(currentState.positionMs)
                val shouldPlay = controller.player.isPlaying ||
                    controller.player.playWhenReady ||
                    currentState.isPlaying

                controller.loadMergedVideoSource(
                    resolved = resolved,
                    videoOption = targetOption,
                    metadata = buildMediaMetadata(resolved.track),
                    startPositionMs = savedPos,
                    playWhenReady = shouldPlay
                )
                controller.player.setPlaybackSpeed(_uiState.value.playbackSpeed)
                loadedSourceHasVideo = true
                loadedVideoQuality = targetOption.qualityLabel
                _uiState.update {
                    it.copy(
                        selectedVideoQuality = targetOption.qualityLabel,
                        isVideoTrackActive = true
                    )
                }
            }
        } else {
            // Switching to AUDIO or SUBTITLE mode: disable video track seamlessly without breaking audio
            if (loadedSourceHasVideo) {
                controller.setVideoTrackDisabled(true)
            }
            _uiState.update { it.copy(isVideoTrackActive = false) }
        }
    }

    /**
     * Switches video resolution (e.g. 1080p / 720p / 480p / 360p) while preserving exact playback position.
     */
    fun selectVideoQuality(qualityLabel: String) {
        preferredVideoQuality = qualityLabel
        val resolved = activeResolvedStream
        val option = resolved?.videoOptions?.firstOrNull { it.qualityLabel == qualityLabel }
        if (resolved == null || option == null) {
            _uiState.update { it.copy(selectedVideoQuality = qualityLabel) }
            return
        }

        val currentState = _uiState.value
        val nextMode = if (currentState.displayMode == PlayerDisplayMode.VIDEO) {
            PlayerDisplayMode.VIDEO
        } else {
            PlayerDisplayMode.VIDEO
        }

        _uiState.update {
            it.copy(
                displayMode = nextMode,
                selectedVideoQuality = option.qualityLabel
            )
        }

        val controller = serviceController ?: return
        if (!isAppInForeground || currentState.isResolving) return

        if (loadedSourceHasVideo && loadedVideoQuality == option.qualityLabel) {
            controller.setVideoTrackDisabled(false)
            _uiState.update { it.copy(isVideoTrackActive = true) }
            return
        }

        val savedPos = controller.player.currentPosition
            .coerceAtLeast(currentState.positionMs)
        val shouldPlay = controller.player.isPlaying ||
            controller.player.playWhenReady ||
            currentState.isPlaying

        controller.loadMergedVideoSource(
            resolved = resolved,
            videoOption = option,
            metadata = buildMediaMetadata(resolved.track),
            startPositionMs = savedPos,
            playWhenReady = shouldPlay
        )
        controller.player.setPlaybackSpeed(_uiState.value.playbackSpeed)
        loadedSourceHasVideo = true
        loadedVideoQuality = option.qualityLabel
        _uiState.update { it.copy(isVideoTrackActive = true) }
        emitMessage("已切换画质至 ${option.qualityLabel}")
    }

    /**
     * Called from `MainActivity.onStart` / `MainActivity.onStop`.
     * When entering background or lock screen, immediately disables `C.TRACK_TYPE_VIDEO` so video
     * downloading and decoding stop while audio continues uninterrupted; restores video on return.
     */
    fun onAppForegroundChanged(inForeground: Boolean) {
        if (isAppInForeground == inForeground) return
        isAppInForeground = inForeground

        val controller = serviceController ?: return
        val currentState = _uiState.value

        if (!inForeground) {
            if (loadedSourceHasVideo) {
                controller.setVideoTrackDisabled(true)
            }
            _uiState.update { it.copy(isVideoTrackActive = false) }
        } else {
            if (currentState.displayMode == PlayerDisplayMode.VIDEO && !currentState.isResolving) {
                val resolved = activeResolvedStream ?: return
                val option = findChosenVideoOption(resolved) ?: return

                if (loadedSourceHasVideo && loadedVideoQuality == option.qualityLabel) {
                    controller.setVideoTrackDisabled(false)
                    _uiState.update { it.copy(isVideoTrackActive = true) }
                } else {
                    // Track advanced while screen was locked (loaded pure audio in background): upgrade seamlessly
                    val savedPos = controller.player.currentPosition
                        .coerceAtLeast(currentState.positionMs)
                    val shouldPlay = controller.player.isPlaying || controller.player.playWhenReady
                    controller.loadMergedVideoSource(
                        resolved = resolved,
                        videoOption = option,
                        metadata = buildMediaMetadata(resolved.track),
                        startPositionMs = savedPos,
                        playWhenReady = shouldPlay
                    )
                    controller.player.setPlaybackSpeed(_uiState.value.playbackSpeed)
                    loadedSourceHasVideo = true
                    loadedVideoQuality = option.qualityLabel
                    _uiState.update {
                        it.copy(
                            selectedVideoQuality = option.qualityLabel,
                            isVideoTrackActive = true
                        )
                    }
                }
            }
        }
    }

    // --- Public Playback Actions ---

    fun playTrack(track: TrackItem) {
        playQueue(listOf(track), startIndex = 0)
    }

    /**
     * Plays a direct YouTube URL entered into search box or received via Android Share (ACTION_SEND).
     */
    fun playDirectUrl(rawUrl: String) {
        val canonicalUrl = YouTubeUrlParser.extractYouTubeVideoUrl(rawUrl)
            ?: YouTubeUrlParser.normalizeVideoUrl(rawUrl)

        val placeholder = TrackItem(
            videoUrl = canonicalUrl,
            title = "正在解析 YouTube 媒体流...",
            uploaderName = canonicalUrl
        )
        playQueue(listOf(placeholder), startIndex = 0)
    }

    fun playQueue(tracks: List<TrackItem>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val validIndex = startIndex.coerceIn(0, tracks.lastIndex)
        preResolvedSlot = null
        preResolveJob?.cancel()

        _uiState.update {
            it.copy(
                queue = tracks,
                currentIndex = validIndex,
                currentTrack = tracks[validIndex],
                positionMs = 0L,
                durationMs = tracks[validIndex].durationSeconds * 1000L,
                audioFormatInfo = null,
                availableVideoOptions = emptyList(),
                isVideoTrackActive = false
            )
        }
        serviceController?.invalidateSessionCommands()
        resolveAndStartIndex(validIndex)
    }

    fun enqueueNext(track: TrackItem) {
        val currentState = _uiState.value
        if (currentState.queue.isEmpty() || currentState.currentIndex < 0) {
            playTrack(track)
            emitMessage("开始播放：${track.title}")
            return
        }

        val mutableQueue = currentState.queue.toMutableList()
        val insertIndex = (currentState.currentIndex + 1).coerceAtMost(mutableQueue.size)
        mutableQueue.add(insertIndex, track)

        preResolvedSlot = null
        preResolveJob?.cancel()

        _uiState.update { it.copy(queue = mutableQueue) }
        serviceController?.invalidateSessionCommands()
        emitMessage("已设为下一首播放：${track.title}")
    }

    fun togglePlayPause() {
        val state = _uiState.value
        if (state.isResolving) return
        val player = servicePlayer
        if (player == null) {
            if (state.currentIndex >= 0) {
                resolveAndStartIndex(state.currentIndex, startPositionMs = state.positionMs)
            }
            return
        }

        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.mediaItemCount == 0) {
                if (state.currentIndex >= 0) {
                    resolveAndStartIndex(state.currentIndex, startPositionMs = state.positionMs)
                }
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                player.play()
            }
        }
    }

    fun pause() {
        servicePlayer?.pause()
    }

    fun skipToNext() {
        val state = _uiState.value
        if (!state.hasNext) {
            emitMessage("已经是队列最后一首")
            return
        }
        val nextIndex = state.currentIndex + 1
        _uiState.update {
            it.copy(
                currentIndex = nextIndex,
                currentTrack = it.queue[nextIndex],
                positionMs = 0L,
                durationMs = it.queue[nextIndex].durationSeconds * 1000L,
                audioFormatInfo = null,
                availableVideoOptions = emptyList(),
                isVideoTrackActive = false
            )
        }
        serviceController?.invalidateSessionCommands()
        resolveAndStartIndex(nextIndex)
    }

    fun skipToPrevious() {
        val player = servicePlayer
        val state = _uiState.value
        if ((player?.currentPosition ?: 0L) > 3_500L || !state.hasPrevious) {
            seekTo(0L)
            return
        }
        val prevIndex = state.currentIndex - 1
        _uiState.update {
            it.copy(
                currentIndex = prevIndex,
                currentTrack = it.queue[prevIndex],
                positionMs = 0L,
                durationMs = it.queue[prevIndex].durationSeconds * 1000L,
                audioFormatInfo = null,
                availableVideoOptions = emptyList(),
                isVideoTrackActive = false
            )
        }
        serviceController?.invalidateSessionCommands()
        resolveAndStartIndex(prevIndex)
    }

    fun jumpToQueueIndex(index: Int) {
        val state = _uiState.value
        if (index !in state.queue.indices) return
        _uiState.update {
            it.copy(
                currentIndex = index,
                currentTrack = it.queue[index],
                positionMs = 0L,
                durationMs = it.queue[index].durationSeconds * 1000L,
                audioFormatInfo = null,
                availableVideoOptions = emptyList(),
                isVideoTrackActive = false
            )
        }
        serviceController?.invalidateSessionCommands()
        resolveAndStartIndex(index)
    }

    fun seekTo(positionMs: Long) {
        val player = servicePlayer ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            ?: _uiState.value.durationMs
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        player.seekTo(target)
        _uiState.update { it.copy(positionMs = target) }
    }

    fun seekByDelta(deltaMs: Long) {
        val current = servicePlayer?.currentPosition ?: _uiState.value.positionMs
        seekTo(current + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        servicePlayer?.setPlaybackSpeed(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    /**
     * Configures or cancels the background sleep timer (15 / 30 / 60 minutes, or null/0 to cancel).
     */
    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingSec = null) }
            emitMessage("已取消定时关闭")
            return
        }

        val totalSeconds = minutes * 60L
        _uiState.update { it.copy(sleepTimerRemainingSec = totalSeconds) }
        emitMessage("定时关闭已开启：$minutes 分钟后暂停播放")

        sleepTimerJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 0 && isActive) {
                delay(1_000L)
                remaining--
                _uiState.update { it.copy(sleepTimerRemainingSec = remaining) }
            }
            if (remaining <= 0L) {
                servicePlayer?.pause()
                _uiState.update { it.copy(sleepTimerRemainingSec = null) }
                emitMessage("定时关闭时间到，已自动暂停播放")
            }
        }
    }

    fun emitMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    // --- Internal Dynamic Resolution & Pre-fetch ---

    private fun resolveAndStartIndex(
        index: Int,
        forceRefresh: Boolean = false,
        startPositionMs: Long = 0L
    ) {
        val queueSnapshot = _uiState.value.queue
        val targetTrack = queueSnapshot.getOrNull(index) ?: return

        resolveJob?.cancel()
        resolveJob = scope.launch {
            activeResolvedStream = null
            loadedSourceHasVideo = false
            loadedVideoQuality = null

            _uiState.update {
                it.copy(
                    isResolving = true,
                    currentTrack = targetTrack,
                    currentIndex = index,
                    availableSubtitles = emptyList(),
                    availableVideoOptions = emptyList(),
                    isVideoTrackActive = false
                )
            }
            servicePlayer?.pause()

            val cachedPreResolved = preResolvedSlot?.takeIf { slot ->
                !forceRefresh &&
                    slot.videoUrl == targetTrack.videoUrl &&
                    (System.currentTimeMillis() - slot.timestampMs) < PRE_RESOLVE_TTL_MS
            }

            val result = if (cachedPreResolved != null) {
                preResolvedSlot = null
                Result.success(cachedPreResolved.resolved)
            } else {
                youTubeRepository.resolveAudioStream(targetTrack.videoUrl)
            }

            result.onSuccess { resolved ->
                autoRetryUrl = null
                activeResolvedStream = resolved
                val enrichedTrack = resolved.track
                val formatBadge = buildString {
                    append(resolved.formatSuffix.uppercase(Locale.ROOT))
                    if (resolved.bitrateKbps > 0) {
                        append(" · ${resolved.bitrateKbps} kbps")
                    }
                }

                val chosenVideoOption = findChosenVideoOption(resolved)

                _uiState.update { state ->
                    val updatedQueue = state.queue.toMutableList()
                    if (index in updatedQueue.indices &&
                        updatedQueue[index].videoUrl == targetTrack.videoUrl
                    ) {
                        updatedQueue[index] = enrichedTrack
                    }
                    state.copy(
                        currentTrack = enrichedTrack,
                        queue = updatedQueue,
                        isResolving = false,
                        durationMs = (enrichedTrack.durationSeconds * 1000L).coerceAtLeast(state.durationMs),
                        audioFormatInfo = formatBadge,
                        availableSubtitles = resolved.subtitles,
                        availableVideoOptions = resolved.videoOptions,
                        selectedVideoQuality = chosenVideoOption?.qualityLabel,
                        resolutionGeneration = state.resolutionGeneration + 1L
                    )
                }

                val controller = awaitServiceController()
                if (controller == null) {
                    _uiState.update { it.copy(isResolving = false) }
                    emitMessage("播放服务启动失败，请重试")
                    return@onSuccess
                }

                val metadata = buildMediaMetadata(enrichedTrack)

                if (_uiState.value.displayMode == PlayerDisplayMode.VIDEO &&
                    isAppInForeground &&
                    chosenVideoOption != null
                ) {
                    controller.loadMergedVideoSource(
                        resolved = resolved,
                        videoOption = chosenVideoOption,
                        metadata = metadata,
                        startPositionMs = startPositionMs,
                        playWhenReady = true
                    )
                    loadedSourceHasVideo = true
                    loadedVideoQuality = chosenVideoOption.qualityLabel
                    _uiState.update { it.copy(isVideoTrackActive = true) }
                } else {
                    controller.loadPureAudioSource(
                        resolved = resolved,
                        metadata = metadata,
                        startPositionMs = startPositionMs,
                        playWhenReady = true
                    )
                    loadedSourceHasVideo = false
                    loadedVideoQuality = null
                    _uiState.update { it.copy(isVideoTrackActive = false) }
                }

                controller.player.setPlaybackSpeed(_uiState.value.playbackSpeed)
                controller.invalidateSessionCommands()

                // Record / bump deduplicated history entry in Room
                launch(Dispatchers.IO) {
                    runCatching {
                        localRepository.recordPlaybackHistory(enrichedTrack)
                    }
                }
            }.onFailure { throwable ->
                _uiState.update { it.copy(isResolving = false, isBuffering = false, isPlaying = false) }
                emitMessage(FormatUtils.friendlyErrorMessage(throwable))

                val latestState = _uiState.value
                if (latestState.queue.size > 1 && latestState.hasNext) {
                    delay(1_200L)
                    skipToNext()
                }
            }
        }
    }

    private fun findChosenVideoOption(resolved: ResolvedStream): VideoStreamOption? {
        val options = resolved.videoOptions
        if (options.isEmpty()) return null
        val selectedLabel = _uiState.value.selectedVideoQuality ?: preferredVideoQuality
        options.firstOrNull { it.qualityLabel == selectedLabel }?.let { return it }
        options.firstOrNull { it.qualityLabel == preferredVideoQuality }?.let { return it }
        resolved.defaultVideoQuality?.let { def ->
            options.firstOrNull { it.qualityLabel == def }?.let { return it }
        }
        return options.first()
    }

    private fun buildMediaMetadata(track: TrackItem): MediaMetadata {
        val builder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.uploaderName)
            .setDisplayTitle(track.title)
            .setSubtitle(track.uploaderName)
            .setExtras(
                Bundle().apply {
                    putString("videoUrl", track.videoUrl)
                    putString("uploaderUrl", track.uploaderUrl)
                }
            )
        if (track.thumbnailUrl.isNotBlank()) {
            builder.setArtworkUri(Uri.parse(track.thumbnailUrl))
        }
        return builder.build()
    }

    private fun onCurrentTrackEnded() {
        val state = _uiState.value
        if (state.hasNext) {
            skipToNext()
        } else {
            _uiState.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
        }
    }

    private fun maybePreResolveNextTrack(positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        val remainingMs = durationMs - positionMs
        if (remainingMs !in 1L..PRE_RESOLVE_LEAD_TIME_MS) return

        val state = _uiState.value
        if (!state.hasNext) return
        val nextTrack = state.queue.getOrNull(state.currentIndex + 1) ?: return

        val existing = preResolvedSlot
        if (existing != null &&
            existing.videoUrl == nextTrack.videoUrl &&
            (System.currentTimeMillis() - existing.timestampMs) < PRE_RESOLVE_TTL_MS
        ) {
            return
        }
        if (preResolveJob?.isActive == true) return

        preResolveJob = scope.launch {
            youTubeRepository.resolveAudioStream(nextTrack.videoUrl).onSuccess { resolved ->
                preResolvedSlot = PreResolvedSlot(
                    videoUrl = nextTrack.videoUrl,
                    resolved = resolved,
                    timestampMs = System.currentTimeMillis()
                )
            }
        }
    }

    private fun syncPlayerState() {
        val player = servicePlayer ?: return
        val rawDuration = player.duration
        val fallbackDuration = (_uiState.value.currentTrack?.durationSeconds ?: 0L) * 1000L
        val resolvedDuration = if (rawDuration != C.TIME_UNSET && rawDuration > 0L) {
            rawDuration
        } else {
            fallbackDuration
        }
        val pos = player.currentPosition.coerceAtLeast(0L)
        val buffering = player.playbackState == Player.STATE_BUFFERING

        _uiState.update {
            it.copy(
                isPlaying = player.isPlaying,
                isBuffering = buffering,
                positionMs = pos,
                durationMs = resolvedDuration
            )
        }
    }

    private fun startProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = scope.launch {
            while (isActive) {
                val player = servicePlayer
                if (player != null && (player.isPlaying || player.playbackState == Player.STATE_BUFFERING)) {
                    syncPlayerState()
                    val current = _uiState.value
                    maybePreResolveNextTrack(current.positionMs, current.durationMs)
                }
                delay(250L)
            }
        }
    }

    companion object {
        private const val PRE_RESOLVE_LEAD_TIME_MS = 25_000L
        private const val PRE_RESOLVE_TTL_MS = 8 * 60 * 1000L
    }
}
