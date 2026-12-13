package de.cleantube.app

import android.app.Application
import de.cleantube.app.data.AppDownloader
import de.cleantube.app.data.ExternalApis
import de.cleantube.app.data.InnerTubeClient
import de.cleantube.app.data.StorageRepository
import de.cleantube.app.data.TranscriptFormatter
import de.cleantube.app.data.YouTubeRepository
import de.cleantube.app.player.PlayerController
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class CleanTubeApp : Application() {
    lateinit var storage: StorageRepository
        private set
    lateinit var downloader: AppDownloader
        private set
    lateinit var innerTube: InnerTubeClient
        private set
    lateinit var youTubeRepo: YouTubeRepository
        private set
    lateinit var externalApis: ExternalApis
        private set
    lateinit var transcriptFormatter: TranscriptFormatter
        private set
    lateinit var playerController: PlayerController
        private set

    override fun onCreate() {
        super.onCreate()
        storage = StorageRepository(this)
        downloader = AppDownloader { storage.loadAuth().cookieHeader }

        val localization = Localization.fromLocalizationCode("de-DE")
        if (localization.isPresent) {
            NewPipe.init(downloader, localization.get(), ContentCountry("DE"))
        } else {
            NewPipe.init(downloader)
        }

        innerTube = InnerTubeClient(downloader.okHttpClient) { storage.loadAuth().cookieHeader }
        youTubeRepo = YouTubeRepository(storage, innerTube)
        externalApis = ExternalApis(downloader.okHttpClient)
        transcriptFormatter = TranscriptFormatter(downloader.okHttpClient)
        playerController = PlayerController(this, downloader.okHttpClient)
    }
}
