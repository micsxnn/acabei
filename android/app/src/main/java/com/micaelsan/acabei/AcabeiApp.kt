package com.micaelsan.acabei

import android.app.Application
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.notifications.NotificationHelper

class AcabeiApp : Application() {
    lateinit var repository: AcabeiRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AcabeiRepository(this)
        NotificationHelper.createChannels(this)
    }
}
