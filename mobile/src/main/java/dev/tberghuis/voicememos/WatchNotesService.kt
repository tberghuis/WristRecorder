package dev.tberghuis.voicememos

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import dev.tberghuis.voicememos.common.logd
import dev.tberghuis.voicememos.data.MobileSettings
import dev.tberghuis.voicememos.data.NotesDb
import dev.tberghuis.voicememos.data.NotesRepository
import dev.tberghuis.voicememos.deliver.DeliveryWorker
import dev.tberghuis.voicememos.note.Note
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Receives text-only notes from the watch (path /note). Audio is never accepted: this app
 * registers no ChannelClient listener and handles exactly one data-layer message.
 *
 * Flow: parse → dedupe on note id → insert into Room-equivalent local DB (source of truth)
 * → ack the watch immediately (even for duplicates, so its outbox drains) → enqueue delivery.
 */
class WatchNotesService : WearableListenerService() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val messageClient by lazy { Wearable.getMessageClient(application) }

  override fun onDestroy() {
    scope.cancel()
    super.onDestroy()
  }

  override fun onMessageReceived(messageEvent: MessageEvent) {
    super.onMessageReceived(messageEvent)
    when (messageEvent.path) {
      "/note" -> {
        val json = runCatching {
          messageEvent.data.toString(Charsets.UTF_8)
        }.getOrNull() ?: return
        val note = Note.fromJson(json)
        if (note == null) {
          logd("WatchNotesService: malformed note payload dropped")
          return
        }
        if (note.text.isBlank() || note.id.isBlank()) {
          logd("WatchNotesService: empty note ignored")
          return
        }
        scope.launch {
          val repo = NotesRepository(NotesDb.getInstance(application))
          val mobileSettings = MobileSettings(application)
          val settings = mobileSettings.current()
          val inserted = repo.insertIncoming(note, mobileSettings.enabledDestinations(settings))
          logd("note ${note.id} inserted=$inserted (dedupe)")
          // Always ack: the watch only needs to know the phone has (or already had) it.
          runCatching {
            messageClient.sendMessage(
              messageEvent.sourceNodeId, "/note-ack", note.id.toByteArray(Charsets.UTF_8)
            ).await()
          }.onFailure { logd("ack failed: ${it.javaClass.simpleName}") }

          if (inserted && settings.telegramEnabled) {
            DeliveryWorker.enqueue(application)
          }
        }
      }
    }
  }
}
