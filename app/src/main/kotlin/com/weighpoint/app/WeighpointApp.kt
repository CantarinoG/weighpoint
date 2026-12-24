package com.weighpoint.app

import android.app.Application
import android.content.Context

open class WeighpointApp : Application() {
    val container by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.start()
    }
}

val Context.container get() = (applicationContext as WeighpointApp).container
