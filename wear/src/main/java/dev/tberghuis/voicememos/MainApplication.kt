package dev.tberghuis.voicememos

import android.app.Application
import androidx.work.Configuration
import dev.tberghuis.voicememos.service.NoteDeliveryWorker

class MainApplication : Application(), Configuration.Provider {
  override val workManagerConfiguration: Configuration
    get() = Configuration.Builder()
      .setMinimumLoggingLevel(android.util.Log.INFO)
      .build()

  override fun onCreate() {
    super.onCreate()
    // Flush anything left queued from previous sessions at boot/app start.
    // (Data layer onPeerConnected also triggers retries while the app process is alive.)
    NoteDeliveryWorker.enqueue(this, initialDelayMs = 5000)
  }
}
