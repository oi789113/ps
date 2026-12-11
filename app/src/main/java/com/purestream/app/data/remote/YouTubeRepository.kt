package com.purestream.app.data.remote

import com.purestream.app.data.local.SubscribedChannelEntity
import com.purestream.app.data.model.ChannelItem
import com.purestream.app.data.model.ChannelVideosResult
import com.purestream.app.data.model.ResolvedStream
import com.purestream.app.data.model.SearchFilter
import com.purestream.app.data.model.SearchPageResult
import com.purestream.app.data.model.SubscriptionFeedResult
import com.purestream.app.data.model.SubtitleCue
import com.purestream.app.data.model.SubtitleTrack
import com.purestream.app.data.model.TrackItem
import com.purestream.app.data.model.VideoStreamOption
import com.purestream.app.util.FormatUtils
import com.purestream.app.util.SubtitleParser
import com.purestream.app.util.YouTubeUrlParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.IOException
import java.util.Locale

/**
 * Repository encapsulating all NewPipeExtractor network operations:
 * - Pure audio stream extraction (preferring m4a, then webm/opus)
 * - Keyword search & pagination with Video/Channel filters
 * - Channel video list & concurrency-throttled subscription feed aggregation
 */
class YouTubeRepository {

    private val youtubeService get() = ServiceList.YouTube

    /**
     * Dynamically extracts the latest pure audio direct URL for [videoUrl].
     * Prioritizes progressive HTTP m4a streams first, then webm/opus, sorted by bitrate.
     */
    suspend fun resolveAudioStream(videoUrl: String): Result<ResolvedStream> =
        runIoCatching {
            val canonicalUrl = YouTubeUrlParser.normalizeVideoUrl(videoUrl)
            val streamInfo = StreamInfo.getInfo(youtubeService, canonicalUrl)

            val selectedAudio = selectBestAudioStream(streamInfo.audioStreams)
            val resolvedUrl: String
            val mimeType: String?
            val bitrateKbps: Int
            val formatSuffix: String

            if (selectedAudio != null) {
                resolvedUrl = selectedAudio.content
                mimeType = selectedAudio.format?.mimeType
                bitrateKbps = selectedAudio.averageBitrate.coerceAtLeast(0)
                formatSuffix = selectedAudio.format?.suffix ?: "audio"
            } else if (streamInfo.hlsUrl.isNotBlank()) {
                // Fallback for live streams where only HLS manifest is available
                resolvedUrl = streamInfo.hlsUrl
                mimeType = "application/x-mpegURL"
                bitrateKbps = 0
                formatSuffix = "hls"
            } else {
                val fallbackVideo = streamInfo.videoStreams
                    .firstOrNull { it.isUrl && it.content.isNotBlank() }
                    ?: throw IllegalStateException("未找到可播放的音频流（该视频可能受限或正在直播准备中）")
                resolvedUrl = fallbackVideo.content
                mimeType = fallbackVideo.format?.mimeType
                bitrateKbps = 0
                formatSuffix = fallbackVideo.format?.suffix ?: "mp4"
            }

            val track = TrackItem(
                videoUrl = canonicalUrl,
                title = streamInfo.name.ifBlank { "未知标题" },
                uploaderName = streamInfo.uploaderName.ifBlank { "未知频道" },
                uploaderUrl = YouTubeUrlParser.normalizeChannelUrl(streamInfo.uploaderUrl),
                uploaderAvatarUrl = streamInfo.uploaderAvatars.pickBestImageUrl(),
                thumbnailUrl = streamInfo.thumbnails.pickBestImageUrl(),
                durationSeconds = streamInfo.duration.coerceAtLeast(0L),
                uploadDateMillis = streamInfo.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli()
                    ?: FormatUtils.estimateUploadMillis(streamInfo.textualUploadDate),
                textualUploadDate = streamInfo.textualUploadDate,
                viewCount = streamInfo.viewCount
            )

            val subtitleTracks = extractSubtitleTracks(streamInfo.subtitles)
            val videoOptions = extractVideoOptions(
                videoOnlyStreams = streamInfo.videoOnlyStreams,
                muxedVideoStreams = streamInfo.videoStreams,
                hlsUrl = streamInfo.hlsUrl,
                canMergeWithPureAudio = selectedAudio != null
            )
            val defaultQuality = pickDefaultVideoQuality(videoOptions)

            ResolvedStream(
                track = track,
                audioStreamUrl = resolvedUrl,
                mimeType = mimeType,
                bitrateKbps = bitrateKbps,
                formatSuffix = formatSuffix,
                subtitles = subtitleTracks,
                videoOptions = videoOptions,
                defaultVideoQuality = defaultQuality
            )
        }

