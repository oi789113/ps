package com.purestream.app.util

import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "直播 / 未知"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatMillis(ms: Long): String {
        if (ms <= 0L) return "00:00"
        return formatDuration(ms / 1000L)
    }

    fun formatSubscribers(count: Long): String {
        if (count < 0L) return "订阅人数未知"
        return when {
            count >= 100_000_000L -> String.format(Locale.US, "%.1f 亿订阅者", count / 100_000_000.0)
            count >= 10_000L -> String.format(Locale.US, "%.1f 万订阅者", count / 10_000.0)
            else -> "$count 位订阅者"
        }
    }

    fun formatViews(count: Long): String? {
        if (count < 0L) return null
        return when {
            count >= 100_000_000L -> String.format(Locale.US, "%.1f 亿次观看", count / 100_000_000.0)
            count >= 10_000L -> String.format(Locale.US, "%.1f 万次观看", count / 10_000.0)
            else -> "${count}次观看"
        }
    }

    fun formatTimestamp(epochMillis: Long): String {
        val formatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        return formatter.format(Date(epochMillis))
    }

    /**
     * Fallback relative date parser when YouTube only provides textualUploadDate (e.g. "3 hours ago", "2天前").
     */
    fun estimateUploadMillis(textualDate: String?): Long? {
        if (textualDate.isNullOrBlank()) return null
        val lower = textualDate.lowercase(Locale.ROOT)
        val number = Regex("""(\d+)""").find(lower)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return null
        val now = System.currentTimeMillis()
        val unitMs = when {
            lower.contains("second") || lower.contains("秒") -> 1_000L
            lower.contains("minute") || lower.contains("分") -> 60_000L
            lower.contains("hour") || lower.contains("小时") || lower.contains("時") -> 3_600_000L
            lower.contains("day") || lower.contains("天") || lower.contains("日") -> 86_400_000L
            lower.contains("week") || lower.contains("周") || lower.contains("週") -> 7 * 86_400_000L
            lower.contains("month") || lower.contains("月") -> 30 * 86_400_000L
            lower.contains("year") || lower.contains("年") -> 365 * 86_400_000L
            else -> return null
        }
        return now - (number * unitMs)
    }

    fun friendlyErrorMessage(throwable: Throwable): String {
        return when (throwable) {
            is ReCaptchaException -> "请求过于频繁触发 YouTube 验证 (429)，请稍后再试"
            is AgeRestrictedContentException -> "该视频受年龄限制，无法免登录播放"
            is GeographicRestrictionException -> "该视频在当前地区受限，无法播放"
            is PrivateContentException -> "该视频为私享内容，无法访问"
            is ContentNotAvailableException -> "视频不可用：${throwable.message ?: "内容已下架或受限"}"
            is UnknownHostException -> "网络未连接或无法访问 YouTube，请检查网络环境"
            is SocketTimeoutException -> "连接超时，请检查网络状况后重试"
            is IOException -> "网络请求失败：${throwable.localizedMessage ?: "IO 异常"}"
            else -> "解析失败：${throwable.localizedMessage ?: "未知错误"}"
        }
    }
}
