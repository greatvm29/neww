package com.relay.pacompanion

import android.app.Application

class RelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PickStore.init(this)
    }
}
