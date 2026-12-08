package com.purestream.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscribedChannelDao {

    @Query("SELECT * FROM subscribed_channels ORDER BY subscribedAt DESC")
    fun observeAll(): Flow<List<SubscribedChannelEntity>>

    @Query("SELECT * FROM subscribed_channels ORDER BY subscribedAt DESC")
    suspend fun getAll(): List<SubscribedChannelEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM subscribed_channels WHERE channelUrl = :channelUrl)")
    fun observeIsSubscribed(channelUrl: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM subscribed_channels WHERE channelUrl = :channelUrl)")
    suspend fun isSubscribed(channelUrl: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(channel: SubscribedChannelEntity)

    @Query("DELETE FROM subscribed_channels WHERE channelUrl = :channelUrl")
    suspend fun deleteByUrl(channelUrl: String)
}

@Dao
interface PlaylistDao {

    @Query(
        """
        SELECT 
            p.id AS id,
            p.name AS name,
            p.createdAt AS createdAt,
            COUNT(t.id) AS trackCount,
            (
                SELECT t2.thumbnailUrl 
                FROM playlist_tracks t2 
                WHERE t2.playlistId = p.id 
                ORDER BY t2.addedAt DESC 
                LIMIT 1
            ) AS coverUrl
        FROM playlists p
        LEFT JOIN playlist_tracks t ON p.id = t.playlistId
        GROUP BY p.id
        ORDER BY p.createdAt DESC
        """
    )
    fun observePlaylistSummaries(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylistById(playlistId: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY addedAt ASC")
    fun observeTracks(playlistId: Long): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY addedAt ASC")
    suspend fun getTracks(playlistId: Long): List<PlaylistTrackEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :newName WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, newName: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrack(track: PlaylistTrackEntity): Long

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND videoUrl = :videoUrl")
    suspend fun removeTrack(playlistId: Long, videoUrl: String)
}

@Dao
interface HistoryDao {

    @Query("SELECT * FROM playback_history ORDER BY lastPlayedAt DESC")
    fun observeAll(): Flow<List<HistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(history: HistoryEntity)

    @Query("DELETE FROM playback_history WHERE videoUrl = :videoUrl")
    suspend fun deleteByUrl(videoUrl: String)

    @Query("DELETE FROM playback_history")
    suspend fun clearAll()
}
