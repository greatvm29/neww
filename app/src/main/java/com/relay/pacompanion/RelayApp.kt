package com.relay.pacompanion

import android.app.Application

class RelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PickStore.init(this)
        Enricher.init(this)
        SavedStore.init(this)
        Downloader.init(this)
        TasteStore.init(this)
        Recommendations.init(this)
    }
}
