package com.purestream.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purestream.app.ui.MainViewModel
import com.purestream.app.ui.components.AddToPlaylistDialog
import com.purestream.app.ui.components.ChannelDetailSheet
import com.purestream.app.ui.components.FullPlayerScreen
import com.purestream.app.ui.components.MiniPlayerBar
import com.purestream.app.ui.screens.HistoryScreen
import com.purestream.app.ui.screens.PlaylistsScreen
import com.purestream.app.ui.screens.SearchScreen
import com.purestream.app.ui.screens.SubscriptionsScreen
import com.purestream.app.ui.theme.PureStreamTheme
import com.purestream.app.util.YouTubeUrlParser

private enum class MainTab(val title: String, val icon: ImageVector) {
    SEARCH("搜索", Icons.Default.Search),
    SUBSCRIPTIONS("订阅", Icons.Default.Subscriptions),
    PLAYLISTS("歌单", Icons.AutoMirrored.Filled.QueueMusic),
    HISTORY("历史", Icons.Default.History)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application as PureStreamApp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        (application as PureStreamApp).playbackQueueManager.ensureMediaControllerConnected()

        if (savedInstanceState == null) {
            consumeShareIntentIfPresent(intent)
        }

        setContent {
            PureStreamTheme {
                PureStreamMainApp(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as PureStreamApp).playbackQueueManager.onAppForegroundChanged(true)
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            (application as PureStreamApp).playbackQueueManager.onAppForegroundChanged(false)
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShareIntentIfPresent(intent)
    }

    private fun consumeShareIntentIfPresent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                intent.removeExtra(Intent.EXTRA_TEXT)
                viewModel.handleSharedText(sharedText)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PureStreamMainApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var currentTab by rememberSaveable { mutableStateOf(MainTab.SEARCH) }

    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val exoPlayer by viewModel.exoPlayerFlow.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val subscribedChannels by viewModel.subscribedChannels.collectAsStateWithLifecycle()
    val subscribedUrlSet by viewModel.subscribedUrlSet.collectAsStateWithLifecycle()
    val subscriptionsState by viewModel.subscriptionsState.collectAsStateWithLifecycle()
    val channelDetailState by viewModel.channelDetailState.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val selectedPlaylistId by viewModel.selectedPlaylistId.collectAsStateWithLifecycle()
    val selectedPlaylist by viewModel.selectedPlaylist.collectAsStateWithLifecycle()
    val selectedPlaylistTracks by viewModel.selectedPlaylistTracks.collectAsStateWithLifecycle()
    val historyItems by viewModel.historyItems.collectAsStateWithLifecycle()
    val trackPendingPlaylistAdd by viewModel.trackPendingPlaylistAdd.collectAsStateWithLifecycle()
    val isFullPlayerOpen by viewModel.isFullPlayerOpen.collectAsStateWithLifecycle()
    val subtitleState by viewModel.subtitleState.collectAsStateWithLifecycle()

    // Collect global snackbar events
    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
        }
    }

    // Friendly Android 13+ notification permission prompt on first launch
    NotificationPermissionRequester(context = context)

    val currentPlayingUrl = playbackState.currentTrack?.videoUrl

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "轻听 PureStream",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 14.dp, end = 6.dp)
                        )
                    }
                )
            },
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState)
            },
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Persistent MiniPlayer directly above NavigationBar
                    MiniPlayerBar(
                        playbackState = playbackState,
                        onExpand = { viewModel.openFullPlayer() },
                        onTogglePlayPause = { viewModel.togglePlayPause() },
                        onSkipNext = { viewModel.skipToNext() }
                    )

                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.title
                                    )
                                },
                                label = { Text(tab.title) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (currentTab) {
                    MainTab.SEARCH -> SearchScreen(
                        state = searchState,
                        subscribedUrls = subscribedUrlSet,
                        currentPlayingUrl = currentPlayingUrl,
                        onQueryChange = viewModel::onSearchInputChanged,
                        onSubmit = viewModel::submitSearchOrPlayUrl,
                        onFilterChange = viewModel::onSearchFilterChanged,
                        onLoadMore = viewModel::loadMoreSearchResults,
                        onPlayTrack = viewModel::playTrack,
                        onPlayNext = viewModel::enqueueNext,
                        onAddToPlaylist = viewModel::promptAddToPlaylist,
                        onOpenChannel = viewModel::openChannelDetail,
                        onToggleSubscribe = viewModel::toggleChannelSubscription
                    )

                    MainTab.SUBSCRIPTIONS -> SubscriptionsScreen(
                        subscribedChannels = subscribedChannels,
                        feedState = subscriptionsState,
                        currentPlayingUrl = currentPlayingUrl,
                        onOpenChannel = viewModel::openChannelDetail,
                        onRefreshFeed = viewModel::refreshSubscriptionsFeed,
                        onPlayTrack = viewModel::playTrack,
                        onPlayNext = viewModel::enqueueNext,
                        onAddToPlaylist = viewModel::promptAddToPlaylist
                    )

                    MainTab.PLAYLISTS -> PlaylistsScreen(
                        playlists = playlists,
                        selectedPlaylistId = selectedPlaylistId,
                        selectedPlaylist = selectedPlaylist,
                        selectedPlaylistTracks = selectedPlaylistTracks,
                        currentPlayingUrl = currentPlayingUrl,
                        onSelectPlaylist = viewModel::selectPlaylist,
                        onCreatePlaylist = viewModel::createPlaylist,
                        onRenamePlaylist = viewModel::renamePlaylist,
                        onDeletePlaylist = viewModel::deletePlaylist,
                        onPlayPlaylist = viewModel::playPlaylist,
                        onPlayNext = viewModel::enqueueNext,
                        onAddToPlaylist = viewModel::promptAddToPlaylist,
                        onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist
                    )

                    MainTab.HISTORY -> HistoryScreen(
                        historyItems = historyItems,
                        currentPlayingUrl = currentPlayingUrl,
                        onReplayItem = viewModel::replayHistoryItem,
                        onPlayNext = viewModel::enqueueNext,
                        onAddToPlaylist = viewModel::promptAddToPlaylist,
                        onDeleteItem = viewModel::deleteHistoryItem,
                        onClearAll = viewModel::clearAllHistory
                    )
                }
            }
        }

        // Full-Screen Player Overlay
        AnimatedVisibility(
            visible = isFullPlayerOpen && playbackState.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            val authorUrl = playbackState.currentTrack?.uploaderUrl
                ?.let { YouTubeUrlParser.normalizeChannelUrl(it) }
                .orEmpty()
            val isAuthorSubscribed = authorUrl.isNotBlank() && authorUrl in subscribedUrlSet

            FullPlayerScreen(
                playbackState = playbackState,
                subtitleState = subtitleState,
                exoPlayer = exoPlayer,
                isAuthorSubscribed = isAuthorSubscribed,
                onCollapse = { viewModel.closeFullPlayer() },
                onSelectDisplayMode = { mode -> viewModel.setDisplayMode(mode) },
                onSelectVideoQuality = { quality -> viewModel.selectVideoQuality(quality) },
                onSelectSubtitleTrack = { track -> viewModel.selectSubtitleTrack(track) },
                onRetrySubtitleLoad = { viewModel.retryLoadCurrentSubtitle() },
                onSubtitleCueClick = { cue -> viewModel.seekToSubtitleCue(cue) },
                onToggleAuthorSubscribe = { viewModel.toggleCurrentTrackAuthorSubscription() },
                onOpenAuthorChannel = { channel -> viewModel.openChannelDetail(channel) },
                onSeekTo = { pos -> viewModel.seekTo(pos) },
                onSkipPrevious = { viewModel.skipToPrevious() },
                onRewind15 = { viewModel.seekByDelta(-15_000L) },
                onTogglePlayPause = { viewModel.togglePlayPause() },
                onForward15 = { viewModel.seekByDelta(15_000L) },
                onSkipNext = { viewModel.skipToNext() },
                onSelectSpeed = { speed -> viewModel.setPlaybackSpeed(speed) },
                onSelectSleepTimer = { mins -> viewModel.setSleepTimerMinutes(mins) },
                onAddToPlaylist = { track -> viewModel.promptAddToPlaylist(track) },
                onJumpToQueueIndex = { idx -> viewModel.jumpToQueueIndex(idx) }
            )
        }

        // Channel Detail Video Sheet
        channelDetailState?.let { detail ->
            val normalizedUrl = YouTubeUrlParser.normalizeChannelUrl(detail.channel.channelUrl)
            ChannelDetailSheet(
                state = detail,
                isSubscribed = normalizedUrl in subscribedUrlSet,
                currentPlayingUrl = currentPlayingUrl,
                onToggleSubscribe = { viewModel.toggleChannelSubscription(it) },
                onPlayTrack = { viewModel.playTrack(it) },
                onPlayNext = { viewModel.enqueueNext(it) },
                onAddToPlaylist = { viewModel.promptAddToPlaylist(it) },
                onLoadMore = { viewModel.loadMoreChannelVideos() },
                onDismiss = { viewModel.dismissChannelDetail() }
            )
        }

        // Add To Playlist Dialog
        trackPendingPlaylistAdd?.let { pendingTrack ->
            AddToPlaylistDialog(
                track = pendingTrack,
                playlists = playlists,
                onSelectPlaylist = { playlist ->
                    viewModel.addTrackToExistingPlaylist(
                        playlistId = playlist.id,
                        playlistName = playlist.name,
                        track = pendingTrack
                    )
                },
                onCreateAndAdd = { newName ->
                    viewModel.createPlaylistAndAddTrack(newName, pendingTrack)
                },
                onDismiss = { viewModel.dismissAddToPlaylist() }
            )
        }
    }
}

@Composable
private fun NotificationPermissionRequester(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

    val prefs = remember {
        context.getSharedPreferences("purestream_prefs", Context.MODE_PRIVATE)
    }

    var showRationaleDialog by remember {
        val alreadyPrompted = prefs.getBoolean("prompted_notifications", false)
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        mutableStateOf(!granted && !alreadyPrompted)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        prefs.edit().putBoolean("prompted_notifications", true).apply()
    }

    if (showRationaleDialog) {
        AlertDialog(
            onDismissRequest = {
                prefs.edit().putBoolean("prompted_notifications", true).apply()
                showRationaleDialog = false
            },
            title = { Text("开启后台播放控制栏通知") },
            text = {
                Text("允许通知权限后，锁屏和下拉通知栏将正常显示媒体播放卡片（支持播放/暂停、上/下一首、快进快退与拖动进度条）。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRationaleDialog = false
                        prefs.edit().putBoolean("prompted_notifications", true).apply()
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                ) {
                    Text("去开启")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        prefs.edit().putBoolean("prompted_notifications", true).apply()
                        showRationaleDialog = false
                    }
                ) {
                    Text("稍后再说")
                }
            }
        )
    }
}
