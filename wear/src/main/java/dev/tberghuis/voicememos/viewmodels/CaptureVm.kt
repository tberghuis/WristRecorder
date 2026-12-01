package dev.tberghuis.voicememos.viewmodels

import android.app.Application
import android.os.Build
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.tberghuis.voicememos.common.logd
import dev.tberghuis.voicememos.note.Note
import dev.tberghuis.voicememos.note.NoteStore
import dev.tberghuis.voicememos.note.RecognitionConfig
import dev.tberghuis.voicememos.note.RecognitionEngine
import dev.tberghuis.voicememos.note.RecognitionMode
import dev.tberghuis.voicememos.note.WearSettings
import dev.tberghuis.voicememos.service.NoteDeliveryWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drives the single-purpose capture screen: start immediately, show listening state,
 * hand finished text to the outbox + transport, then loop back to listening (Pebble-like
 * "hold the app open, keep dictating" behavior).
 */
class CaptureVm(application: Application) : AndroidViewModel(application),
  RecognitionEngine.Events {

  sealed interface Ui {
    data object WaitingPermission : Ui
    data object Idle : Ui
    data object Listening : Ui
    data object Finishing : Ui            // speech ended / timeout, waiting for final result
    data class Done(val text: String, val queued: Boolean) : Ui
    data class Failed(val reason: String) : Ui
  }

  var ui by mutableStateOf<Ui>(Ui.Idle)
    private set
  var mode by mutableStateOf<RecognitionMode?>(null)
    private set
  var modeNotice by mutableStateOf<String?>(null)
    private set
  var partialText by mutableStateOf("")
    private set
  var elapsedMs by mutableLongStateOf(0L)
    private set
  var pendingCount by mutableStateOf(0)
    private set

  /** Auto-start only on a fresh launch (double-press / launcher / deep link). */
  private var hasStartedOnce = false

  /** Set when the screen should close (exit button or idle timeout). UI observes this. */
  var shouldFinish by mutableStateOf(false)
    private set

  private var idleExitJob: Job? = null

  /** A launch intent (including re-launch of a still-open app) means: start listening now. */
  fun freshLaunch(hasPermission: Boolean) {
    hasStartedOnce = false
    shouldFinish = false
    if (hasPermission && !engine.isSessionActive) startSession()
  }

  private val settings = WearSettings(application)
  private val store = NoteStore.getInstance(application)
  private val engine = RecognitionEngine(application)

  private var config = RecognitionConfig()
  private var ticker: Job? = null
  private var sessionStart = 0L

  init {
    viewModelScope.launch {
      settings.configFlow.collect { config = it }
    }
    refreshPending()
  }

  fun refreshPending() {
    pendingCount = store.pendingCount()
  }

  fun notePermissionDenied() {
    ui = Ui.WaitingPermission
  }

  fun maxDurationSeconds(): Int = config.maxDurationSeconds

  /** Called by the UI when microphone permission is confirmed. */
  fun startSession() {
    if (engine.isSessionActive) return
    hasStartedOnce = true
    shouldFinish = false
    idleExitJob?.cancel()
    partialText = ""
    modeNotice = null
    elapsedMs = 0
    sessionStart = System.currentTimeMillis()
    ui = Ui.Listening
    startTicker()
    haptic(HAPTIC_TICK)
    engine.start(config, this)
  }

  /** ON_START behavior: listen immediately on launch, but never auto-restart after a note. */
  fun onForeground(hasPermission: Boolean) {
    if (!hasPermission) return
    if (!hasStartedOnce) startSession()
  }

  fun stopAll() {
    engine.cancel()
    ticker?.cancel()
    ticker = null
    // Preserve Done/Failed content on screen-off; only an interrupted session resets to Idle.
    if (ui == Ui.Listening || ui == Ui.Finishing) ui = Ui.Idle
  }

  override fun onModeSelected(mode: RecognitionMode, notice: String?) {
    this.mode = mode
    this.modeNotice = notice
  }

  override fun onSpeechStarted() {
    // still listening; could visualize RMS later
  }

  override fun onSpeechEnded() {
    if (ui == Ui.Listening) ui = Ui.Finishing
  }

  override fun onPartial(text: String) {
    partialText = text
  }

  override fun onFinished(outcome: RecognitionEngine.Outcome) {
    stopTicker()
    refreshPending()
    when (outcome) {
      is RecognitionEngine.Outcome.Success -> {
        val note = Note(
          id = Note.newId(),
          text = outcome.text,
          capturedAtIso = Note.isoNow(),
          mode = outcome.mode,
          language = outcome.language,
        )
        store.add(note)
        NoteDeliveryWorker.enqueue(getApplication(), initialDelayMs = 0)
        ui = Ui.Done(text = outcome.text, queued = true)
        haptic(HAPTIC_SUCCESS)
        // No auto-restart: next session = tap; clean exit = tap Exit or 20 s idle.
        scheduleIdleExit()
      }

      is RecognitionEngine.Outcome.Failure -> {
        ui = Ui.Failed(outcome.reason)
        haptic(HAPTIC_FAIL)
        scheduleIdleExit()
      }
    }
  }

  /** Clean exit requested by the user (Exit button). */
  fun exit() {
    stopAll()
    shouldFinish = true
  }

  private fun scheduleIdleExit() {
    idleExitJob?.cancel()
    idleExitJob = viewModelScope.launch {
      delay(IDLE_EXIT_MS)
      // Only if the user hasn't started another session meanwhile.
      if (ui is Ui.Done || ui is Ui.Failed) shouldFinish = true
    }
  }

  private fun startTicker() {
    ticker?.cancel()
    ticker = viewModelScope.launch {
      while (isActive) {
        elapsedMs = System.currentTimeMillis() - sessionStart
        delay(200)
      }
    }
  }

  private fun stopTicker() {
    ticker?.cancel()
    ticker = null
  }

  /** Subtle haptics: start tick, success double, failure buzz (Prompt.md phase 11). */
  private fun haptic(kind: Int) {
    if (!config.hapticFeedback) return
    try {
      val vibrator = if (Build.VERSION.SDK_INT >= 31) {
        (getApplication<Application>()
          .getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
          ?.defaultVibrator
      } else {
        @Suppress("DEPRECATION")
        getApplication<Application>().getSystemService(android.content.Context.VIBRATOR_SERVICE)
          as? android.os.Vibrator
      } ?: return
      val effect = when (kind) {
        HAPTIC_SUCCESS -> VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE)
        HAPTIC_FAIL -> VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE)
        else -> VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)
      }
      vibrator.vibrate(effect)
    } catch (t: Throwable) {
      logd("haptic failed: $t")
    }
  }

  override fun onCleared() {
    engine.shutdown()
    super.onCleared()
  }

  companion object {
    private const val HAPTIC_TICK = 0
    private const val HAPTIC_SUCCESS = 1
    private const val HAPTIC_FAIL = 2

    /** Exit the app this long after a finished/failed note if the user does nothing. */
    const val IDLE_EXIT_MS = 20_000L
  }
}
