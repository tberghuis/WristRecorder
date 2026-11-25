package dev.tberghuis.voicememos.note

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Watch-side recognition settings (Phase 5 of Prompt.md).
 * Defaults match the required behavior: prefer on-device, allow fallback, 15s max,
 * stop on speech completion, haptic feedback on.
 *
 * The phone companion can push updates via the `/config` data-layer message
 * (see service/SyncService.kt); values are persisted here.
 */
private val Context.quickNotesDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "quicknotes_settings")

data class RecognitionConfig(
  val maxDurationSeconds: Int = DEFAULT_MAX_DURATION_SECONDS,
  val preferOnDevice: Boolean = true,
  val allowFallback: Boolean = true,
  val stopOnEndOfSpeech: Boolean = true,
  val language: String = "", // empty = device default locale
  val hapticFeedback: Boolean = true,
) {
  companion object {
    const val DEFAULT_MAX_DURATION_SECONDS = 15
  }
}

class WearSettings(private val context: Context) {

  private val KEY_MAX_DURATION = intPreferencesKey("max_duration_seconds")
  private val KEY_PREFER_ON_DEVICE = booleanPreferencesKey("prefer_on_device")
  private val KEY_ALLOW_FALLBACK = booleanPreferencesKey("allow_fallback")
  private val KEY_STOP_ON_END_OF_SPEECH = booleanPreferencesKey("stop_on_end_of_speech")
  private val KEY_LANGUAGE = stringPreferencesKey("language")
  private val KEY_HAPTIC = booleanPreferencesKey("haptic_feedback")

  val configFlow: Flow<RecognitionConfig> = context.quickNotesDataStore.data.map { p ->
    RecognitionConfig(
      maxDurationSeconds = p[KEY_MAX_DURATION] ?: RecognitionConfig.DEFAULT_MAX_DURATION_SECONDS,
      preferOnDevice = p[KEY_PREFER_ON_DEVICE] ?: true,
      allowFallback = p[KEY_ALLOW_FALLBACK] ?: true,
      stopOnEndOfSpeech = p[KEY_STOP_ON_END_OF_SPEECH] ?: true,
      language = p[KEY_LANGUAGE] ?: "",
      hapticFeedback = p[KEY_HAPTIC] ?: true,
    )
  }

  suspend fun current(): RecognitionConfig = configFlow.first()

  suspend fun update(config: RecognitionConfig) {
    context.quickNotesDataStore.updateData { p ->
      p.toMutablePreferences().apply {
        this[KEY_MAX_DURATION] = config.maxDurationSeconds
        this[KEY_PREFER_ON_DEVICE] = config.preferOnDevice
        this[KEY_ALLOW_FALLBACK] = config.allowFallback
        this[KEY_STOP_ON_END_OF_SPEECH] = config.stopOnEndOfSpeech
        this[KEY_LANGUAGE] = config.language
        this[KEY_HAPTIC] = config.hapticFeedback
      }
    }
  }
}
