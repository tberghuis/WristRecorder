package dev.tberghuis.voicememos.service

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.tberghuis.voicememos.common.logd
import dev.tberghuis.voicememos.note.NoteStore
import dev.tberghuis.voicememos.note.NoteTransport
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * Drains the watch outbox to the phone (text only). A note leaves the outbox only after the
 * phone sends /note-ack for its id, so transient disconnections never lose notes; WorkManager
 * retries with backoff while the phone is unreachable.
 */
class NoteDeliveryWorker(context: Context, params: WorkerParameters) :
  CoroutineWorker(context, params) {

  override suspend fun doWork(): Result {
    val store = NoteStore.getInstance(applicationContext)
    var pending = store.pendingSnapshot()
    if (pending.isEmpty()) return Result.success()

    val nodeIds = NoteTransport.reachablePhoneNodeIds(applicationContext)
    if (nodeIds.isEmpty()) {
      logd("delivery: phone unreachable, ${pending.size} note(s) queued, retry later")
      return Result.retry()
    }
    val nodeId = nodeIds.first()

    var sent = 0
    for (note in pending) {
      // Re-read: an ack for a previously sent note may have arrived meanwhile.
      if (store.pendingSnapshot().none { it.id == note.id }) continue
      if (NoteTransport.sendNote(applicationContext, nodeId, note)) {
        sent++
        // Space messages slightly to avoid bursting the Data Layer.
        delay(300)
      } else {
        logd("delivery: send failed for ${note.id}, retrying later")
        return Result.retry()
      }
    }
    logd("delivery: $sent note(s) handed to Data Layer, awaiting acks")
    // If acks are slow but the phone is connected, one more pass later catches stragglers.
    pending = store.pendingSnapshot()
    return if (pending.isEmpty()) Result.success() else Result.retry()
  }

  companion object {
    private const val UNIQUE = "QUICKNOTES_DELIVERY"

    fun enqueue(context: Context, initialDelayMs: Long = 0) {
      val request = OneTimeWorkRequestBuilder<NoteDeliveryWorker>()
        .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
        .build()
      // REPLACE keeps at most one drain in flight; queued notes are in the store, not the work,
      // so replacing a waiting instance cannot lose data.
      WorkManager.getInstance(context)
        .enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request)
    }
  }
}
