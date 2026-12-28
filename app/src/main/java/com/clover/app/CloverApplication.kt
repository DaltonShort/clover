package com.clover.app

import android.app.Application
import com.clover.app.data.CloverRepository
import com.clover.app.data.sync.CloverSyncWorker
import com.clover.app.notifications.NotificationHelper

class CloverApplication : Application() {
    lateinit var repository: CloverRepository
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        repository = CloverRepository(this)
        CloverSyncWorker.schedulePeriodic(this)
    }
}
