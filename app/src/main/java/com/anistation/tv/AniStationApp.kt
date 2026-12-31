package com.anistation.tv

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.anistation.tv.background.CfModelSyncScheduler
import com.anistation.tv.background.OngoingEpisodeTrackerScheduler
import com.anistation.tv.crash.CrashHandler
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.remote.AksorStreamExtractor
import com.anistation.tv.data.remote.AniLibriaProvider
import com.anistation.tv.data.remote.AniboomStreamExtractor
import com.anistation.tv.data.remote.AnimeGoStreamSource
import com.anistation.tv.data.remote.CvhStreamExtractor
import com.anistation.tv.data.remote.DohProvider
import com.anistation.tv.data.remote.KodikStreamExtractor
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.data.remote.SameBandStreamSource
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.domain.provider.StreamSourceRegistry
import com.anistation.tv.perf.StartupPerformanceTracker
import com.anistation.tv.tv.WatchNextManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Call

class AniStationApp : Application(), SingletonImageLoader.Factory, Configuration.Provider {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    lateinit var repository: AnimeRepository
        private set

    override fun onCreate() {
        StartupPerformanceTracker.markAppCreateStart()
        super.onCreate()
        if (CrashHandler.isCrashProcess(this)) {
            return
        }
        CrashHandler.install(this)
        NetworkHelper.markDohInitPending()

        val settingsStore = SettingsStore(this)
        val database = AppDatabase.build(this)

        appScope.launch {
            val settings = runCatching { settingsStore.current() }.getOrNull()
            runCatching {
                NetworkHelper.configureDoh(DohProvider.fromId(settings?.dohProviderId))
            }
            // Defer WorkManager SQLite / JobScheduler initialization until after cold start settles
            delay(5_000L)
            if (settings != null) {
                runCatching {
                    OngoingEpisodeTrackerScheduler.syncSchedule(
                        context = this@AniStationApp,
                        enabled = settings.ongoingTrackerEnabled,
                        intervalHours = settings.ongoingTrackerIntervalHours,
                        policy = ExistingPeriodicWorkPolicy.KEEP,
                    )
                    CfModelSyncScheduler.ensureScheduled(context = this@AniStationApp)
                }
            }
        }

        // Register all anime catalog providers here.
        // Adding a new website is as simple as implementing AnimeProvider and adding it to this list.
        val kodikExtractor = KodikStreamExtractor()
        val cvhExtractor = CvhStreamExtractor()
        val aksorExtractor = AksorStreamExtractor()
        val aniboomExtractor = AniboomStreamExtractor()
        val aniLibriaProvider = AniLibriaProvider()
        val yummyProvider = YummyAnimeProvider(
            settingsStore = settingsStore,
            kodikExtractor = kodikExtractor,
            cvhExtractor = cvhExtractor,
            aksorExtractor = aksorExtractor,
            aniLibriaProvider = aniLibriaProvider,
        )
        val shikimoriProvider = ShikimoriProvider(
            yummyProvider = yummyProvider,
            aniLibriaProvider = aniLibriaProvider,
            cvhExtractor = cvhExtractor,
        )
        val registry = ProviderRegistry(
            providers = listOf(
                yummyProvider,
                aniLibriaProvider,
                shikimoriProvider,
            ),
        )
        val streamSourceRegistry = StreamSourceRegistry(
            allSources = listOf(
                AnimeGoStreamSource(aniboomExtractor = aniboomExtractor),
                SameBandStreamSource(),
            ),
        )

        repository = AnimeRepository(
            registry = registry,
            streamSourceRegistry = streamSourceRegistry,
            db = database,
            settingsStore = settingsStore,
            onWatchNextUpdate = { anime, ep, pos, dur, completed ->
                WatchNextManager.updateWatchNext(this, anime, ep, pos, dur, completed)
            },
            onWatchNextRemove = { compositeKey ->
                WatchNextManager.removeWatchNext(this, compositeKey)
            },
            cfModelStorageDir = java.io.File(applicationContext.filesDir, "recommendations"),
            homeCacheDir = java.io.File(applicationContext.cacheDir, "home_cache"),
            aniboomExtractor = aniboomExtractor,
        )
        StartupPerformanceTracker.markAppCreateEnd()

        appScope.launch {
            delay(3_000L)
            runCatching { repository.repairRegressedWatchStates() }
        }
    }

    /**
     * Route all Coil 3 AsyncImage loads through NetworkHelper.imageOkHttpClient so dynamic
     * DNS-over-HTTPS (DoH) changes immediately apply to posters, backdrops, and avatars
     * without contending with API JSON requests on the same Dispatcher,
     * and attach User-Agent + CDN-appropriate Referer headers to avoid hotlink 403s.
     */
    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .crossfade(false)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(128L * 1024L * 1024L)
                    .build()
            }
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = {
                            Call.Factory { request ->
                                val host = request.url.host.lowercase()
                                val builder = request.newBuilder()
                                if (request.header("User-Agent").isNullOrBlank()) {
                                    builder.header("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
                                }
                                if (request.header("Referer").isNullOrBlank()) {
                                    val referer = when {
                                        host == "yani.tv" || host.endsWith(".yani.tv") ||
                                            host == "yummyani.me" || host.endsWith(".yummyani.me") ->
                                            "https://yummyani.me/"
                                        host == "aniliberty.top" || host.endsWith(".aniliberty.top") ||
                                            host == "libria.fun" || host.endsWith(".libria.fun") ||
                                            host == "anilibria.tv" || host.endsWith(".anilibria.tv") ->
                                            "https://aniliberty.top/"
                                        host == "shikimori.io" || host.endsWith(".shikimori.io") ||
                                            host == "shikimori.one" || host.endsWith(".shikimori.one") ||
                                            host.startsWith("shikimori.") || host.contains(".shikimori.") ->
                                            "https://shikimori.io/"
                                        host == "sameband.studio" || host.endsWith(".sameband.studio") ->
                                            "https://sameband.studio/"
                                        host == "aniboom.one" || host.endsWith(".aniboom.one") ||
                                            host.endsWith(".boom-img.com") ->
                                            "https://aniboom.one/"
                                        else -> null
                                    }
                                    if (referer != null) {
                                        builder.header("Referer", referer)
                                    }
                                }
                                NetworkHelper.imageOkHttpClient.newCall(builder.build())
                            }
                        },
                    ),
                )
            }
            .build()
    }
}
