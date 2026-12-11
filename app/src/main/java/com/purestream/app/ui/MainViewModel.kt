package com.purestream.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.ExoPlayer
import com.purestream.app.PureStreamApp
import com.purestream.app.data.local.HistoryEntity
import com.purestream.app.data.local.PlaylistEntity
import com.purestream.app.data.local.PlaylistSummary
import com.purestream.app.data.local.PlaylistTrackEntity
import com.purestream.app.data.local.SubscribedChannelEntity
import com.purestream.app.data.model.ChannelItem
import com.purestream.app.data.model.PlayerDisplayMode
import com.purestream.app.data.model.SearchFilter
import com.purestream.app.data.model.SubtitleCue
import com.purestream.app.data.model.SubtitleTrack
import com.purestream.app.data.model.TrackItem
import com.purestream.app.data.model.toTrackItem
import com.purestream.app.data.remote.YouTubeRepository
import com.purestream.app.data.repository.LocalRepository
import com.purestream.app.playback.PlaybackQueueManager
import com.purestream.app.playback.PlaybackUiState
import com.purestream.app.util.FormatUtils
import com.purestream.app.util.YouTubeUrlParser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import java.util.Locale

data class SearchUiState(
    val queryInput: String = "",
    val activeQuery: String = "",
    val detectedDirectUrl: String? = null,
    val filter: SearchFilter = SearchFilter.VIDEOS,
    val isSearching: Boolean = false,
    val isLoadingMore: Boolean = false,
    val videos: List<TrackItem> = emptyList(),
    val channels: List<ChannelItem> = emptyList(),
    val hasMorePages: Boolean = false,
    val hasSearched: Boolean = false,
    val errorMessage: String? = null
)

data class SubscriptionsUiState(
    val isRefreshing: Boolean = false,
    val feedVideos: List<TrackItem> = emptyList(),
    val errorMessage: String? = null,
    val hasLoadedOnce: Boolean = false
)

data class ChannelDetailUiState(
    val channel: ChannelItem,
    val videos: List<TrackItem> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMorePages: Boolean = false,
    val errorMessage: String? = null
)

