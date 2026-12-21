package de.cleantube.app

import android.app.Application
import de.cleantube.app.data.AppDownloader
import de.cleantube.app.data.ExternalApis
import de.cleantube.app.data.InnerTubeClient
import de.cleantube.app.data.LibraryRepository
import de.cleantube.app.data.StorageRepository
import de.cleantube.app.data.TranscriptFormatter
import de.cleantube.app.data.YouTubeRepository
import de.cleantube.app.player.PlayerController
import de.cleantube.app.ui.WatchController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.io.File

class CleanTubeApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var storage: StorageRepository
        private set
    lateinit var library: LibraryRepository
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

    val watch: WatchController by lazy {
        WatchController(this, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }

    override fun onCreate() {
        super.onCreate()
        storage = StorageRepository(this)
        library = LibraryRepository(File(filesDir, "bibliothek.json"), appScope)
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
