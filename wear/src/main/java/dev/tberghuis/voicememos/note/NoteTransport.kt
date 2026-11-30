package dev.tberghuis.voicememos.note

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import dev.tberghuis.voicememos.common.logd
import kotlinx.coroutines.tasks.await

/**
 * Text-only transfer to the phone over the existing Wear OS Data Layer MessageClient.
 * Payload paths (Prompt.md phase 2): ONLY id, text, capture timestamp, mode, language.
 * No channels, no zips, no audio — the ChannelClient audio pipeline from upstream is gone.
 */
object NoteTransport {

  const val CAPABILITY = "quicknotes"
  const val PATH_NOTE = "/note"
  const val PATH_NOTE_ACK = "/note-ack"

  /**
   * Nodes to send /note to. Capability lookup first; if the capability cache has not
   * synced yet (observed in the field: notes stuck in outbox), fall back to any
   * connected node — sending text to a node without the companion is harmless, the
   * message is dropped and the note stays queued until an ack arrives.
   */
  suspend fun reachablePhoneNodeIds(context: Context): List<String> {
    try {
      val viaCapability = Wearable.getCapabilityClient(context)
        .getCapability(CAPABILITY, CapabilityClient.FILTER_REACHABLE)
        .await()
        .nodes
        .map { it.id }
      if (viaCapability.isNotEmpty()) return viaCapability
      logd("capability '$CAPABILITY' empty — trying node fallback")
    } catch (t: Throwable) {
      logd("getCapability failed: $t — trying node fallback")
    }
    return try {
      val localId = Wearable.getNodeClient(context).localNode.await().id
      Wearable.getNodeClient(context).connectedNodes.await()
        .map { it.id }
        .filter { it != localId } // on the watch this excludes the watch itself
    } catch (t: Throwable) {
      logd("node fallback failed: $t")
      emptyList()
    }
  }

  /** Sends one note's JSON payload to the phone node. True = message accepted by Data Layer
   *  (delivery confirmation comes later via /note-ack). */
  suspend fun sendNote(context: Context, nodeId: String, note: Note): Boolean = try {
    Wearable.getMessageClient(context)
      .sendMessage(nodeId, PATH_NOTE, note.toJson().toByteArray(Charsets.UTF_8))
      .await()
    true
  } catch (t: Throwable) {
    logd("sendNote failed: $t")
    false
  }
}
