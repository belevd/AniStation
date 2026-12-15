package com.anistation.tv

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.remote.AniLibriaProvider
import com.anistation.tv.data.remote.DohProvider
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.tv.WatchNextManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Call

class AniStationApp : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: AnimeRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val settingsStore = SettingsStore(this)
        val database = AppDatabase.build(this)

        appScope.launch {
            runCatching {
                val dohId = settingsStore.current().dohProviderId
                NetworkHelper.configureDoh(DohProvider.fromId(dohId))
            }
        }

        // Register all anime catalog providers here.
        // Adding a new website is as simple as implementing AnimeProvider and adding it to this list.
        val yummyProvider = YummyAnimeProvider(settingsStore)
        val aniLibriaProvider = AniLibriaProvider()
        val shikimoriProvider = ShikimoriProvider(yummyProvider)
        val registry = ProviderRegistry(
            providers = listOf(
                yummyProvider,
                aniLibriaProvider,
                shikimoriProvider,
            ),
        )

        repository = AnimeRepository(
            registry = registry,
            db = database,
            settingsStore = settingsStore,
            onWatchNextUpdate = { anime, ep, pos, dur, completed ->
                WatchNextManager.updateWatchNext(this, anime, ep, pos, dur, completed)
            },
        )
    }

    /**
     * Route all Coil 3 AsyncImage loads through NetworkHelper.okHttpClient so dynamic
     * DNS-over-HTTPS (DoH) changes immediately apply to posters, backdrops, and avatars.
     */
    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { Call.Factory { request -> NetworkHelper.okHttpClient.newCall(request) } },
                    ),
                )
            }
            .build()
    }
}
