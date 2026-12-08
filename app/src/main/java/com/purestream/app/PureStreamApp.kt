package com.purestream.app

import android.app.Application
import com.purestream.app.data.local.AppDatabase
import com.purestream.app.data.remote.DownloaderImpl
import com.purestream.app.data.remote.YouTubeRepository
import com.purestream.app.data.repository.LocalRepository
import com.purestream.app.playback.PlaybackQueueManager
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.util.Locale

class PureStreamApp : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var localRepository: LocalRepository
        private set

    lateinit var youTubeRepository: YouTubeRepository
        private set

    lateinit var playbackQueueManager: PlaybackQueueManager
        private set

    override fun onCreate() {
        super.onCreate()

        // Initialize OkHttp Downloader & NewPipeExtractor engine
        val downloader = DownloaderImpl.init()
        val sysLocale = Locale.getDefault()
        val localization = runCatching {
            Localization(
                sysLocale.language.ifBlank { "zh" },
                sysLocale.country.ifBlank { "CN" }
            )
        }.getOrDefault(Localization.DEFAULT)
        val contentCountry = runCatching {
            ContentCountry(sysLocale.country.ifBlank { "US" })
        }.getOrDefault(ContentCountry.DEFAULT)

        NewPipe.init(downloader, localization, contentCountry)

        database = AppDatabase.getInstance(this)
        localRepository = LocalRepository(database)
        youTubeRepository = YouTubeRepository()
        playbackQueueManager = PlaybackQueueManager(
            appContext = this,
            youTubeRepository = youTubeRepository,
            localRepository = localRepository
        )
    }
}
