package com.domex.bike

import android.app.Application
import com.domex.bike.di.AppContainer

class DomexBikeApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
