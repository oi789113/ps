package com.purestream.app.data.remote

import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Custom OkHttp-backed implementation of NewPipeExtractor's [Downloader].
 */
class DownloaderImpl private constructor(
    val okHttpClient: OkHttpClient
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requiresBody = httpMethod.uppercase(Locale.ROOT) in METHODS_REQUIRING_BODY
        val requestBody: RequestBody? = when {
            dataToSend != null -> dataToSend.toRequestBody(null)
            requiresBody -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val requestBuilder = okhttp3.Request.Builder()
            .url(url)
            .method(httpMethod, requestBody)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")

        var hasCookieHeader = false
        headers.forEach { (headerName, headerValueList) ->
            if (headerName.equals("Cookie", ignoreCase = true)) {
                hasCookieHeader = true
            }
            requestBuilder.removeHeader(headerName)
            headerValueList.forEach { headerValue ->
                requestBuilder.addHeader(headerName, headerValue)
            }
        }

        if (!hasCookieHeader && url.contains("youtube.com", ignoreCase = true)) {
            requestBuilder.addHeader("Cookie", YOUTUBE_CONSENT_COOKIE)
        }

        okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }

            val responseBodyString = response.body?.string() ?: ""
            val latestUrl = response.request.url.toString()

            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                responseBodyString,
                latestUrl
            )
        }
    }

    companion object {
        private val METHODS_REQUIRING_BODY = setOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT")
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

        // Standard SOCS cookie to bypass YouTube's GDPR consent interstitial without login
        private const val YOUTUBE_CONSENT_COOKIE =
            "SOCS=CAESEwgDEgk0ODE3Nzk3MjQaAmVuIAEaBgiA_LyaBg"

        @Volatile
        private var instance: DownloaderImpl? = null

        fun init(customBuilder: OkHttpClient.Builder? = null): DownloaderImpl {
            val builder = customBuilder ?: OkHttpClient.Builder()
            val client = builder
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
            return DownloaderImpl(client).also { instance = it }
        }

        fun getInstance(): DownloaderImpl {
            return instance ?: synchronized(this) {
                instance ?: init()
            }
        }
    }
}
