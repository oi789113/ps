package com.purestream.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.purestream.app.data.model.ChannelItem
import com.purestream.app.data.model.SearchFilter
import com.purestream.app.data.model.TrackItem
import com.purestream.app.ui.SearchUiState
import com.purestream.app.ui.components.ChannelListItem
import com.purestream.app.ui.components.TrackListItem
import com.purestream.app.util.YouTubeUrlParser

@Composable
fun SearchScreen(
    state: SearchUiState,
    subscribedUrls: Set<String>,
    currentPlayingUrl: String?,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onFilterChange: (SearchFilter) -> Unit,
    onLoadMore: () -> Unit,
    onPlayTrack: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onOpenChannel: (ChannelItem) -> Unit,
    onToggleSubscribe: (ChannelItem) -> Unit
) {
    val focusManager = LocalFocusManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        // Unified Search & Direct YouTube Link Input Bar
        OutlinedTextField(
            value = state.queryInput,
            onValueChange = onQueryChange,
            placeholder = {
                Text(
                    text = "搜索视频/频道，或粘贴 YouTube 链接直达播放",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = if (state.detectedDirectUrl != null) {
                        Icons.Default.Link
                    } else {
                        Icons.Default.Search
                    },
                    contentDescription = null
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.queryInput.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "清空输入")
                        }
                    }
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            onSubmit()
                        }
                    ) {
                        Icon(
                            imageVector = if (state.detectedDirectUrl != null) {
                                Icons.Default.PlayCircleFilled
                            } else {
                                Icons.Default.Search
                            },
                            contentDescription = if (state.detectedDirectUrl != null) "直接播放" else "搜索",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    onSubmit()
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        )

        // Direct YouTube URL instant play banner
        if (state.detectedDirectUrl != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clickable {
                        focusManager.clearFocus()
                        onSubmit()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircleFilled,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已识别 YouTube 链接，点击直接提取纯音频播放",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = state.detectedDirectUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Video / Channel Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SearchFilter.entries.forEach { filterOption ->
                val selected = state.filter == filterOption
                FilterChip(
                    selected = selected,
                    onClick = { onFilterChange(filterOption) },
                    label = { Text(filterOption.label) },
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Done,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else {
                        null
                    }
                )
            }
        }

        // Content Area
        when {
            state.isSearching -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            !state.hasSearched -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "免登录省流后台听 YouTube",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "支持输入关键词搜索视频或频道、直接粘贴 watch / shorts / youtu.be 链接，或从官方 YouTube App 点击「分享」发送至本应用后台播放。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            state.filter == SearchFilter.VIDEOS && state.videos.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = state.errorMessage ?: "未找到相关视频结果",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            state.filter == SearchFilter.CHANNELS && state.channels.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = state.errorMessage ?: "未找到相关频道结果",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    if (state.filter == SearchFilter.VIDEOS) {
                        itemsIndexed(
                            items = state.videos,
                            key = { _, item -> item.videoUrl }
                        ) { index, track ->
                            if (index >= state.videos.size - 3 &&
                                state.hasMorePages &&
                                !state.isLoadingMore
                            ) {
                                LaunchedEffect(state.videos.size) {
                                    onLoadMore()
                                }
                            }

                            TrackListItem(
                                track = track,
                                isCurrentlyPlaying = track.videoUrl == currentPlayingUrl,
                                onClick = { onPlayTrack(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) }
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = state.channels,
                            key = { _, item -> item.channelUrl }
                        ) { index, channel ->
                            if (index >= state.channels.size - 3 &&
                                state.hasMorePages &&
                                !state.isLoadingMore
                            ) {
                                LaunchedEffect(state.channels.size) {
                                    onLoadMore()
                                }
                            }

                            val normalized = YouTubeUrlParser.normalizeChannelUrl(channel.channelUrl)
                            ChannelListItem(
                                channel = channel,
                                isSubscribed = normalized in subscribedUrls,
                                onChannelClick = { onOpenChannel(channel) },
                                onToggleSubscribe = { onToggleSubscribe(channel) }
                            )
                        }
                    }

                    if (state.isLoadingMore) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
