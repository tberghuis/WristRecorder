package dev.tberghuis.voicememos.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.quickNotesSettingsStore: DataStore<Preferences> by
  preferencesDataStore(name = "quicknotes")

/**
 * Phone-side configuration (Prompt.md phase 5): destinations + recognition preferences.
 *
 * Privacy notes:
 *  - The Telegram bot token lives only in this app's private DataStore. It is never written
 *    to source, never included in logs, and only sent to api.telegram.org.
 *  - Recognition settings are pushed to the watch over the `/config` data-layer message so
 *    the watch honors "prefer on-device / allow fallback".
 */
data class AppSettings(
  // Destinations
  val builtinEnabled: Boolean = true,      // mandatory per Prompt.md; kept true in UI
  val telegramEnabled: Boolean = false,
  val telegramBotToken: String = "",
  val telegramChatId: String = "",
  val telegramThreadId: String = "",
  val telegramUseMarkdown: Boolean = false,
  /** Bot-to-bot mention: when set, notes are posted with a trailing `/note@<username>`
   *  so a bot with Bot-to-Bot Communication Mode enabled (BotFather) receives them.
   *  See https://core.telegram.org/api/bots/bot-to-bot */
  val telegramMentionBot: String = "",
  val samsungEnabled: Boolean = false,
  // Recognition (mirrored to watch)
  val preferOnDevice: Boolean = true,
  val allowFallback: Boolean = true,
  val language: String = "",
  val maxDurationSeconds: Int = 15,
  val stopOnEndOfSpeech: Boolean = true,
  val hapticFeedback: Boolean = true,
)

class MobileSettings(private val context: Context) {

  private val KEY_BUILTIN = booleanPreferencesKey("builtin_enabled")
  private val KEY_TG_ENABLED = booleanPreferencesKey("telegram_enabled")
  private val KEY_TG_TOKEN = stringPreferencesKey("telegram_bot_token")
  private val KEY_TG_CHAT = stringPreferencesKey("telegram_chat_id")
  private val KEY_TG_THREAD = stringPreferencesKey("telegram_thread_id")
  private val KEY_TG_MD = booleanPreferencesKey("telegram_markdown")
  private val KEY_TG_MENTION = stringPreferencesKey("telegram_mention_bot")
  private val KEY_SAMSUNG_ENABLED = booleanPreferencesKey("samsung_enabled")
  private val KEY_PREFER_ON_DEVICE = booleanPreferencesKey("prefer_on_device")
  private val KEY_ALLOW_FALLBACK = booleanPreferencesKey("allow_fallback")
  private val KEY_LANGUAGE = stringPreferencesKey("language")
  private val KEY_MAX_DURATION = intPreferencesKey("max_duration_seconds")
  private val KEY_STOP_ON_END = booleanPreferencesKey("stop_on_end_of_speech")
  private val KEY_HAPTIC = booleanPreferencesKey("haptic_feedback")

  val flow: Flow<AppSettings> = context.quickNotesSettingsStore.data.map { p ->
    AppSettings(
      builtinEnabled = p[KEY_BUILTIN] ?: true,
      telegramEnabled = p[KEY_TG_ENABLED] ?: false,
      telegramBotToken = p[KEY_TG_TOKEN] ?: "",
      telegramChatId = p[KEY_TG_CHAT] ?: "",
      telegramThreadId = p[KEY_TG_THREAD] ?: "",
      telegramUseMarkdown = p[KEY_TG_MD] ?: false,
      telegramMentionBot = p[KEY_TG_MENTION] ?: "",
      samsungEnabled = p[KEY_SAMSUNG_ENABLED] ?: false,
      preferOnDevice = p[KEY_PREFER_ON_DEVICE] ?: true,
      allowFallback = p[KEY_ALLOW_FALLBACK] ?: true,
      language = p[KEY_LANGUAGE] ?: "",
      maxDurationSeconds = p[KEY_MAX_DURATION] ?: 15,
      stopOnEndOfSpeech = p[KEY_STOP_ON_END] ?: true,
      hapticFeedback = p[KEY_HAPTIC] ?: true,
    )
  }

  suspend fun current(): AppSettings = flow.first()

  suspend fun update(transform: (AppSettings) -> AppSettings) {
    context.quickNotesSettingsStore.edit { p ->
      val next = transform(AppSettingsFromPrefs(p))
      p[KEY_BUILTIN] = next.builtinEnabled
      p[KEY_TG_ENABLED] = next.telegramEnabled
      p[KEY_TG_TOKEN] = next.telegramBotToken
      p[KEY_TG_CHAT] = next.telegramChatId
      p[KEY_TG_THREAD] = next.telegramThreadId
      p[KEY_TG_MD] = next.telegramUseMarkdown
      p[KEY_TG_MENTION] = next.telegramMentionBot
      p[KEY_SAMSUNG_ENABLED] = next.samsungEnabled
      p[KEY_PREFER_ON_DEVICE] = next.preferOnDevice
      p[KEY_ALLOW_FALLBACK] = next.allowFallback
      p[KEY_LANGUAGE] = next.language
      p[KEY_MAX_DURATION] = next.maxDurationSeconds
      p[KEY_STOP_ON_END] = next.stopOnEndOfSpeech
      p[KEY_HAPTIC] = next.hapticFeedback
    }
  }

  private fun AppSettingsFromPrefs(p: Preferences) = AppSettings(
    builtinEnabled = p[KEY_BUILTIN] ?: true,
    telegramEnabled = p[KEY_TG_ENABLED] ?: false,
    telegramBotToken = p[KEY_TG_TOKEN] ?: "",
    telegramChatId = p[KEY_TG_CHAT] ?: "",
    telegramThreadId = p[KEY_TG_THREAD] ?: "",
    telegramUseMarkdown = p[KEY_TG_MD] ?: false,
    telegramMentionBot = p[KEY_TG_MENTION] ?: "",
    samsungEnabled = p[KEY_SAMSUNG_ENABLED] ?: false,
    preferOnDevice = p[KEY_PREFER_ON_DEVICE] ?: true,
    allowFallback = p[KEY_ALLOW_FALLBACK] ?: true,
    language = p[KEY_LANGUAGE] ?: "",
    maxDurationSeconds = p[KEY_MAX_DURATION] ?: 15,
    stopOnEndOfSpeech = p[KEY_STOP_ON_END] ?: true,
    hapticFeedback = p[KEY_HAPTIC] ?: true,
  )

  /** Recognition-relevant subset serialized for the watch `/config` message. */
  fun configJson(s: AppSettings): String = JSONObject().apply {
    put("preferOnDevice", s.preferOnDevice)
    put("allowFallback", s.allowFallback)
    put("language", s.language)
    put("maxDurationSeconds", s.maxDurationSeconds)
    put("stopOnEndOfSpeech", s.stopOnEndOfSpeech)
    put("hapticFeedback", s.hapticFeedback)
  }.toString()

  fun enabledDestinations(s: AppSettings): Set<String> = buildSet {
    if (s.builtinEnabled) add(NotesDb.DEST_BUILTIN)
    if (s.telegramEnabled) add(NotesDb.DEST_TELEGRAM)
    if (s.samsungEnabled) add(NotesDb.DEST_SAMSUNG)
  }
}
