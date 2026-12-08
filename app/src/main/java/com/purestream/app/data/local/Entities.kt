package com.purestream.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local subscribed YouTube channel entity.
 * Stored purely locally without requiring any Google/YouTube login.
 */
@Entity(tableName = "subscribed_channels")
data class SubscribedChannelEntity(
    @PrimaryKey
    val channelUrl: String,
    val channelName: String,
    val avatarUrl: String,
    val subscribedAt: Long = System.currentTimeMillis()
)

/**
 * Local playlist metadata entity.
 */
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Track inside a local playlist.
 *
 * IMPORTANT ANTI-EXPIRATION DESIGN:
 * Only the canonical YouTube web page URL ([videoUrl]) is persisted here.
 * Ephemeral direct audio stream URLs (googlevideo.com) are NEVER stored in Room.
 */
@Entity(
    tableName = "playlist_tracks",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["playlistId", "videoUrl"], unique = true)
    ]
)
data class PlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val playlistId: Long,
    val videoUrl: String,
    val title: String,
    val uploaderName: String,
    val uploaderUrl: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val addedAt: Long = System.currentTimeMillis()
)

/**
 * Summary projection for displaying playlists alongside track count and latest cover image.
 */
data class PlaylistSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val trackCount: Int,
    val coverUrl: String?
)

/**
 * Playback history entity.
 * Primary key [videoUrl] guarantees automatic deduplication; updating [lastPlayedAt]
 * bumps re-played videos to the top of the history list.
 */
@Entity(tableName = "playback_history")
data class HistoryEntity(
    @PrimaryKey
    val videoUrl: String,
    val title: String,
    val author: String,
    val channelUrl: String = "",
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val lastPlayedAt: Long = System.currentTimeMillis()
)
