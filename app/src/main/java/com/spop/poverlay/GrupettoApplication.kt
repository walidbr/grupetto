package com.spop.poverlay

import android.app.Application
import com.spop.poverlay.profile.ProfileRepository
import com.spop.poverlay.strava.StravaService
import com.spop.poverlay.util.IsRunningOnPeloton
import timber.log.Timber
import timber.log.Timber.*

class GrupettoApplication : Application() {
    lateinit var profileRepository: ProfileRepository
        private set
    lateinit var stravaService: StravaService
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG || IsRunningOnPeloton) {
            Timber.plant(DebugTree())
        }
        profileRepository = ProfileRepository(this)
        stravaService = StravaService(profileRepository)
    }
}
