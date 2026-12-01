package dev.tberghuis.voicememos.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import dev.tberghuis.voicememos.common.logd
import dev.tberghuis.voicememos.data.AppSettings
import dev.tberghuis.voicememos.data.MobileSettings
import dev.tberghuis.voicememos.data.NotesDb
import dev.tberghuis.voicememos.data.NotesRepository
import dev.tberghuis.voicememos.deliver.DeliveryWorker
import dev.tberghuis.voicememos.deliver.TelegramClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class SettingsVm(application: Application) : AndroidViewModel(application) {

  private val settings = MobileSettings(application)
  private val repo = NotesRepository(NotesDb.getInstance(application))
  private val messageClient = Wearable.getMessageClient(application)
  private val capabilityClient = Wearable.getCapabilityClient(application)

  private val _state = MutableStateFlow(AppSettings())
  val state: StateFlow<AppSettings> = _state.asStateFlow()

  init {
    viewModelScope.launch { settings.flow.collect { _state.value = it } }
  }

  private fun mutate(transform: (AppSettings) -> AppSettings, pushToWatch: Boolean = false) {
    viewModelScope.launch {
      settings.update(transform)
      if (pushToWatch) pushConfigToWatch()
    }
  }

  // ---- recognition (pushed to the watch) ---------------------------------

  fun setPreferOnDevice(v: Boolean) = mutate({ it.copy(preferOnDevice = v) }, pushToWatch = true)
  fun setAllowFallback(v: Boolean) = mutate({ it.copy(allowFallback = v) }, pushToWatch = true)
  fun setLanguage(v: String) = mutate({ it.copy(language = v.trim()) }, pushToWatch = true)
  fun setMaxDuration(v: Int) =
    mutate({ it.copy(maxDurationSeconds = v.coerceIn(3, 30)) }, pushToWatch = true)
  fun setStopOnEndOfSpeech(v: Boolean) =
    mutate({ it.copy(stopOnEndOfSpeech = v) }, pushToWatch = true)
  fun setHapticFeedback(v: Boolean) =
    mutate({ it.copy(hapticFeedback = v) }, pushToWatch = true)

  // ---- destinations -------------------------------------------------------

  fun setTelegramEnabled(v: Boolean) = viewModelScope.launch {
    settings.update { it.copy(telegramEnabled = v) }
    if (v) {
      // Newly enabled: backfill pending Telegram rows for existing notes, then drain.
      withContext(Dispatchers.IO) {
        repo.list(null).forEach { n ->
          if (n.deliveries[NotesDb.DEST_TELEGRAM] == null) repo.ensureTelegramRowEnabled(n.id)
        }
      }
      DeliveryWorker.enqueue(getApplication())
    }
  }

  fun setTelegramToken(v: String) = mutate({ it.copy(telegramBotToken = v.trim()) })
  fun setTelegramChatId(v: String) = mutate({ it.copy(telegramChatId = v.trim()) })
  fun setTelegramThreadId(v: String) = mutate({ it.copy(telegramThreadId = v.trim()) })
  fun setTelegramMarkdown(v: Boolean) = mutate({ it.copy(telegramUseMarkdown = v) })
  fun setTelegramMentionBot(v: String) =
    mutate({ it.copy(telegramMentionBot = v.trim().removePrefix("@")) })

  fun setSamsungEnabled(v: Boolean) = mutate({ it.copy(samsungEnabled = v) })

  // ---- actions ------------------------------------------------------------

  fun testTelegram(onResult: (String) -> Unit) {
    viewModelScope.launch {
      val s = settings.current()
      if (s.telegramBotToken.isBlank()) {
        onResult("Enter a bot token first")
        return@launch
      }
      val res = TelegramClient.test(s.telegramBotToken, s.telegramChatId)
      onResult(
        when (res) {
          is TelegramClient.TgResult.Ok -> "Telegram OK — bot and chat reachable"
          is TelegramClient.TgResult.Error -> "Telegram failed: ${res.message}"
        }
      )
    }
  }

  fun retryAllFailed() {
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        repo.list(null).forEach { n ->
          n.deliveries[NotesDb.DEST_TELEGRAM]
            ?.takeIf { it.status == NotesDb.STATUS_FAILED }
            ?.let { repo.setDeliveryStatus(n.id, NotesDb.DEST_TELEGRAM, NotesDb.STATUS_PENDING) }
        }
      }
      DeliveryWorker.enqueue(getApplication())
    }
  }

  /** Privacy: remove every locally stored note + delivery record on the phone. */
  fun deleteAllLocalData() {
    viewModelScope.launch {
      withContext(Dispatchers.IO) { repo.deleteAll() }
    }
  }

  /** Privacy: also wipe the watch outbox. */
  fun clearWatchQueue(onResult: (String) -> Unit) {
    viewModelScope.launch { sendToWatch("/clear-notes", ByteArray(0), onResult) }
  }

  private suspend fun pushConfigToWatch() {
    sendToWatch("/config", settings.configJson(settings.current()).toByteArray(Charsets.UTF_8)
    ) { msg -> logd("config push: $msg") }
  }

  private suspend fun sendToWatch(path: String, payload: ByteArray, onResult: (String) -> Unit) {
    try {
      val nodes = capabilityClient
        .getCapability("quicknotes", CapabilityClient.FILTER_REACHABLE)
        .await().nodes
      if (nodes.isEmpty()) {
        onResult("No watch connected")
        return
      }
      nodes.forEach { node ->
        messageClient.sendMessage(node.id, path, payload).await()
      }
      onResult("Sent to ${nodes.size} watch(es)")
    } catch (t: Throwable) {
      logd("sendToWatch $path failed: $t")
      onResult("Watch unreachable (${t.javaClass.simpleName})")
    }
  }
}
