package com.purestream.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.purestream.app.data.model.ChannelItem
import com.purestream.app.data.model.PlayerDisplayMode
import com.purestream.app.data.model.SubtitleCue
import com.purestream.app.data.model.SubtitleTrack
import com.purestream.app.data.model.TrackItem
import com.purestream.app.data.model.VideoStreamOption
import com.purestream.app.playback.PlaybackUiState
import com.purestream.app.ui.SubtitleUiState
import com.purestream.app.util.FormatUtils
import kotlinx.coroutines.delay
import java.util.Locale

private val SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private val SLEEP_TIMER_MINUTES = listOf(15, 30, 60)
private const val USER_SCROLL_HOLD_MS = 3_000L

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun FullPlayerScreen(
    playbackState: PlaybackUiState,
    subtitleState: SubtitleUiState,
    exoPlayer: ExoPlayer?,
    isAuthorSubscribed: Boolean,
    onCollapse: () -> Unit,
    onSelectDisplayMode: (PlayerDisplayMode) -> Unit,
    onSelectVideoQuality: (String) -> Unit,
    onSelectSubtitleTrack: (SubtitleTrack?) -> Unit,
    onRetrySubtitleLoad: () -> Unit,
    onSubtitleCueClick: (SubtitleCue) -> Unit,
    onToggleAuthorSubscribe: () -> Unit,
    onOpenAuthorChannel: (ChannelItem) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onRewind15: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onForward15: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectSleepTimer: (Int?) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onJumpToQueueIndex: (Int) -> Unit
) {
    val track = playbackState.currentTrack ?: return
    val context = LocalContext.current
    val view = LocalView.current

    var isLandscapeFullscreen by rememberSaveable { mutableStateOf(false) }

    // Automatically exit landscape fullscreen if user switches away from VIDEO mode
    LaunchedEffect(playbackState.displayMode) {
        if (playbackState.displayMode != PlayerDisplayMode.VIDEO && isLandscapeFullscreen) {
            isLandscapeFullscreen = false
        }
    }

    // Manage orientation & immersive system bars for Landscape Fullscreen mode
    DisposableEffect(isLandscapeFullscreen) {
        val activity = context.findActivity()
        val window = activity?.window
        val insetsController = if (window != null) {
            WindowCompat.getInsetsController(window, view)
        } else {
            null
        }

        if (isLandscapeFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }

        onDispose {
            if (!isLandscapeFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                insetsController?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Always restore unspecified orientation & system bars when FullPlayerScreen leaves composition
    DisposableEffect(Unit) {
        onDispose {
            val activity = context.findActivity()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                WindowCompat.getInsetsController(win, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler {
        if (isLandscapeFullscreen) {
            isLandscapeFullscreen = false
        } else {
            onCollapse()
        }
    }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragFraction by remember { mutableFloatStateOf(0f) }

    var showSpeedDialog by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }

    val activeSubtitleCue = if (!subtitleState.isDisabledByUser && subtitleState.selectedTrack != null) {
        subtitleState.cues.getOrNull(subtitleState.activeCueIndex)
    } else {
        null
    }

    if (isLandscapeFullscreen && playbackState.displayMode == PlayerDisplayMode.VIDEO) {
        LandscapeFullscreenVideoPlayer(
            track = track,
            playbackState = playbackState,
            exoPlayer = exoPlayer,
            activeSubtitleCue = activeSubtitleCue,
            onExitFullscreen = { isLandscapeFullscreen = false },
            onTogglePlayPause = onTogglePlayPause,
            onRewind15 = onRewind15,
            onForward15 = onForward15,
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            onSeekTo = onSeekTo,
            onOpenQualitySheet = { showQualitySheet = true },
            onOpenSubtitleSheet = { showSubtitleSheet = true },
            onOpenSpeedDialog = { showSpeedDialog = true }
        )
    } else {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top bar: Collapse | 3-Way Mode Switcher (视频 / 音频 / 字幕) | CC & Queue Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onCollapse) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "收起播放器",
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        PlayerDisplayModeSwitcher(
                            currentMode = playbackState.displayMode,
                            onSelectMode = onSelectDisplayMode
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val statusSubtitle = when (playbackState.displayMode) {
                            PlayerDisplayMode.VIDEO -> buildString {
                                append(playbackState.selectedVideoQuality ?: "高清视频")
                                playbackState.audioFormatInfo?.let { append(" + $it") }
                            }
                            PlayerDisplayMode.AUDIO, PlayerDisplayMode.SUBTITLE -> {
                                "纯音频省流 · ${playbackState.audioFormatInfo ?: "实时音频直链"}"
                            }
                        }
                        Text(
                            text = statusSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(onClick = { showSubtitleSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.ClosedCaption,
                            contentDescription = "字幕语言选择",
                            tint = if (subtitleState.selectedTrack != null && !subtitleState.isDisabledByUser) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    IconButton(onClick = { showQueueDialog = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = "播放队列"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Central Hero Area: VIDEO | AUDIO (Cover) | SUBTITLE (Lyrics)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    when (playbackState.displayMode) {
                        PlayerDisplayMode.VIDEO -> {
                            PortraitVideoHeroSection(
                                playbackState = playbackState,
                                exoPlayer = exoPlayer,
                                activeSubtitleCue = activeSubtitleCue,
                                onOpenQualitySheet = { showQualitySheet = true },
                                onEnterFullscreen = { isLandscapeFullscreen = true },
                                onSwitchToAudio = { onSelectDisplayMode(PlayerDisplayMode.AUDIO) }
                            )
                        }

                        PlayerDisplayMode.AUDIO -> {
                            CoverHeroSection(
                                track = track,
                                activeSubtitleCue = activeSubtitleCue,
                                hasVideoOptions = playbackState.availableVideoOptions.isNotEmpty(),
                                onSwitchToVideo = { onSelectDisplayMode(PlayerDisplayMode.VIDEO) },
                                onSwitchToSubtitles = { onSelectDisplayMode(PlayerDisplayMode.SUBTITLE) }
                            )
                        }

                        PlayerDisplayMode.SUBTITLE -> {
                            LyricsSubtitleSection(
                                isTrackResolving = playbackState.isResolving,
                                subtitleState = subtitleState,
                                onCueClick = onSubtitleCueClick,
                                onOpenLanguageSheet = { showSubtitleSheet = true },
                                onRetryLoad = onRetrySubtitleLoad,
                                onSwitchToCover = { onSelectDisplayMode(PlayerDisplayMode.AUDIO) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Title + Author + Quick Subscribe Row
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = track.uploaderUrl.isNotBlank()) {
                                onOpenAuthorChannel(
                                    ChannelItem(
                                        channelUrl = track.uploaderUrl,
                                        name = track.uploaderName,
                                        avatarUrl = track.uploaderAvatarUrl
                                    )
                                )
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = track.uploaderName.ifBlank { "未知作者" },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    if (isAuthorSubscribed) {
                        FilledTonalButton(
                            onClick = onToggleAuthorSubscribe,
                            enabled = track.uploaderUrl.isNotBlank()
                        ) {
                            Text("已订阅")
                        }
                    } else {
                        Button(
                            onClick = onToggleAuthorSubscribe,
                            enabled = track.uploaderUrl.isNotBlank()
                        ) {
                            Text("订阅频道")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Draggable Progress Bar
                val durationMs = playbackState.durationMs.coerceAtLeast(0L)
                val liveFraction = if (durationMs > 0L) {
                    (playbackState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val displayedFraction = if (isDraggingSlider) sliderDragFraction else liveFraction
                val displayedPosMs = if (isDraggingSlider) {
                    (sliderDragFraction * durationMs).toLong()
                } else {
                    playbackState.positionMs
                }

                Slider(
                    value = displayedFraction,
                    onValueChange = { value ->
                        isDraggingSlider = true
                        sliderDragFraction = value
                    },
                    onValueChangeFinished = {
                        val targetMs = (sliderDragFraction * durationMs).toLong()
                        isDraggingSlider = false
                        onSeekTo(targetMs)
                    },
                    enabled = durationMs > 0L && !playbackState.isResolving,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = FormatUtils.formatMillis(displayedPosMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = FormatUtils.formatMillis(durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Primary Transport Controls: Prev | -15s | Play/Pause | +15s | Next
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "上一首",
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = onRewind15,
                            enabled = !playbackState.isResolving,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay10,
                                contentDescription = "快退 15 秒",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = "-15s",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        modifier = Modifier.size(68.dp)
                    ) {
                        if (playbackState.isResolving || playbackState.isBuffering) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 3.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (playbackState.isPlaying) {
                                    Icons.Default.Pause
                                } else {
                                    Icons.Default.PlayArrow
                                },
                                contentDescription = if (playbackState.isPlaying) "暂停" else "播放",
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = onForward15,
                            enabled = !playbackState.isResolving,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forward10,
                                contentDescription = "快进 15 秒",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = "+15s",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = onSkipNext,
                        enabled = playbackState.hasNext && !playbackState.isResolving,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "下一首",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Secondary Actions: Quality (when video available) | Speed | Timer | Add to Playlist
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (playbackState.availableVideoOptions.isNotEmpty()) {
                        AssistChip(
                            onClick = { showQualitySheet = true },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.HighQuality,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (playbackState.displayMode == PlayerDisplayMode.VIDEO) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            },
                            label = {
                                Text(text = playbackState.selectedVideoQuality ?: "画质")
                            }
                        )
                    }

                    AssistChip(
                        onClick = { showSpeedDialog = true },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Speed,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = String.format(Locale.US, "%.2fx", playbackState.playbackSpeed)
                                    .replace(".00x", ".0x")
                                    .replace("0x", "x")
                                    .let { if (it.endsWith(".x")) it.replace(".x", ".0x") else it }
                            )
                        }
                    )

                    val timerSec = playbackState.sleepTimerRemainingSec
                    AssistChip(
                        onClick = { showTimerDialog = true },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Bedtime,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = if (timerSec != null) {
                                    FormatUtils.formatDuration(timerSec)
                                } else {
                                    "定时"
                                }
                            )
                        }
                    )

                    AssistChip(
                        onClick = { onAddToPlaylist(track) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.PlaylistAdd,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("收藏") }
                    )
                }
            }
        }
    }

    // Video Quality Picker ModalBottomSheet
    if (showQualitySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            sheetState = sheetState
        ) {
            VideoQualityPickerContent(
                options = playbackState.availableVideoOptions,
                selectedQuality = playbackState.selectedVideoQuality,
                isPureAudioMode = playbackState.displayMode != PlayerDisplayMode.VIDEO,
                onSelectQuality = { quality ->
                    onSelectVideoQuality(quality)
                    showQualitySheet = false
                },
                onSwitchToPureAudio = {
                    isLandscapeFullscreen = false
                    onSelectDisplayMode(PlayerDisplayMode.AUDIO)
                    showQualitySheet = false
                }
            )
        }
    }

    // Subtitle Track Selector ModalBottomSheet
    if (showSubtitleSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSubtitleSheet = false },
            sheetState = sheetState
        ) {
            SubtitleTrackPickerContent(
                availableTracks = subtitleState.availableTracks,
                selectedTrack = subtitleState.selectedTrack.takeIf { !subtitleState.isDisabledByUser },
                onSelectTrack = { chosen ->
                    onSelectSubtitleTrack(chosen)
                    showSubtitleSheet = false
                }
            )
        }
    }

    // Speed Selection Dialog (0.75x / 1.0x / 1.25x / 1.5x / 2.0x)
    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("播放倍速") },
            text = {
                Column {
                    SPEED_OPTIONS.forEach { speed ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectSpeed(speed)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = kotlin.math.abs(playbackState.playbackSpeed - speed) < 0.01f,
                                onClick = {
                                    onSelectSpeed(speed)
                                    showSpeedDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "${speed}x")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }

    // Sleep Timer Dialog (15 / 30 / 60 minutes + Off)
    if (showTimerDialog) {
        AlertDialog(
            onDismissRequest = { showTimerDialog = false },
            title = { Text("定时关闭") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SLEEP_TIMER_MINUTES.forEach { mins ->
                        TextButton(
                            onClick = {
                                onSelectSleepTimer(mins)
                                showTimerDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("$mins 分钟后自动暂停")
                        }
                    }
                    if (playbackState.sleepTimerRemainingSec != null) {
                        TextButton(
                            onClick = {
                                onSelectSleepTimer(null)
                                showTimerDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "取消当前定时关闭",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimerDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }

    // Active Playback Queue Dialog
    if (showQueueDialog) {
        AlertDialog(
            onDismissRequest = { showQueueDialog = false },
            title = {
                Text("当前播放队列（${playbackState.currentIndex + 1}/${playbackState.queue.size}）")
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    itemsIndexed(playbackState.queue) { idx, item ->
                        val isCurrent = idx == playbackState.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onJumpToQueueIndex(idx)
                                    showQueueDialog = false
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isCurrent) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text(
                                    text = "${idx + 1}.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.uploaderName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQueueDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }
}

@Composable
private fun PlayerDisplayModeSwitcher(
    currentMode: PlayerDisplayMode,
    onSelectMode: (PlayerDisplayMode) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerDisplayMode.entries.forEach { mode ->
                ModePillButton(
                    label = mode.label,
                    selected = currentMode == mode,
                    onClick = { onSelectMode(mode) }
                )
            }
        }
    }
}

@Composable
private fun ModePillButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "modePillBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "modePillText"
    )

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = textColor
        )
    }
}

/**
 * Media3 [PlayerView] Compose wrapper with built-in controls disabled so it blends seamlessly
 * with our Material 3 Compose controls and in-video subtitle overlay.
 */
@OptIn(UnstableApi::class)
@Composable
private fun ExoVideoSurface(
    exoPlayer: ExoPlayer?,
    keepScreenOn: Boolean,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setKeepContentOnPlayerReset(true)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { playerView ->
            if (playerView.player !== exoPlayer) {
                playerView.player = exoPlayer
            }
            playerView.keepScreenOn = keepScreenOn
        },
        onRelease = { playerView ->
            playerView.player = null
        }
    )
}

@Composable
private fun PortraitVideoHeroSection(
    playbackState: PlaybackUiState,
    exoPlayer: ExoPlayer?,
    activeSubtitleCue: SubtitleCue?,
    onOpenQualitySheet: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onSwitchToAudio: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            ExoVideoSurface(
                exoPlayer = exoPlayer,
                keepScreenOn = playbackState.isPlaying,
                modifier = Modifier.fillMaxSize()
            )

            if (playbackState.isResolving || playbackState.isBuffering) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.size(36.dp),
                    strokeWidth = 3.dp
                )
            }

            // Top-right quick toolbar inside video: Pure-Audio power-saver button & Quality button
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VideoOverlayChip(
                    label = "切纯音频",
                    onClick = onSwitchToAudio
                )
                VideoOverlayChip(
                    label = playbackState.selectedVideoQuality ?: "画质",
                    onClick = onOpenQualitySheet
                )
            }

            // Bottom-right Landscape Fullscreen trigger
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clickable(onClick = onEnterFullscreen)
            ) {
                Icon(
                    imageVector = Icons.Default.Fullscreen,
                    contentDescription = "横屏全屏",
                    tint = Color.White,
                    modifier = Modifier
                        .padding(6.dp)
                        .size(22.dp)
                )
            }

            // Bottom center In-Video Synchronized Subtitle Overlay (semi-transparent black bg + white text)
            if (activeSubtitleCue != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 14.dp, end = 46.dp, bottom = 10.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = activeSubtitleCue.text,
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "锁屏或退至后台时将自动关闭视频流、零断流继续省流听音频",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun VideoOverlayChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        color = Color.Black.copy(alpha = 0.62f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

/**
 * Immersive Landscape Fullscreen video player with auto-hiding HUD controls,
 * quality/CC/speed switchers, and bottom synchronized subtitle overlay.
 */
@Composable
private fun LandscapeFullscreenVideoPlayer(
    track: TrackItem,
    playbackState: PlaybackUiState,
    exoPlayer: ExoPlayer?,
    activeSubtitleCue: SubtitleCue?,
    onExitFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onRewind15: () -> Unit,
    onForward15: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onOpenQualitySheet: () -> Unit,
    onOpenSubtitleSheet: () -> Unit,
    onOpenSpeedDialog: () -> Unit
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteractionTick by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragFraction by remember { mutableFloatStateOf(0f) }

    // Auto-hide HUD after 3.5 seconds while playing and not dragging slider
    LaunchedEffect(controlsVisible, playbackState.isPlaying, isDraggingSlider, lastInteractionTick) {
        if (controlsVisible && playbackState.isPlaying && !isDraggingSlider) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                controlsVisible = !controlsVisible
                lastInteractionTick = SystemClock.elapsedRealtime()
            },
        contentAlignment = Alignment.Center
    ) {
        ExoVideoSurface(
            exoPlayer = exoPlayer,
            keepScreenOn = playbackState.isPlaying,
            modifier = Modifier.fillMaxSize()
        )

        if (playbackState.isResolving || playbackState.isBuffering) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.size(44.dp),
                strokeWidth = 3.5.dp
            )
        }

        // In-Video Synchronized Subtitle Overlay at bottom of screen
        if (activeSubtitleCue != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = 48.dp,
                        end = 48.dp,
                        bottom = if (controlsVisible) 76.dp else 24.dp
                    )
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = activeSubtitleCue.text,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 17.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // Auto-hiding HUD controls overlay
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.38f))
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                // Top HUD Row: Back | Title | Speed | CC | Quality
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onExitFullscreen) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "退出全屏",
                            tint = Color.White
                        )
                    }

                    Text(
                        text = track.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    VideoOverlayChip(
                        label = "${playbackState.playbackSpeed}x",
                        onClick = {
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onOpenSpeedDialog()
                        }
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    VideoOverlayChip(
                        label = "字幕 CC",
                        onClick = {
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onOpenSubtitleSheet()
                        }
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    VideoOverlayChip(
                        label = playbackState.selectedVideoQuality ?: "画质",
                        onClick = {
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onOpenQualitySheet()
                        }
                    )
                }

                // Center Transport Row: Prev | -15s | Play/Pause | +15s | Next
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onSkipPrevious()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "上一首",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onRewind15()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay10,
                            contentDescription = "快退 15 秒",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .clickable {
                                lastInteractionTick = SystemClock.elapsedRealtime()
                                onTogglePlayPause()
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) {
                                    Icons.Default.Pause
                                } else {
                                    Icons.Default.PlayArrow
                                },
                                contentDescription = if (playbackState.isPlaying) "暂停" else "播放",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onForward15()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forward10,
                            contentDescription = "快进 15 秒",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onSkipNext()
                        },
                        enabled = playbackState.hasNext
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "下一首",
                            tint = if (playbackState.hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                // Bottom Seek Bar + Exit Fullscreen Button
                val durationMs = playbackState.durationMs.coerceAtLeast(0L)
                val liveFraction = if (durationMs > 0L) {
                    (playbackState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val displayedFraction = if (isDraggingSlider) sliderDragFraction else liveFraction
                val displayedPosMs = if (isDraggingSlider) {
                    (sliderDragFraction * durationMs).toLong()
                } else {
                    playbackState.positionMs
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = FormatUtils.formatMillis(displayedPosMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )

                    Slider(
                        value = displayedFraction,
                        onValueChange = { value ->
                            isDraggingSlider = true
                            sliderDragFraction = value
                            lastInteractionTick = SystemClock.elapsedRealtime()
                        },
                        onValueChangeFinished = {
                            val targetMs = (sliderDragFraction * durationMs).toLong()
                            isDraggingSlider = false
                            lastInteractionTick = SystemClock.elapsedRealtime()
                            onSeekTo(targetMs)
                        },
                        enabled = durationMs > 0L && !playbackState.isResolving,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    )

                    Text(
                        text = FormatUtils.formatMillis(durationMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    IconButton(onClick = onExitFullscreen) {
                        Icon(
                            imageVector = Icons.Default.FullscreenExit,
                            contentDescription = "退出全屏",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverHeroSection(
    track: TrackItem,
    activeSubtitleCue: SubtitleCue?,
    hasVideoOptions: Boolean,
    onSwitchToVideo: () -> Unit,
    onSwitchToSubtitles: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onSwitchToSubtitles),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                modifier = Modifier.size(64.dp)
            )
            if (track.thumbnailUrl.isNotBlank()) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Quick switch pills on cover bottom-right: Watch Video & View Lyrics
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasVideoOptions) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onSwitchToVideo)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.OndemandVideo,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "看视频",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                Surface(
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onSwitchToSubtitles)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Subtitles,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "看字幕",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Live 1-line mini lyric preview under cover when subtitles are active
        if (activeSubtitleCue != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onSwitchToSubtitles)
            ) {
                Text(
                    text = activeSubtitleCue.text,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun LyricsSubtitleSection(
    isTrackResolving: Boolean,
    subtitleState: SubtitleUiState,
    onCueClick: (SubtitleCue) -> Unit,
    onOpenLanguageSheet: () -> Unit,
    onRetryLoad: () -> Unit,
    onSwitchToCover: () -> Unit
) {
    val listState = rememberLazyListState()
    var isUserTouching by remember { mutableStateOf(false) }
    var pauseAutoScrollUntilMs by remember { mutableLongStateOf(0L) }
    val latestActiveIndex by rememberUpdatedState(subtitleState.activeCueIndex)
    val latestCuesSize by rememberUpdatedState(subtitleState.cues.size)

    // Smooth center auto-scroll on activeCueIndex updates, respecting 3s manual scroll pause
    LaunchedEffect(
        subtitleState.activeCueIndex,
        subtitleState.selectedTrack?.id,
        subtitleState.cues.size
    ) {
        val targetIndex = subtitleState.activeCueIndex
        if (targetIndex !in 0 until subtitleState.cues.size) return@LaunchedEffect

        val now = SystemClock.elapsedRealtime()
        if (!isUserTouching && now >= pauseAutoScrollUntilMs) {
            runCatching {
                listState.animateScrollToItem(index = targetIndex, scrollOffset = 0)
            }
        } else if (pauseAutoScrollUntilMs > now) {
            val waitMs = (pauseAutoScrollUntilMs - now + 60L).coerceAtLeast(100L)
            delay(waitMs)
            val afterWait = SystemClock.elapsedRealtime()
            val idxToResume = latestActiveIndex
            if (!isUserTouching &&
                afterWait >= pauseAutoScrollUntilMs &&
                idxToResume in 0 until latestCuesSize
            ) {
                runCatching {
                    listState.animateScrollToItem(index = idxToResume, scrollOffset = 0)
                }
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Lyrics top mini toolbar: Return to Audio Cover | Current Language / CC Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onSwitchToCover) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("封面", style = MaterialTheme.typography.labelLarge)
                }

                Spacer(modifier = Modifier.weight(1f))

                FilledTonalButton(
                    onClick = onOpenLanguageSheet,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ClosedCaption,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = subtitleState.selectedTrack
                            ?.takeIf { !subtitleState.isDisabledByUser }
                            ?.displayLabel ?: "字幕 / CC",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            when {
                isTrackResolving || subtitleState.isLoadingCues -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(30.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "正在加载同步字幕...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                subtitleState.availableTracks.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.SubtitlesOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "该视频暂无可用字幕",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                subtitleState.isDisabledByUser || subtitleState.selectedTrack == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.SubtitlesOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "字幕已关闭",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedButton(onClick = onOpenLanguageSheet) {
                                Text("选择字幕语言")
                            }
                        }
                    }
                }

                subtitleState.errorMessage != null && subtitleState.cues.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = subtitleState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedButton(onClick = onRetryLoad) {
                                Text("重试加载")
                            }
                        }
                    }
                }

                subtitleState.cues.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "该字幕轨道暂无文本内容",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val anyPressed = event.changes.any { it.pressed }
                                        if (anyPressed) {
                                            val moved = event.changes.any { change ->
                                                (change.position - change.previousPosition).getDistance() > 3f
                                            }
                                            if (moved || isUserTouching) {
                                                isUserTouching = true
                                                pauseAutoScrollUntilMs =
                                                    SystemClock.elapsedRealtime() + USER_SCROLL_HOLD_MS
                                            }
                                        } else if (isUserTouching) {
                                            isUserTouching = false
                                            pauseAutoScrollUntilMs =
                                                SystemClock.elapsedRealtime() + USER_SCROLL_HOLD_MS
                                        }
                                    }
                                }
                            }
                    ) {
                        val verticalCenterPadding = (maxHeight / 2 - 32.dp).coerceAtLeast(16.dp)

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                top = verticalCenterPadding,
                                bottom = verticalCenterPadding,
                                start = 12.dp,
                                end = 12.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(
                                items = subtitleState.cues,
                                key = { idx, cue -> "${idx}_${cue.startMs}" }
                            ) { index, cue ->
                                val isActive = index == subtitleState.activeCueIndex
                                SubtitleCueRow(
                                    cue = cue,
                                    isActive = isActive,
                                    onClick = {
                                        isUserTouching = false
                                        pauseAutoScrollUntilMs = 0L
                                        onCueClick(cue)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleCueRow(
    cue: SubtitleCue,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            Color.Transparent
        },
        label = "cueRowBg"
    )

    val textColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
        },
        label = "cueRowText"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = cue.text,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = if (isActive) 18.sp else 15.5.sp,
                lineHeight = if (isActive) 26.sp else 22.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
            ),
            color = textColor,
            modifier = Modifier.weight(1f)
        )

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = FormatUtils.formatMillis(cue.startMs),
            style = MaterialTheme.typography.labelSmall,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
            }
        )
    }
}

@Composable
private fun VideoQualityPickerContent(
    options: List<VideoStreamOption>,
    selectedQuality: String?,
    isPureAudioMode: Boolean,
    onSelectQuality: (String) -> Unit,
    onSwitchToPureAudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Text(
            text = "视频画质与省流模式",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )

        HorizontalDivider()

        // Pure Audio Only power-saving option
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSwitchToPureAudio)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = if (isPureAudioMode) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "纯音频模式（极省流量）",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isPureAudioMode) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = if (isPureAudioMode) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Text(
                    text = "不拉取任何视频流，最省电量与移动流量",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isPureAudioMode) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "已选中",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (options.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "当前内容暂无可选视频画质",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
            ) {
                items(
                    items = options,
                    key = { it.qualityLabel }
                ) { option ->
                    val isSelected = !isPureAudioMode && selectedQuality == option.qualityLabel
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectQuality(option.qualityLabel) }
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (option.height >= 720) {
                                Icons.Default.Hd
                            } else {
                                Icons.Default.OndemandVideo
                            },
                            contentDescription = null,
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (option.height >= 720) {
                                    "${option.qualityLabel} 高清"
                                } else {
                                    option.qualityLabel
                                },
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Text(
                                text = buildString {
                                    append("${option.formatSuffix} · ${option.codecLabel}")
                                    if (option.fps > 30) append(" · ${option.fps}fps")
                                    append(if (option.isVideoOnly) " · 独立高清音画合并" else " · 混合流")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "已选中",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleTrackPickerContent(
    availableTracks: List<SubtitleTrack>,
    selectedTrack: SubtitleTrack?,
    onSelectTrack: (SubtitleTrack?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Text(
            text = "字幕语言选择 (CC)",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )

        HorizontalDivider()

        if (availableTracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "该视频暂无可用字幕",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
            ) {
                item(key = "__off__") {
                    val isOffSelected = selectedTrack == null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTrack(null) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.SubtitlesOff,
                            contentDescription = null,
                            tint = if (isOffSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = "关闭字幕",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isOffSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (isOffSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (isOffSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "已选中",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                items(
                    items = availableTracks,
                    key = { it.id }
                ) { track ->
                    val isSelected = selectedTrack?.id == track.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTrack(track) }
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Subtitles,
                            contentDescription = null,
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.displayLabel,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Text(
                                text = buildString {
                                    if (track.languageTag.isNotBlank()) {
                                        append(track.languageTag)
                                        append(" · ")
                                    }
                                    append(track.format)
                                    append(if (track.isAutoGenerated) " · 自动语音识别" else " · 人工字幕")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "已选中",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
