package com.personal.timestation

import android.app.Application
import com.personal.timestation.di.AppContainer

class TimestationApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
