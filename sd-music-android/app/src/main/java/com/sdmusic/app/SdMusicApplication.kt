package com.sdmusic.app

import android.app.Application
import com.sdmusic.app.data.auth.SupabaseAuthClient
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController

class SdMusicApplication : Application() {

    lateinit var authClient: SupabaseAuthClient
        private set

    lateinit var preferencesRepository: MusicPreferencesRepository
        private set

    lateinit var musicRepository: MusicRepository
        private set

    lateinit var playerController: MusicPlayerController
        private set

    override fun onCreate() {
        super.onCreate()
        authClient = SupabaseAuthClient(this)
        preferencesRepository = MusicPreferencesRepository(this)
        musicRepository = MusicRepository(MusicApiClient())
        playerController = MusicPlayerController(this, musicRepository)
    }
}
