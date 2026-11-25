package dev.tberghuis.voicememos.service

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.WearableListenerService
import dev.tberghuis.voicememos.common.logd
import dev.tberghuis.voicememos.note.NoteStore
import dev.tberghuis.voicememos.note.WearSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Phone -> watch messages (text-only Quick Notes protocol):
 *  /note-ack   payload = note id  -> remove from outbox, stop retries
 *  /config     payload = recognition config JSON -> persist watch-side settings
 *  /clear-notes                    -> wipe watch outbox (phone-side "delete local data")
 */
class SyncService : WearableListenerService() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  override fun onDestroy() {
    scope.cancel()
    super.onDestroy()
  }

  override fun onMessageReceived(messageEvent: MessageEvent) {
    super.onMessageReceived(messageEvent)
    logd("SyncService onMessageReceived ${messageEvent.path}")
    when (messageEvent.path) {
      "/note-ack" -> {
        val id = messageEvent.data.toString(Charsets.UTF_8).trim()
        if (id.isNotEmpty()) {
          NoteStore.getInstance(applicationContext).markDelivered(id)
        }
      }

      "/config" -> {
        val json = runCatching { JSONObject(messageEvent.data.toString(Charsets.UTF_8)) }
          .getOrNull() ?: return
        val settings = WearSettings(applicationContext)
        scope.launch {
          val current = settings.current()
          settings.update(
            current.copy(
              maxDurationSeconds = json
                .optInt("maxDurationSeconds", current.maxDurationSeconds)
                .coerceIn(3, 30),
              preferOnDevice = json.optBoolean("preferOnDevice", current.preferOnDevice),
              allowFallback = json.optBoolean("allowFallback", current.allowFallback),
              stopOnEndOfSpeech = json.optBoolean("stopOnEndOfSpeech", current.stopOnEndOfSpeech),
              language = json.optString("language", current.language),
              hapticFeedback = json.optBoolean("hapticFeedback", current.hapticFeedback),
            )
          )
        }
      }

      "/clear-notes" -> {
        NoteStore.getInstance(applicationContext).clear()
      }
    }
  }

  override fun onPeerConnected(peer: Node) {
    super.onPeerConnected(peer)
    logd("SyncService onPeerConnected ${peer.id}")
    // Phone came back: flush anything queued.
    NoteDeliveryWorker.enqueue(applicationContext, initialDelayMs = 1000)
  }
}
