package com.purestream.app.data.repository

import com.purestream.app.data.local.AppDatabase
import com.purestream.app.data.local.HistoryEntity
import com.purestream.app.data.local.PlaylistEntity
import com.purestream.app.data.local.PlaylistSummary
import com.purestream.app.data.local.PlaylistTrackEntity
import com.purestream.app.data.local.SubscribedChannelEntity
import com.purestream.app.data.model.ChannelItem
import com.purestream.app.data.model.TrackItem
import com.purestream.app.util.YouTubeUrlParser
import kotlinx.coroutines.flow.Flow

class LocalRepository(database: AppDatabase) {

    private val channelDao = database.subscribedChannelDao()
    private val playlistDao = database.playlistDao()
    private val historyDao = database.historyDao()

    // --- Subscriptions ---

    fun observeSubscribedChannels(): Flow<List<SubscribedChannelEntity>> =
        channelDao.observeAll()

    suspend fun getSubscribedChannels(): List<SubscribedChannelEntity> =
        channelDao.getAll()

    fun observeIsSubscribed(channelUrl: String): Flow<Boolean> =
        channelDao.observeIsSubscribed(YouTubeUrlParser.normalizeChannelUrl(channelUrl))

    suspend fun isSubscribed(channelUrl: String): Boolean =
        channelDao.isSubscribed(YouTubeUrlParser.normalizeChannelUrl(channelUrl))

    suspend fun toggleSubscription(channel: ChannelItem): Boolean {
        val normalizedUrl = YouTubeUrlParser.normalizeChannelUrl(channel.channelUrl)
        if (normalizedUrl.isBlank()) return false
        return if (channelDao.isSubscribed(normalizedUrl)) {
            channelDao.deleteByUrl(normalizedUrl)
            false
        } else {
            channelDao.upsert(
                SubscribedChannelEntity(
                    channelUrl = normalizedUrl,
                    channelName = channel.name.ifBlank { "未知频道" },
                    avatarUrl = channel.avatarUrl,
                    subscribedAt = System.currentTimeMillis()
                )
            )
            true
        }
    }

    suspend fun unsubscribe(channelUrl: String) {
        channelDao.deleteByUrl(YouTubeUrlParser.normalizeChannelUrl(channelUrl))
    }

    // --- Playlists ---

    fun observePlaylists(): Flow<List<PlaylistSummary>> =
        playlistDao.observePlaylistSummaries()

    fun observePlaylistById(playlistId: Long): Flow<PlaylistEntity?> =
        playlistDao.observePlaylistById(playlistId)

    fun observePlaylistTracks(playlistId: Long): Flow<List<PlaylistTrackEntity>> =
        playlistDao.observeTracks(playlistId)

    suspend fun getPlaylistTracks(playlistId: Long): List<PlaylistTrackEntity> =
        playlistDao.getTracks(playlistId)

    suspend fun createPlaylist(name: String): Long {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "歌单名称不能为空" }
        return playlistDao.insertPlaylist(
            PlaylistEntity(name = trimmed, createdAt = System.currentTimeMillis())
        )
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "歌单名称不能为空" }
        playlistDao.renamePlaylist(playlistId, trimmed)
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    /**
     * Adds a track's canonical YouTube webpage URL (NEVER direct audio URL) into a playlist.
     * Returns true if newly inserted, false if already present in that playlist.
     */
    suspend fun addTrackToPlaylist(playlistId: Long, track: TrackItem): Boolean {
        val canonicalVideoUrl = YouTubeUrlParser.normalizeVideoUrl(track.videoUrl)
        val rowId = playlistDao.insertTrack(
            PlaylistTrackEntity(
                playlistId = playlistId,
                videoUrl = canonicalVideoUrl,
                title = track.title,
                uploaderName = track.uploaderName,
                uploaderUrl = YouTubeUrlParser.normalizeChannelUrl(track.uploaderUrl),
                thumbnailUrl = track.thumbnailUrl,
                durationSeconds = track.durationSeconds.coerceAtLeast(0L),
                addedAt = System.currentTimeMillis()
            )
        )
        return rowId != -1L
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, videoUrl: String) {
        playlistDao.removeTrack(playlistId, videoUrl)
    }

    // --- History ---

    fun observeHistory(): Flow<List<HistoryEntity>> =
        historyDao.observeAll()

    suspend fun recordPlaybackHistory(track: TrackItem) {
        val canonicalVideoUrl = YouTubeUrlParser.normalizeVideoUrl(track.videoUrl)
        historyDao.upsert(
            HistoryEntity(
                videoUrl = canonicalVideoUrl,
                title = track.title,
                author = track.uploaderName.ifBlank { "未知作者" },
                channelUrl = YouTubeUrlParser.normalizeChannelUrl(track.uploaderUrl),
                thumbnailUrl = track.thumbnailUrl,
                durationSeconds = track.durationSeconds.coerceAtLeast(0L),
                lastPlayedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteHistoryItem(videoUrl: String) {
        historyDao.deleteByUrl(videoUrl)
    }

    suspend fun clearHistory() {
        historyDao.clearAll()
    }
}
