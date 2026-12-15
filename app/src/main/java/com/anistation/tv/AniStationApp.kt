package com.anistation.tv

import android.app.Application
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.remote.AniLibriaProvider
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry

class AniStationApp : Application() {

    lateinit var repository: AnimeRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val settingsStore = SettingsStore(this)
        val database = AppDatabase.build(this)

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
        )
    }
}