data class SubtitleUiState(
    val isSubtitleMode: Boolean = false,
    val availableTracks: List<SubtitleTrack> = emptyList(),
    val selectedTrack: SubtitleTrack? = null,
    val cues: List<SubtitleCue> = emptyList(),
    val activeCueIndex: Int = -1,
    val isLoadingCues: Boolean = false,
    val isDisabledByUser: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val youTubeRepository: YouTubeRepository,
    private val localRepository: LocalRepository,
    private val playbackQueueManager: PlaybackQueueManager
) : ViewModel() {

    // --- Playback State & Snackbar Events ---
    val playbackState: StateFlow<PlaybackUiState> = playbackQueueManager.uiState
    val exoPlayerFlow: StateFlow<ExoPlayer?> = playbackQueueManager.exoPlayerFlow
    val snackbarEvents: SharedFlow<String> = playbackQueueManager.snackbarEvents

    // --- Search State ---
    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()
    private var searchNextPage: Page? = null
    private var searchJob: Job? = null

    // --- Subscriptions & Channel Detail State ---
    val subscribedChannels: StateFlow<List<SubscribedChannelEntity>> =
        localRepository.observeSubscribedChannels()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val subscribedUrlSet: StateFlow<Set<String>> =
        subscribedChannels
            .map { list -> list.map { YouTubeUrlParser.normalizeChannelUrl(it.channelUrl) }.toSet() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _subscriptionsState = MutableStateFlow(SubscriptionsUiState())
    val subscriptionsState: StateFlow<SubscriptionsUiState> = _subscriptionsState.asStateFlow()
    private var feedJob: Job? = null

    private val _channelDetailState = MutableStateFlow<ChannelDetailUiState?>(null)
    val channelDetailState: StateFlow<ChannelDetailUiState?> = _channelDetailState.asStateFlow()
    private var channelNextPage: Page? = null
    private var channelDetailJob: Job? = null

    // --- Playlists State ---
    val playlists: StateFlow<List<PlaylistSummary>> =
        localRepository.observePlaylists()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selectedPlaylistId = MutableStateFlow<Long?>(null)
    val selectedPlaylistId: StateFlow<Long?> = _selectedPlaylistId.asStateFlow()

    val selectedPlaylist: StateFlow<PlaylistEntity?> =
        _selectedPlaylistId
            .flatMapLatest { id ->
                if (id == null) flowOf(null) else localRepository.observePlaylistById(id)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val selectedPlaylistTracks: StateFlow<List<PlaylistTrackEntity>> =
        _selectedPlaylistId
            .flatMapLatest { id ->
                if (id == null) flowOf(emptyList()) else localRepository.observePlaylistTracks(id)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _trackPendingPlaylistAdd = MutableStateFlow<TrackItem?>(null)
    val trackPendingPlaylistAdd: StateFlow<TrackItem?> = _trackPendingPlaylistAdd.asStateFlow()

    // --- History State ---
    val historyItems: StateFlow<List<HistoryEntity>> =
        localRepository.observeHistory()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- Full-Screen Player Visibility & Subtitles State ---
    private val _isFullPlayerOpen = MutableStateFlow(false)
    val isFullPlayerOpen: StateFlow<Boolean> = _isFullPlayerOpen.asStateFlow()

    private val _subtitleState = MutableStateFlow(SubtitleUiState())
    val subtitleState: StateFlow<SubtitleUiState> = _subtitleState.asStateFlow()
    private var subtitleFetchJob: Job? = null
    private var preferredSubtitleLanguageTag: String? = null
    private var lastHandledResolutionGen: Long = -1L
    private var lastResolvingVideoUrl: String? = null

    init {
        // Automatically refresh feed once when subscribed channels first emit non-empty
        viewModelScope.launch {
            subscribedChannels.collect { channels ->
                if (channels.isNotEmpty() && !_subscriptionsState.value.hasLoadedOnce) {
                    refreshSubscriptionsFeed()
                } else if (channels.isEmpty()) {
                    _subscriptionsState.update {
                        it.copy(feedVideos = emptyList(), isRefreshing = false, errorMessage = null)
                    }
                }
            }
        }

        // Synchronize subtitle tracks on track switches & update activeCueIndex every 250ms
        viewModelScope.launch {
            playbackState.collect { playback ->
                val currentUrl = playback.currentTrack?.videoUrl

                if (playback.isResolving && currentUrl != lastResolvingVideoUrl) {
                    lastResolvingVideoUrl = currentUrl
                    subtitleFetchJob?.cancel()
                    _subtitleState.update {
                        it.copy(
                            availableTracks = emptyList(),
                            selectedTrack = null,
                            cues = emptyList(),
                            activeCueIndex = -1,
                            isLoadingCues = false,
                            isDisabledByUser = false,
                            errorMessage = null
                        )
                    }
                }

                if (!playback.isResolving &&
                    currentUrl != null &&
                    playback.resolutionGeneration > 0L &&
                    playback.resolutionGeneration != lastHandledResolutionGen
                ) {
                    lastHandledResolutionGen = playback.resolutionGeneration
                    lastResolvingVideoUrl = currentUrl
                    onNewTrackSubtitlesAvailable(playback.availableSubtitles)
                }

                // Update highlighted cue index according to live playback progress
                val currentCues = _subtitleState.value.cues
                if (currentCues.isNotEmpty()) {
                    val newIdx = findActiveCueIndex(currentCues, playback.positionMs)
                    if (newIdx != _subtitleState.value.activeCueIndex) {
                        _subtitleState.update { it.copy(activeCueIndex = newIdx) }
                    }
                }
            }
        }
    }

    fun openFullPlayer() {
        if (playbackState.value.currentTrack != null) {
            _isFullPlayerOpen.value = true
        }
    }

    fun closeFullPlayer() {
        _isFullPlayerOpen.value = false
    }

    // --- Tab 1: Search & Direct URL / Share Intent ---

    fun onSearchInputChanged(input: String) {
        val detectedUrl = YouTubeUrlParser.extractYouTubeVideoUrl(input)
        _searchState.update {
            it.copy(
                queryInput = input,
                detectedDirectUrl = detectedUrl
            )
        }
    }

    fun submitSearchOrPlayUrl() {
        val current = _searchState.value
        val raw = current.queryInput.trim()
        if (raw.isEmpty()) {
            playbackQueueManager.emitMessage("请输入关键词或粘贴 YouTube 链接")
            return
        }

        val directUrl = YouTubeUrlParser.extractYouTubeVideoUrl(raw)
        if (directUrl != null) {
            playbackQueueManager.emitMessage("检测到 YouTube 链接，正在解析纯音频流...")
            playbackQueueManager.playDirectUrl(directUrl)
            return
        }

        executeSearch(query = raw, filter = current.filter)
    }

    fun onSearchFilterChanged(newFilter: SearchFilter) {
        val current = _searchState.value
        if (current.filter == newFilter) return
        _searchState.update { it.copy(filter = newFilter) }

        val queryToRun = current.queryInput.trim().takeIf {
            it.isNotEmpty() && YouTubeUrlParser.extractYouTubeVideoUrl(it) == null
        } ?: current.activeQuery

        if (queryToRun.isNotBlank()) {
            executeSearch(query = queryToRun, filter = newFilter)
        }
    }

    private fun executeSearch(query: String, filter: SearchFilter) {
        searchJob?.cancel()
        searchNextPage = null
        searchJob = viewModelScope.launch {
            _searchState.update {
                it.copy(
                    activeQuery = query,
                    filter = filter,
                    isSearching = true,
                    isLoadingMore = false,
                    errorMessage = null,
                    hasSearched = true
                )
            }

            youTubeRepository.search(query, filter)
                .onSuccess { pageResult ->
                    searchNextPage = pageResult.nextPage
                    _searchState.update {
                        it.copy(
                            isSearching = false,
                            videos = pageResult.videos,
                            channels = pageResult.channels,
                            hasMorePages = pageResult.nextPage != null,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    val friendly = FormatUtils.friendlyErrorMessage(err)
                    _searchState.update {
                        it.copy(
                            isSearching = false,
                            errorMessage = friendly
                        )
                    }
                    playbackQueueManager.emitMessage(friendly)
                }
        }
    }

    fun loadMoreSearchResults() {
        val current = _searchState.value
        val nextPage = searchNextPage ?: return
        if (current.isSearching || current.isLoadingMore || current.activeQuery.isBlank()) return

        viewModelScope.launch {
            _searchState.update { it.copy(isLoadingMore = true) }
            youTubeRepository.searchNextPage(current.activeQuery, current.filter, nextPage)
                .onSuccess { more ->
                    searchNextPage = more.nextPage
                    _searchState.update { state ->
                        state.copy(
                            isLoadingMore = false,
                            videos = (state.videos + more.videos).distinctBy { it.videoUrl },
                            channels = (state.channels + more.channels).distinctBy { it.channelUrl },
                            hasMorePages = more.nextPage != null
                        )
                    }
                }
                .onFailure { err ->
                    _searchState.update { it.copy(isLoadingMore = false) }
                    playbackQueueManager.emitMessage(FormatUtils.friendlyErrorMessage(err))
                }
        }
    }

    /**
     * Handles incoming `ACTION_SEND` text/plain shared from the official YouTube App or browser.
     */
    fun handleSharedText(sharedText: String?) {
        if (sharedText.isNullOrBlank()) return
        val extractedUrl = YouTubeUrlParser.extractYouTubeVideoUrl(sharedText)
        if (extractedUrl != null) {
            playbackQueueManager.emitMessage("已接收分享链接，正在后台解析音频...")
            playbackQueueManager.playDirectUrl(extractedUrl)
        } else {
            // If user shared non-URL plain text, populate search bar and run keyword search
            onSearchInputChanged(sharedText.trim())
            executeSearch(sharedText.trim(), SearchFilter.VIDEOS)
            playbackQueueManager.emitMessage("未识别到视频直链，已为您搜索关键词")
        }
    }

    // --- Tab 2: Subscriptions & Channel Details ---

    fun toggleChannelSubscription(channel: ChannelItem) {
        if (channel.channelUrl.isBlank()) {
            playbackQueueManager.emitMessage("当前无法获取频道地址")
            return
        }
        viewModelScope.launch {
            val subscribed = localRepository.toggleSubscription(channel)
            if (subscribed) {
                playbackQueueManager.emitMessage("已订阅频道：${channel.name}")
                refreshSubscriptionsFeed()
            } else {
                playbackQueueManager.emitMessage("已取消订阅：${channel.name}")
                refreshSubscriptionsFeed()
            }
        }
    }

    fun toggleCurrentTrackAuthorSubscription() {
        val track = playbackState.value.currentTrack ?: return
        if (track.uploaderUrl.isBlank()) {
            playbackQueueManager.emitMessage("正在解析频道信息，请稍候")
            return
        }
        toggleChannelSubscription(
            ChannelItem(
                channelUrl = track.uploaderUrl,
                name = track.uploaderName,
                avatarUrl = track.uploaderAvatarUrl
            )
        )
    }

    fun refreshSubscriptionsFeed() {
        feedJob?.cancel()
        feedJob = viewModelScope.launch {
            val channels = localRepository.getSubscribedChannels()
            if (channels.isEmpty()) {
                _subscriptionsState.update {
                    it.copy(
                        isRefreshing = false,
                        feedVideos = emptyList(),
                        errorMessage = null,
                        hasLoadedOnce = true
                    )
                }
                return@launch
            }

            _subscriptionsState.update {
                it.copy(isRefreshing = true, errorMessage = null, hasLoadedOnce = true)
            }

            youTubeRepository.fetchSubscriptionsFeed(channels)
                .onSuccess { feedResult ->
                    _subscriptionsState.update {
                        it.copy(
                            isRefreshing = false,
                            feedVideos = feedResult.videos,
                            errorMessage = null
                        )
                    }
                    if (feedResult.failedChannelsCount > 0) {
                        playbackQueueManager.emitMessage(
                            "已更新订阅动态（${feedResult.failedChannelsCount} 个频道拉取超时）"
                        )
                    }
                }
                .onFailure { err ->
                    val friendly = FormatUtils.friendlyErrorMessage(err)
                    _subscriptionsState.update {
                        it.copy(isRefreshing = false, errorMessage = friendly)
                    }
                    playbackQueueManager.emitMessage(friendly)
                }
        }
    }

    fun openChannelDetail(channel: ChannelItem) {
        if (channel.channelUrl.isBlank()) return
        channelDetailJob?.cancel()
        channelNextPage = null
        _channelDetailState.value = ChannelDetailUiState(
            channel = channel,
            isLoading = true
        )

        channelDetailJob = viewModelScope.launch {
            youTubeRepository.fetchChannelVideos(
                channelUrl = channel.channelUrl,
                cachedChannel = channel
            ).onSuccess { res ->
                channelNextPage = res.nextPage
                _channelDetailState.value = ChannelDetailUiState(
                    channel = res.channel,
                    videos = res.videos,
                    isLoading = false,
                    hasMorePages = res.nextPage != null
                )
            }.onFailure { err ->
                val friendly = FormatUtils.friendlyErrorMessage(err)
                _channelDetailState.update {
                    it?.copy(isLoading = false, errorMessage = friendly)
                }
                playbackQueueManager.emitMessage(friendly)
            }
        }
    }

    fun loadMoreChannelVideos() {
        val current = _channelDetailState.value ?: return
        val nextPage = channelNextPage ?: return
        if (current.isLoading || current.isLoadingMore) return

        viewModelScope.launch {
            _channelDetailState.update { it?.copy(isLoadingMore = true) }
            youTubeRepository.fetchChannelVideos(
                channelUrl = current.channel.channelUrl,
                nextPage = nextPage,
                cachedChannel = current.channel
            ).onSuccess { more ->
                channelNextPage = more.nextPage
                _channelDetailState.update { state ->
                    state?.copy(
                        isLoadingMore = false,
                        videos = (state.videos + more.videos).distinctBy { it.videoUrl },
                        hasMorePages = more.nextPage != null
                    )
                }
            }.onFailure { err ->
                _channelDetailState.update { it?.copy(isLoadingMore = false) }
                playbackQueueManager.emitMessage(FormatUtils.friendlyErrorMessage(err))
            }
        }
    }

    fun dismissChannelDetail() {
        channelDetailJob?.cancel()
        _channelDetailState.value = null
    }

    // --- Tab 3: Playlists ---

    fun selectPlaylist(playlistId: Long?) {
        _selectedPlaylistId.value = playlistId
    }

    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            playbackQueueManager.emitMessage("请输入歌单名称")
            return
        }
        viewModelScope.launch {
            runCatching { localRepository.createPlaylist(trimmed) }
                .onSuccess { playbackQueueManager.emitMessage("已创建歌单：$trimmed") }
                .onFailure { playbackQueueManager.emitMessage("创建失败：${it.localizedMessage}") }
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            playbackQueueManager.emitMessage("歌单名称不能为空")
            return
        }
        viewModelScope.launch {
            runCatching { localRepository.renamePlaylist(playlistId, trimmed) }
                .onSuccess { playbackQueueManager.emitMessage("已重命名为：$trimmed") }
                .onFailure { playbackQueueManager.emitMessage("重命名失败：${it.localizedMessage}") }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            runCatching { localRepository.deletePlaylist(playlistId) }
                .onSuccess {
                    if (_selectedPlaylistId.value == playlistId) {
                        _selectedPlaylistId.value = null
                    }
                    playbackQueueManager.emitMessage("已删除歌单")
                }
                .onFailure { playbackQueueManager.emitMessage("删除失败：${it.localizedMessage}") }
        }
    }

    fun promptAddToPlaylist(track: TrackItem) {
        _trackPendingPlaylistAdd.value = track
    }

    fun dismissAddToPlaylist() {
        _trackPendingPlaylistAdd.value = null
    }

    fun addTrackToExistingPlaylist(playlistId: Long, playlistName: String, track: TrackItem) {
        viewModelScope.launch {
            runCatching { localRepository.addTrackToPlaylist(playlistId, track) }
                .onSuccess { inserted ->
                    _trackPendingPlaylistAdd.value = null
                    if (inserted) {
                        playbackQueueManager.emitMessage("已添加到「$playlistName」")
                    } else {
                        playbackQueueManager.emitMessage("该曲目已在「$playlistName」中")
                    }
                }
                .onFailure {
                    playbackQueueManager.emitMessage("添加失败：${it.localizedMessage}")
                }
        }
    }

    fun createPlaylistAndAddTrack(playlistName: String, track: TrackItem) {
        val trimmed = playlistName.trim()
        if (trimmed.isEmpty()) {
            playbackQueueManager.emitMessage("歌单名称不能为空")
            return
        }
        viewModelScope.launch {
            runCatching {
                val newId = localRepository.createPlaylist(trimmed)
                localRepository.addTrackToPlaylist(newId, track)
            }.onSuccess {
                _trackPendingPlaylistAdd.value = null
                playbackQueueManager.emitMessage("已新建歌单「$trimmed」并收藏曲目")
            }.onFailure {
                playbackQueueManager.emitMessage("操作失败：${it.localizedMessage}")
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, videoUrl: String) {
        viewModelScope.launch {
            runCatching { localRepository.removeTrackFromPlaylist(playlistId, videoUrl) }
                .onSuccess { playbackQueueManager.emitMessage("已从歌单移除") }
        }
    }

    fun playPlaylist(playlistId: Long, startIndex: Int = 0) {
        viewModelScope.launch {
            val entities = localRepository.getPlaylistTracks(playlistId)
            if (entities.isEmpty()) {
                playbackQueueManager.emitMessage("该歌单暂无曲目")
                return@launch
            }
            val tracks = entities.map { it.toTrackItem() }
            playbackQueueManager.playQueue(tracks, startIndex = startIndex)
            playbackQueueManager.emitMessage("开始顺序播放歌单（共 ${tracks.size} 首）")
        }
    }

    // --- Tab 4: History ---

    fun replayHistoryItem(entity: HistoryEntity) {
        playbackQueueManager.playTrack(entity.toTrackItem())
    }

    fun deleteHistoryItem(videoUrl: String) {
        viewModelScope.launch {
            localRepository.deleteHistoryItem(videoUrl)
            playbackQueueManager.emitMessage("已删除该条历史记录")
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            localRepository.clearHistory()
            playbackQueueManager.emitMessage("已清空全部播放历史")
        }
    }

    // --- Display Mode (Video / Audio / Subtitle), Video Quality & Subtitles ---

    fun setDisplayMode(mode: PlayerDisplayMode) {
        playbackQueueManager.setDisplayMode(mode)
        _subtitleState.update { it.copy(isSubtitleMode = mode == PlayerDisplayMode.SUBTITLE) }
    }

    fun selectVideoQuality(qualityLabel: String) {
        playbackQueueManager.selectVideoQuality(qualityLabel)
        _subtitleState.update { it.copy(isSubtitleMode = false) }
    }

    /**
     * Selects a [SubtitleTrack] or disables subtitles when [track] is null ("关闭字幕").
     */
    fun selectSubtitleTrack(track: SubtitleTrack?) {
        subtitleFetchJob?.cancel()
        if (track == null) {
            _subtitleState.update {
                it.copy(
                    selectedTrack = null,
                    cues = emptyList(),
                    activeCueIndex = -1,
                    isLoadingCues = false,
                    isDisabledByUser = true,
                    errorMessage = null
                )
            }
            playbackQueueManager.emitMessage("已关闭字幕")
            return
        }

        preferredSubtitleLanguageTag = track.languageTag
        val currentlyInVideo = playbackState.value.displayMode == PlayerDisplayMode.VIDEO
        if (!currentlyInVideo) {
            playbackQueueManager.setDisplayMode(PlayerDisplayMode.SUBTITLE)
        }
        _subtitleState.update {
            it.copy(
                isSubtitleMode = !currentlyInVideo,
                isDisabledByUser = false
            )
        }
        loadSubtitleTrackInternal(track, notifyUser = true)
    }

    fun retryLoadCurrentSubtitle() {
        val track = _subtitleState.value.selectedTrack
            ?: pickDefaultSubtitleTrack(_subtitleState.value.availableTracks)
            ?: return
        loadSubtitleTrackInternal(track, notifyUser = false)
    }

    fun seekToSubtitleCue(cue: SubtitleCue) {
        playbackQueueManager.seekTo(cue.startMs)
        val updatedIndex = findActiveCueIndex(_subtitleState.value.cues, cue.startMs)
        _subtitleState.update { it.copy(activeCueIndex = updatedIndex) }
        val pState = playbackState.value
        if (!pState.isPlaying && !pState.isResolving) {
            playbackQueueManager.togglePlayPause()
        }
    }

    private fun onNewTrackSubtitlesAvailable(tracks: List<SubtitleTrack>) {
        subtitleFetchJob?.cancel()
        if (tracks.isEmpty()) {
            _subtitleState.update {
                it.copy(
                    availableTracks = emptyList(),
                    selectedTrack = null,
                    cues = emptyList(),
                    activeCueIndex = -1,
                    isLoadingCues = false,
                    isDisabledByUser = false,
                    errorMessage = null
                )
            }
            return
        }

        val defaultTrack = pickDefaultSubtitleTrack(tracks)
        _subtitleState.update {
            it.copy(
                availableTracks = tracks,
                selectedTrack = defaultTrack,
                cues = emptyList(),
                activeCueIndex = -1,
                isDisabledByUser = false,
                errorMessage = null
            )
        }
        if (defaultTrack != null) {
            loadSubtitleTrackInternal(defaultTrack, notifyUser = false)
        }
    }

    private fun pickDefaultSubtitleTrack(tracks: List<SubtitleTrack>): SubtitleTrack? {
        if (tracks.isEmpty()) return null
        val preferredLang = preferredSubtitleLanguageTag?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        if (preferredLang != null) {
            val baseLang = preferredLang.substringBefore('-')
            tracks.firstOrNull { !it.isAutoGenerated && it.languageTag.lowercase(Locale.ROOT) == preferredLang }
                ?.let { return it }
            tracks.firstOrNull { !it.isAutoGenerated && it.languageTag.lowercase(Locale.ROOT).startsWith(baseLang) }
                ?.let { return it }
            tracks.firstOrNull { it.languageTag.lowercase(Locale.ROOT).startsWith(baseLang) }
                ?.let { return it }
        }

        val sysLang = Locale.getDefault().language.lowercase(Locale.ROOT).ifBlank { "zh" }
        // Prefer manual subtitles matching system language, then zh/en manual, then any manual, then auto
        return tracks.firstOrNull { !it.isAutoGenerated && it.languageTag.lowercase(Locale.ROOT).startsWith(sysLang) }
            ?: tracks.firstOrNull { !it.isAutoGenerated && it.languageTag.lowercase(Locale.ROOT).startsWith("zh") }
            ?: tracks.firstOrNull { !it.isAutoGenerated && it.languageTag.lowercase(Locale.ROOT).startsWith("en") }
            ?: tracks.firstOrNull { !it.isAutoGenerated }
            ?: tracks.firstOrNull { it.languageTag.lowercase(Locale.ROOT).startsWith(sysLang) }
            ?: tracks.first()
    }

    private fun loadSubtitleTrackInternal(track: SubtitleTrack, notifyUser: Boolean) {
        subtitleFetchJob?.cancel()
        subtitleFetchJob = viewModelScope.launch {
            _subtitleState.update {
                it.copy(
                    selectedTrack = track,
                    cues = emptyList(),
                    activeCueIndex = -1,
                    isLoadingCues = true,
                    errorMessage = null
                )
            }

            youTubeRepository.fetchSubtitleCues(track)
                .onSuccess { parsedCues ->
                    val activeIdx = findActiveCueIndex(parsedCues, playbackState.value.positionMs)
                    _subtitleState.update {
                        it.copy(
                            cues = parsedCues,
                            activeCueIndex = activeIdx,
                            isLoadingCues = false,
                            errorMessage = null
                        )
                    }
                    if (notifyUser) {
                        playbackQueueManager.emitMessage("已切换字幕：${track.displayLabel}")
                    }
                }
                .onFailure { err ->
                    val msg = FormatUtils.friendlyErrorMessage(err)
                    _subtitleState.update {
                        it.copy(
                            isLoadingCues = false,
                            errorMessage = msg
                        )
                    }
                    if (notifyUser) {
                        playbackQueueManager.emitMessage(msg)
                    }
                }
        }
    }

    /**
     * Binary search for the active [SubtitleCue] at [positionMs].
     */
    private fun findActiveCueIndex(cues: List<SubtitleCue>, positionMs: Long): Int {
        if (cues.isEmpty()) return -1
        var low = 0
        var high = cues.lastIndex
        var candidate = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= positionMs) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        if (candidate < 0) return -1
        val cue = cues[candidate]
        // Keep cue highlighted through its duration plus brief natural speech pauses (<= 2.5s)
        return if (positionMs <= cue.endMs + 2_500L) candidate else -1
    }

    // --- Playback Controls Delegation ---

    fun playTrack(track: TrackItem) = playbackQueueManager.playTrack(track)
    fun enqueueNext(track: TrackItem) = playbackQueueManager.enqueueNext(track)
    fun togglePlayPause() = playbackQueueManager.togglePlayPause()
    fun skipToNext() = playbackQueueManager.skipToNext()
    fun skipToPrevious() = playbackQueueManager.skipToPrevious()
    fun jumpToQueueIndex(index: Int) = playbackQueueManager.jumpToQueueIndex(index)
    fun seekTo(positionMs: Long) {
        playbackQueueManager.seekTo(positionMs)
        val currentCues = _subtitleState.value.cues
        if (currentCues.isNotEmpty()) {
            val updatedIdx = findActiveCueIndex(currentCues, positionMs)
            _subtitleState.update { it.copy(activeCueIndex = updatedIdx) }
        }
    }
    fun seekByDelta(deltaMs: Long) = playbackQueueManager.seekByDelta(deltaMs)
    fun setPlaybackSpeed(speed: Float) = playbackQueueManager.setPlaybackSpeed(speed)
    fun setSleepTimerMinutes(minutes: Int?) = playbackQueueManager.setSleepTimerMinutes(minutes)

    class Factory(private val app: PureStreamApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                youTubeRepository = app.youTubeRepository,
                localRepository = app.localRepository,
                playbackQueueManager = app.playbackQueueManager
            ) as T
        }
    }
}
