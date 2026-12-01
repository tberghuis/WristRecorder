package dev.tberghuis.voicememos.deliver

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.tberghuis.voicememos.data.MobileSettings
import dev.tberghuis.voicememos.data.NotesDb
import dev.tberghuis.voicememos.data.NotesRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Fans finished notes out to the enabled destinations and records per-destination delivery
 * status (Prompt.md phase 3/4). Built-in notes are already done at insert time; Telegram runs
 * here so it can retry with backoff when the phone is offline. Samsung Notes rows stay in
 * "awaiting manual share" until the user taps Share on the note.
 */
class DeliveryWorker(context: Context, params: WorkerParameters) :
  CoroutineWorker(context, params) {

  override suspend fun doWork(): Result {
    val repo = NotesRepository(NotesDb.getInstance(applicationContext))
    val settings = MobileSettings(applicationContext).current()

    if (!settings.telegramEnabled || settings.telegramBotToken.isBlank()
      || settings.telegramChatId.isBlank()
    ) {
      return Result.success()
    }

    val awaiting = repo.notesAwaitingDelivery(NotesDb.DEST_TELEGRAM)
    if (awaiting.isEmpty()) return Result.success()

    var anyFailed = false
    for ((note, _) in awaiting) {
      val msg = formatNote(note.text, note.capturedAtMillis, settings.telegramMentionBot)
      val res = TelegramClient.sendMessage(
        botToken = settings.telegramBotToken,
        chatId = settings.telegramChatId,
        threadId = settings.telegramThreadId,
        useMarkdown = settings.telegramUseMarkdown,
        text = msg,
      )
      when (res) {
        is TelegramClient.TgResult.Ok ->
          repo.setDeliveryStatus(note.id, NotesDb.DEST_TELEGRAM, NotesDb.STATUS_SUCCESS)

        is TelegramClient.TgResult.Error -> {
          // Auth/config errors will not fix themselves with retries; mark failed so the UI
          // can surface the reason and offer a manual retry.
          val permanent = res.message.contains("http 40") ||
            res.message.contains("Unauthorized") ||
            res.message.contains("not found") ||
            res.message.contains("not enough right")
          repo.setDeliveryStatus(
            note.id, NotesDb.DEST_TELEGRAM, NotesDb.STATUS_FAILED, res.message
          )
          if (!permanent) anyFailed = true
        }
      }
    }
    return if (anyFailed) Result.retry() else Result.success()
  }

  private val stampFmt = SimpleDateFormat("MMMM d, yyyy — h:mm a", Locale.getDefault())

  /** Example message from Prompt.md phase 4B; optional trailing bot-to-bot command
   *  mention so another bot (e.g. OpenClaw) receives the message — Telegram matches on
   *  the message *containing* `/command@TargetBot`, so appending preserves note format. */
  private fun formatNote(text: String, capturedAtMillis: Long, mentionBot: String): String {
    val body = "Quick Note\n${stampFmt.format(Date(capturedAtMillis))}\n\n$text"
    val mention = mentionBot.trim().removePrefix("@")
    return if (mention.isBlank()) body else "$body\n\n/note@$mention"
  }

  companion object {
    private const val UNIQUE = "QN_DELIVERY"

    fun enqueue(context: Context, delayMs: Long = 0) {
      val request = OneTimeWorkRequestBuilder<DeliveryWorker>()
        .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
        .setConstraints(
          Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        )
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .addTag("qndelivery")
        .build()
      WorkManager.getInstance(context)
        .enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request)
    }
  }
}
