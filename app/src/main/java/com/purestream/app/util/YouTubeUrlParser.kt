package com.purestream.app.util

import android.net.Uri
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import java.util.Locale

/**
 * Utility for detecting and normalizing YouTube video and channel URLs
 * from user search box input or Android system share intents (ACTION_SEND).
 */
object YouTubeUrlParser {

    private val URL_EXTRACT_REGEX = Regex(
        """(https?://[^\s"'<>]+|(?:www\.|m\.|music\.)?(?:youtube\.com|youtu\.be)/[^\s"'<>]+)""",
        RegexOption.IGNORE_CASE
    )

    private val VIDEO_ID_REGEX = Regex("""^[A-Za-z0-9_-]{11}$""")

    /**
     * Extracts a canonical YouTube video URL if [rawText] contains a YouTube watch, short, live,
     * or youtu.be link; returns null if [rawText] should be treated as a search keyword query.
     */
    fun extractYouTubeVideoUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val trimmed = rawText.trim()

        // Find candidate URL inside text (works for both direct URL paste and "Title https://youtu.be/..." share text)
        val candidateMatch = URL_EXTRACT_REGEX.find(trimmed)?.value ?: return null
        val withScheme = if (candidateMatch.startsWith("http://", ignoreCase = true) ||
            candidateMatch.startsWith("https://", ignoreCase = true)
        ) {
            candidateMatch
        } else {
            "https://$candidateMatch"
        }

        // First try direct video ID extraction for common YouTube URL formats
        extractVideoId(withScheme)?.let { videoId ->
            return "https://www.youtube.com/watch?v=$videoId"
        }

        // Fallback to NewPipeExtractor's own YouTube link classifier
        return try {
            val linkType = ServiceList.YouTube.getLinkTypeByUrl(withScheme)
            if (linkType == StreamingService.LinkType.STREAM) {
                val id = ServiceList.YouTube.streamLHFactory.getId(withScheme)
                "https://www.youtube.com/watch?v=$id"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun normalizeVideoUrl(url: String): String {
        val trimmed = url.trim()
        extractVideoId(trimmed)?.let { id ->
            return "https://www.youtube.com/watch?v=$id"
        }
        return trimmed
    }

    fun normalizeChannelUrl(url: String): String {
        val trimmed = url.trim().removeSuffix("/")
        if (trimmed.isBlank()) return ""
        return try {
            val id = ServiceList.YouTube.channelLHFactory.getId(trimmed)
            ServiceList.YouTube.channelLHFactory.getUrl(id)
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun extractVideoId(url: String): String? {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            val segments = uri.pathSegments

            val candidateId = when {
                host == "youtu.be" || host.endsWith(".youtu.be") -> {
                    segments.firstOrNull()
                }
                host == "youtube.com" || host.endsWith(".youtube.com") ||
                    host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") -> {
                    when {
                        uri.path == "/watch" -> uri.getQueryParameter("v")
                        segments.size >= 2 && segments[0] in setOf("shorts", "live", "embed", "v") -> {
                            segments[1]
                        }
                        else -> null
                    }
                }
                else -> null
            }

            candidateId?.takeIf { VIDEO_ID_REGEX.matches(it) }
        } catch (_: Exception) {
            null
        }
    }
}