    /**
     * Downloads and parses the selected [SubtitleTrack] (VTT or TTML) into chronologically
     * sorted [SubtitleCue] items using the shared OkHttp client.
     */
    suspend fun fetchSubtitleCues(track: SubtitleTrack): Result<List<SubtitleCue>> =
        runIoCatching {
            val rawText = downloadSubtitleText(track.url)
            val parsed = SubtitleParser.parse(rawText, track.format)
            if (parsed.isNotEmpty()) {
                return@runIoCatching parsed
            }
            // Seamless fallback: if YouTube TTML response was empty, retry with VTT format query
            if (track.url.contains("fmt=ttml", ignoreCase = true)) {
                val vttUrl = track.url.replace("fmt=ttml", "fmt=vtt", ignoreCase = true)
                val vttText = downloadSubtitleText(vttUrl)
                return@runIoCatching SubtitleParser.parse(vttText, "VTT")
            }
            emptyList()
        }

    private fun downloadSubtitleText(url: String): String {
        val client = DownloaderImpl.getInstance().okHttpClient
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DownloaderImpl.USER_AGENT)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("字幕下载失败 (HTTP ${response.code})")
            }
            return response.body?.string().orEmpty()
        }
    }

    /**
     * Searches YouTube by keyword and filter (VIDEOS or CHANNELS).
     */
    suspend fun search(
        query: String,
        filter: SearchFilter
    ): Result<SearchPageResult> = runIoCatching {
        val contentFilter = when (filter) {
            SearchFilter.VIDEOS -> YoutubeSearchQueryHandlerFactory.VIDEOS
            SearchFilter.CHANNELS -> YoutubeSearchQueryHandlerFactory.CHANNELS
        }
        val queryHandler = youtubeService.searchQHFactory.fromQuery(
            query.trim(),
            listOf(contentFilter),
            ""
        )
        val extractor = youtubeService.getSearchExtractor(queryHandler)
        extractor.fetchPage()
        val initialPage = extractor.initialPage
        mapInfoItemsPage(initialPage.items, initialPage.nextPage)
    }

    /**
     * Loads the next search result page using NewPipeExtractor's [SearchExtractor.getPage].
     */
    suspend fun searchNextPage(
        query: String,
        filter: SearchFilter,
        page: Page
    ): Result<SearchPageResult> = runIoCatching {
        if (!Page.isValid(page)) {
            return@runIoCatching SearchPageResult(emptyList(), emptyList(), null)
        }
        val contentFilter = when (filter) {
            SearchFilter.VIDEOS -> YoutubeSearchQueryHandlerFactory.VIDEOS
            SearchFilter.CHANNELS -> YoutubeSearchQueryHandlerFactory.CHANNELS
        }
        val queryHandler = youtubeService.searchQHFactory.fromQuery(
            query.trim(),
            listOf(contentFilter),
            ""
        )
        val extractor = youtubeService.getSearchExtractor(queryHandler)
        val nextItemsPage = extractor.getPage(page)
        mapInfoItemsPage(nextItemsPage.items, nextItemsPage.nextPage)
    }

    /**
     * Fetches a specific YouTube channel's metadata and video tab items (with optional pagination).
     */
    suspend fun fetchChannelVideos(
        channelUrl: String,
        nextPage: Page? = null,
        cachedChannel: ChannelItem? = null
    ): Result<ChannelVideosResult> = runIoCatching {
        val normalizedUrl = YouTubeUrlParser.normalizeChannelUrl(channelUrl)
        val channelExtractor = youtubeService.getChannelExtractor(normalizedUrl)
        channelExtractor.fetchPage()

        val channelInfo = ChannelItem(
            channelUrl = YouTubeUrlParser.normalizeChannelUrl(channelExtractor.url.ifBlank { normalizedUrl }),
            name = channelExtractor.name.ifBlank { cachedChannel?.name ?: "未知频道" },
            avatarUrl = channelExtractor.avatars.pickBestImageUrl()
                .ifBlank { cachedChannel?.avatarUrl.orEmpty() },
            subscriberCount = runCatching { channelExtractor.subscriberCount }.getOrDefault(-1L),
            description = runCatching { channelExtractor.description }.getOrDefault("")
        )

        val tabs = channelExtractor.tabs
        val videosTab = tabs.firstOrNull { tab ->
            tab.contentFilters.any { it.equals(ChannelTabs.VIDEOS, ignoreCase = true) }
        } ?: tabs.firstOrNull()

        if (videosTab == null) {
            return@runIoCatching ChannelVideosResult(
                channel = channelInfo,
                videos = emptyList(),
                nextPage = null
            )
        }

        val tabExtractor = youtubeService.getChannelTabExtractor(videosTab)
        val itemsPage = if (nextPage == null) {
            tabExtractor.fetchPage()
            tabExtractor.initialPage
        } else {
            if (!Page.isValid(nextPage)) {
                return@runIoCatching ChannelVideosResult(channelInfo, emptyList(), null)
            }
            tabExtractor.getPage(nextPage)
        }

        val videos = itemsPage.items
            .filterIsInstance<StreamInfoItem>()
            .map { item -> item.toTrackItem(fallbackChannel = channelInfo) }

        ChannelVideosResult(
            channel = channelInfo,
            videos = videos,
            nextPage = itemsPage.nextPage?.takeIf { Page.isValid(it) }
        )
    }

    /**
     * Concurrently fetches latest videos across all [subscribedChannels] using [ChannelExtractor],
     * limiting concurrency with a [Semaphore] (max 3 concurrent requests) to avoid triggering
     * YouTube anti-bot rate limits, and aggregates results sorted by publish time descending.
     */
    suspend fun fetchSubscriptionsFeed(
        subscribedChannels: List<SubscribedChannelEntity>,
        maxVideosPerChannel: Int = 12
    ): Result<SubscriptionFeedResult> = runIoCatching {
        if (subscribedChannels.isEmpty()) {
            return@runIoCatching SubscriptionFeedResult(emptyList(), 0)
        }

        val semaphore = Semaphore(permits = MAX_FEED_CONCURRENCY)

        val channelResults = coroutineScope {
            subscribedChannels.map { entity ->
                async {
                    semaphore.withPermit {
                        fetchChannelVideos(
                            channelUrl = entity.channelUrl,
                            cachedChannel = ChannelItem(
                                channelUrl = entity.channelUrl,
                                name = entity.channelName,
                                avatarUrl = entity.avatarUrl
                            )
                        ).map { result ->
                            result.videos.take(maxVideosPerChannel)
                        }
                    }
                }
            }.awaitAll()
        }

        val aggregatedVideos = mutableListOf<TrackItem>()
        var failedCount = 0

        channelResults.forEach { res ->
            res.onSuccess { list ->
                aggregatedVideos.addAll(list)
            }.onFailure {
                failedCount++
            }
        }

        if (aggregatedVideos.isEmpty() && failedCount > 0) {
            val firstError = channelResults.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: IllegalStateException("拉取订阅频道更新失败")
            throw firstError
        }

        val deduplicatedSorted = aggregatedVideos
            .distinctBy { it.videoUrl }
            .sortedByDescending { it.uploadDateMillis ?: 0L }

        SubscriptionFeedResult(
            videos = deduplicatedSorted,
            failedChannelsCount = failedCount
        )
    }

    private fun extractSubtitleTracks(rawSubtitles: List<SubtitlesStream>?): List<SubtitleTrack> {
        if (rawSubtitles.isNullOrEmpty()) return emptyList()
        val urlSubs = rawSubtitles.filter { it.isUrl && !it.content.isNullOrBlank() }
        if (urlSubs.isEmpty()) return emptyList()

        // Prefer VTT or TTML subtitle streams; fall back to others only if neither is present
        val vttOrTtml = urlSubs.filter {
            it.format == MediaFormat.VTT || it.format == MediaFormat.TTML
        }
        val candidates = vttOrTtml.ifEmpty { urlSubs }

        val mapped = candidates
            .sortedBy { stream ->
                when (stream.format) {
                    MediaFormat.VTT -> 0
                    MediaFormat.TTML -> 1
                    else -> 2
                }
            }
            .mapIndexed { index, sub ->
                val langTag = sub.languageTag.orEmpty().trim()
                val rawName = sub.name?.trim().orEmpty()
                val rawDisplay = sub.displayLanguageName?.trim().orEmpty()

                val baseDisplay = (rawName.ifBlank { rawDisplay }.ifBlank { langTag }.ifBlank { "未知语言" })
                    .replace(Regex("""\s*\(auto-generated\)\s*""", RegexOption.IGNORE_CASE), "")
                    .replace("（自动生成）", "")
                    .replace("(自动生成)", "")
                    .trim()

                val formatLabel = when (sub.format) {
                    MediaFormat.VTT -> "VTT"
                    MediaFormat.TTML -> "TTML"
                    else -> sub.format?.suffix?.uppercase(Locale.ROOT) ?: "XML"
                }

                SubtitleTrack(
                    id = "${langTag}_${sub.isAutoGenerated}_${baseDisplay}_$index",
                    displayLanguageName = baseDisplay.ifBlank { langTag.ifBlank { "字幕" } },
                    languageTag = langTag,
                    isAutoGenerated = sub.isAutoGenerated,
                    format = formatLabel,
                    url = sub.content
                )
            }
            // Deduplicate identical (languageTag, isAutoGenerated, displayLanguageName) tracks across formats
            .distinctBy { "${it.languageTag.lowercase(Locale.ROOT)}|${it.isAutoGenerated}|${it.displayLanguageName.lowercase(Locale.ROOT)}" }

        // Sort: manual subtitles first, then auto-generated; prefer Chinese & English near top
        return mapped.sortedWith(
            compareBy<SubtitleTrack> { if (it.isAutoGenerated) 1 else 0 }
                .thenBy { track ->
                    val tag = track.languageTag.lowercase(Locale.ROOT)
                    when {
                        tag.startsWith("zh") -> 0
                        tag.startsWith("en") -> 1
                        else -> 2
                    }
                }
                .thenBy { it.displayLanguageName }
        )
    }

    private fun extractVideoOptions(
        videoOnlyStreams: List<VideoStream>?,
        muxedVideoStreams: List<VideoStream>?,
        hlsUrl: String?,
        canMergeWithPureAudio: Boolean
    ): List<VideoStreamOption> {
        data class Candidate(
            val stream: VideoStream,
            val tierHeight: Int,
            val isVideoOnly: Boolean
        )

        val candidates = mutableListOf<Candidate>()

        if (canMergeWithPureAudio && !videoOnlyStreams.isNullOrEmpty()) {
            videoOnlyStreams.forEach { vs ->
                if (vs.isUrl && !vs.content.isNullOrBlank()) {
                    val h = resolveTierHeight(vs)
                    if (h in 144..1080 && (vs.format == MediaFormat.MPEG_4 || vs.format == MediaFormat.WEBM)) {
                        candidates.add(Candidate(vs, h, isVideoOnly = true))
                    }
                }
            }
        }

        if (!muxedVideoStreams.isNullOrEmpty()) {
            muxedVideoStreams.forEach { vs ->
                if (vs.isUrl && !vs.content.isNullOrBlank()) {
                    val h = resolveTierHeight(vs)
                    if (h in 144..1080) {
                        candidates.add(Candidate(vs, h, isVideoOnly = false))
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            if (!hlsUrl.isNullOrBlank()) {
                return listOf(
                    VideoStreamOption(
                        qualityLabel = "自动 (直播)",
                        height = 720,
                        fps = 30,
                        videoUrl = hlsUrl,
                        mimeType = "application/x-mpegURL",
                        formatSuffix = "HLS",
                        codecLabel = "HLS",
                        isVideoOnly = false
                    )
                )
            }
            return emptyList()
        }

        val sortedCandidates = candidates.sortedWith(
            compareByDescending<Candidate> { it.tierHeight }
                .thenBy { cand ->
                    if (cand.stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP) 0 else 1
                }
                .thenBy { cand ->
                    // Prefer video-only merged with high-bitrate pure audio over lower-bitrate muxed streams
                    if (cand.isVideoOnly) 0 else 1
                }
                .thenBy { cand ->
                    // Prefer MP4 H.264 first (universal hardware decode), then WebM VP9, then others, AV1 last
                    val codecLower = cand.stream.codec?.lowercase(Locale.ROOT).orEmpty()
                    val fmt = cand.stream.format
                    when {
                        fmt == MediaFormat.MPEG_4 && codecLower.startsWith("avc") -> 0
                        fmt == MediaFormat.WEBM && (codecLower.startsWith("vp9") || codecLower.startsWith("vp09")) -> 1
                        fmt == MediaFormat.MPEG_4 && !codecLower.startsWith("av01") -> 2
                        fmt == MediaFormat.WEBM && !codecLower.startsWith("av01") -> 3
                        else -> 4
                    }
                }
                .thenByDescending { cand -> cand.stream.fps.coerceAtMost(60) }
                .thenByDescending { cand -> cand.stream.bitrate }
        )

        return sortedCandidates
            .distinctBy { "${it.tierHeight}p" }
            .sortedByDescending { it.tierHeight }
            .map { cand ->
                val vs = cand.stream
                val codecLower = vs.codec?.lowercase(Locale.ROOT).orEmpty()
                val shortCodec = when {
                    codecLower.startsWith("avc") -> "H.264"
                    codecLower.startsWith("vp9") || codecLower.startsWith("vp09") -> "VP9"
                    codecLower.startsWith("av01") -> "AV1"
                    else -> vs.format?.name ?: "MP4"
                }
                VideoStreamOption(
                    qualityLabel = "${cand.tierHeight}p",
                    height = cand.tierHeight,
                    fps = vs.fps.coerceAtLeast(30),
                    videoUrl = vs.content,
                    mimeType = vs.format?.mimeType,
                    formatSuffix = vs.format?.suffix?.uppercase(Locale.ROOT) ?: "MP4",
                    codecLabel = shortCodec,
                    isVideoOnly = cand.isVideoOnly
                )
            }
    }

    private fun resolveTierHeight(stream: VideoStream): Int {
        val fromResString = RESOLUTION_HEIGHT_REGEX
            .find(stream.getResolution().orEmpty())
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        if (fromResString != null && fromResString > 0) {
            return fromResString
        }
        val w = stream.width
        val h = stream.height
        return when {
            w > 0 && h > 0 -> minOf(w, h) // Handles both 16:9 landscape and 9:16 vertical Shorts
            h > 0 -> h
            else -> 0
        }
    }

    private fun pickDefaultVideoQuality(options: List<VideoStreamOption>): String? {
        if (options.isEmpty()) return null
        val preferredOrder = listOf("720p", "480p", "1080p", "360p", "240p")
        for (preferred in preferredOrder) {
            options.firstOrNull { it.qualityLabel == preferred }?.let { return it.qualityLabel }
        }
        return options.first().qualityLabel
    }

    private fun selectBestAudioStream(streams: List<AudioStream>?): AudioStream? {
        if (streams.isNullOrEmpty()) return null
        val playableUrlStreams = streams.filter { it.isUrl && !it.content.isNullOrBlank() }
        if (playableUrlStreams.isEmpty()) return null

        return playableUrlStreams.sortedWith(
            compareBy<AudioStream> { stream ->
                // Prefer direct progressive HTTP over adaptive manifest segments
                if (stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP) 0 else 1
            }.thenBy { stream ->
                // Prefer M4A (hardware AAC) first, then WEBM/OPUS second, others third
                when (stream.format) {
                    MediaFormat.M4A -> 0
                    MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS, MediaFormat.OPUS -> 1
                    else -> 2
                }
            }.thenByDescending { stream ->
                stream.averageBitrate
            }
        ).firstOrNull()
    }

    private fun mapInfoItemsPage(items: List<InfoItem>, nextPage: Page?): SearchPageResult {
        val videos = mutableListOf<TrackItem>()
        val channels = mutableListOf<ChannelItem>()

        items.forEach { item ->
            when (item) {
                is StreamInfoItem -> videos.add(item.toTrackItem())
                is ChannelInfoItem -> channels.add(item.toChannelItem())
            }
        }

        return SearchPageResult(
            videos = videos,
            channels = channels,
            nextPage = nextPage?.takeIf { Page.isValid(it) }
        )
    }

    private fun StreamInfoItem.toTrackItem(fallbackChannel: ChannelItem? = null): TrackItem {
        val uploadMillis = runCatching {
            uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli()
        }.getOrNull() ?: FormatUtils.estimateUploadMillis(textualUploadDate)

        return TrackItem(
            videoUrl = YouTubeUrlParser.normalizeVideoUrl(url),
            title = name.ifBlank { "未知视频" },
            uploaderName = uploaderName?.takeIf { it.isNotBlank() }
                ?: fallbackChannel?.name
                ?: "未知频道",
            uploaderUrl = uploaderUrl?.takeIf { it.isNotBlank() }
                ?.let { YouTubeUrlParser.normalizeChannelUrl(it) }
                ?: fallbackChannel?.channelUrl.orEmpty(),
            uploaderAvatarUrl = uploaderAvatars.pickBestImageUrl()
                .ifBlank { fallbackChannel?.avatarUrl.orEmpty() },
            thumbnailUrl = thumbnails.pickBestImageUrl(),
            durationSeconds = duration.coerceAtLeast(0L),
            uploadDateMillis = uploadMillis,
            textualUploadDate = textualUploadDate,
            viewCount = viewCount
        )
    }

    private fun ChannelInfoItem.toChannelItem(): ChannelItem {
        return ChannelItem(
            channelUrl = YouTubeUrlParser.normalizeChannelUrl(url),
            name = name.ifBlank { "未知频道" },
            avatarUrl = thumbnails.pickBestImageUrl(),
            subscriberCount = subscriberCount,
            description = description.orEmpty()
        )
    }

    private fun List<Image>?.pickBestImageUrl(): String {
        if (this.isNullOrEmpty()) return ""
        return this.maxByOrNull { img ->
            val h = img.height.coerceAtLeast(1)
            val w = img.width.coerceAtLeast(1)
            h * w
        }?.url.orEmpty()
    }

    private suspend inline fun <T> runIoCatching(crossinline block: suspend () -> T): Result<T> {
        return withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }
    }

    companion object {
        private const val MAX_FEED_CONCURRENCY = 3
        private val RESOLUTION_HEIGHT_REGEX = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
    }
}
