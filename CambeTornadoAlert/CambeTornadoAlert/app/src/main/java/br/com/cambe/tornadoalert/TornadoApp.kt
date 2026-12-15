package br.com.cambe.tornadoalert

import android.app.Application

class TornadoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        if (Prefs.monitoringEnabled(this)) WatchdogWorker.schedule(this)
    }
}
