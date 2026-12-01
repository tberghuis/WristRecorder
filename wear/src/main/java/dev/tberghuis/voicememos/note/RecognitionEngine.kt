package dev.tberghuis.voicememos.note

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.tberghuis.voicememos.common.logd
import java.util.Locale

/**
 * SpeechRecognizer session manager for the watch (Prompt.md phase 1).
 *
 * - Uses the native SpeechRecognizer API directly — no MediaRecorder, no AudioRecord,
 *   no files. The recognizer itself is transient; buffered audio (if any) is internal
 *   to the recognition service and never persisted by this app.
 * - On-device first (`createOnDeviceSpeechRecognizer`), system service as an explicit,
 *   *reported* fallback (`createSpeechRecognizer`).
 * - Independent hard timeout (never relies solely on provider end-of-speech).
 * - One session at a time; every session's recognizer is destroyed cleanly.
 * - Must be created and used on a thread with a Looper (main thread).
 */
class RecognitionEngine(private val context: Context) {

  sealed interface Outcome {
    data class Success(val text: String, val mode: RecognitionMode, val language: String) : Outcome
    data class Failure(val reason: String) : Outcome
  }

  interface Events {
    /** Called once per session with the mode actually used (after any reported fallback switch). */
    fun onModeSelected(mode: RecognitionMode, notice: String?)

    fun onSpeechStarted()
    fun onSpeechEnded()
    fun onPartial(text: String)
    fun onFinished(outcome: Outcome)
  }

  private val mainHandler = Handler(Looper.getMainLooper())

  private var recognizer: SpeechRecognizer? = null
  private var sessionToken = 0
  private var modeInUse: RecognitionMode? = null
  private var lastPartial: String? = null
  private var events: Events? = null
  private var timeoutRunnable: Runnable? = null
  private var graceRunnable: Runnable? = null
  private var finished = true

  val isSessionActive: Boolean get() = !finished

  /** Start one recognition session. Ignored if a session is already active. */
  fun start(config: RecognitionConfig, events: Events) {
    if (isSessionActive) {
      logd("RecognitionEngine.start ignored: session already active")
      return
    }
    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
      != PackageManager.PERMISSION_GRANTED
    ) {
      events.onFinished(Outcome.Failure("Microphone permission denied"))
      return
    }

    this.events = events
    lastPartial = null
    finished = false

    val languageTag = config.language.ifBlank { Locale.getDefault().toLanguageTag() }

    // ---- mode selection -------------------------------------------------
    val mode: RecognitionMode
    var notice: String? = null
    val onDeviceOk = onDeviceAvailable()
    val systemOk = SpeechRecognizer.isRecognitionAvailable(context)

    mode = when {
      config.preferOnDevice && onDeviceOk -> RecognitionMode.ON_DEVICE
      !onDeviceOk && config.preferOnDevice -> {
        if (!systemOk) {
          finish(Outcome.Failure("No speech recognition service available"))
          return
        }
        if (!config.allowFallback) {
          finish(Outcome.Failure("On-device recognition is unavailable on this watch and built-in recognition is turned off in settings"))
          return
        }
        // Not a failure state: this watch's own voice service is the normal path.
        // The "Built-in" chip communicates it; no warning text needed.
        RecognitionMode.SYSTEM_FALLBACK
      }
      systemOk -> RecognitionMode.SYSTEM_FALLBACK // preferOnDevice=false
      else -> {
        finish(Outcome.Failure("No speech recognition service available"))
        return
      }
    }

    val created = try {
      when (mode) {
        RecognitionMode.ON_DEVICE -> createOnDevice()
        RecognitionMode.SYSTEM_FALLBACK -> SpeechRecognizer.createSpeechRecognizer(context)
      }
    } catch (t: Throwable) {
      logd("create recognizer threw ${mode.name}: $t")
      if (mode == RecognitionMode.ON_DEVICE && config.allowFallback && systemOk) {
        // Explicit, reported switch: on-device init failed -> built-in voice service.
        notice = "On-device recognizer could not start — using built-in voice recognition"
        try {
          SpeechRecognizer.createSpeechRecognizer(context)
        } catch (t2: Throwable) {
          finish(Outcome.Failure("Recognition service could not start (${t2.message})"))
          return
        }
      } else {
        finish(Outcome.Failure("Recognition service could not start (${t.message})"))
        return
      }
    }
    if (created == null) {
      finish(Outcome.Failure("Recognition service returned a null recognizer"))
      return
    }

    recognizer = created
    modeInUse = mode
    val token = ++sessionToken

    created.setRecognitionListener(object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) {
        if (stale(token)) return
        events.onModeSelected(mode, notice)
      }

      override fun onBeginningOfSpeech() {
        if (stale(token)) return
        events.onSpeechStarted()
      }

      override fun onRmsChanged(rmsdB: Float) = Unit

      override fun onBufferReceived(buffer: ByteArray?) {
        // Transient only; we never write it anywhere. Presence of this callback is fine —
        // SpeechRecognizer may hand short buffers to the app; nothing is retained here.
      }

      override fun onEndOfSpeech() {
        if (stale(token)) return
        events.onSpeechEnded()
        if (config.stopOnEndOfSpeech) {
          // Give the provider a short grace to deliver final results after end-of-speech.
          scheduleGrace(token, GRACE_AFTER_END_MS, "Timed out waiting for final result")
        }
      }

      override fun onError(error: Int) {
        if (stale(token)) return
        logd("recognition error $error mode=$mode")
        val reason = when (error) {
          SpeechRecognizer.ERROR_NO_MATCH,
          SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            if (lastPartial.isNullOrBlank()) "No speech detected"
            else null // partial exists: finalize with it below

          SpeechRecognizer.ERROR_SERVER,
          SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
          SpeechRecognizer.ERROR_NETWORK,
          SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Network unavailable (system recognition needs it)"

          SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied"
          SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognition service busy"
          SpeechRecognizer.ERROR_AUDIO -> "Microphone error"
          SpeechRecognizer.ERROR_CLIENT -> "Recognition client error"
          SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Language not supported by service"
          SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Language data not installed on watch"
          SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Recognition rate limited"
          else -> "Recognition error $error"
        }
        if (reason != null) {
          finish(Outcome.Failure(reason))
        } else {
          finishWithPartialOrFailure(languageTag, "No clear result in time")
        }
      }

      override fun onResults(results: Bundle?) {
        if (stale(token)) return
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        val text = list?.firstOrNull { it.isNotBlank() }
        if (text.isNullOrBlank()) {
          finishWithPartialOrFailure(languageTag, "Empty recognition result")
        } else {
          finish(Outcome.Success(text.trim(), mode, languageTag))
        }
      }

      override fun onPartialResults(partialResults: Bundle?) {
        if (stale(token)) return
        val text = partialResults
          ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (!text.isNullOrBlank()) {
          lastPartial = text
          events.onPartial(text)
        }
      }

      override fun onEvent(eventType: Int, params: Bundle?) = Unit
    })

    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
      if (Build.VERSION.SDK_INT >= 31 && mode == RecognitionMode.ON_DEVICE) {
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
      }
    }
    try {
      created.startListening(intent)
    } catch (t: Throwable) {
      finish(Outcome.Failure("Could not start listening (${t.message})"))
      return
    }

    // Independent hard timeout — never depends on the provider alone.
    timeoutRunnable = Runnable {
      if (stale(token)) return@Runnable
      logd("hard timeout reached, stopping listening")
      try {
        created.stopListening()
      } catch (t: Throwable) {
        finishWithPartialOrFailure(languageTag, "Timed out after ${config.maxDurationSeconds}s")
        return@Runnable
      }
      scheduleGrace(token, GRACE_AFTER_STOP_MS, "Timed out after ${config.maxDurationSeconds}s")
    }.also {
      mainHandler.postDelayed(it, config.maxDurationSeconds * 1000L)
    }
  }

  /** Abort the current session without reporting a result (e.g. activity stopped). */
  fun cancel() {
    sessionToken++ // invalidate callbacks
    teardown()
  }

  private fun stale(token: Int) = token != sessionToken || finished

  private fun scheduleGrace(token: Int, ms: Long, timeoutReason: String) {
    graceRunnable?.let { mainHandler.removeCallbacks(it) }
    graceRunnable = Runnable {
      if (stale(token)) return@Runnable
      val tag = modeInUse?.name ?: "?"
      logd("grace expired for $tag")
      finishWithPartialOrFailure(Locale.getDefault().toLanguageTag(), timeoutReason)
    }.also { mainHandler.postDelayed(it, ms) }
  }

  private fun finishWithPartialOrFailure(languageTag: String, failureReason: String) {
    val text = lastPartial?.trim()
    val mode = modeInUse ?: RecognitionMode.SYSTEM_FALLBACK
    if (!text.isNullOrBlank()) {
      finish(Outcome.Success(text, mode, languageTag))
    } else {
      finish(Outcome.Failure(failureReason))
    }
  }

  private fun finish(outcome: Outcome) {
    if (finished) return
    finished = true
    val e = events
    teardown()
    e?.onFinished(outcome)
  }

  private fun teardown() {
    timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    graceRunnable?.let { mainHandler.removeCallbacks(it) }
    timeoutRunnable = null
    graceRunnable = null
    recognizer?.let {
      try {
        it.cancel()
      } catch (t: Throwable) {
        logd("cancel threw $t")
      }
      try {
        it.destroy()
      } catch (t: Throwable) {
        logd("destroy threw $t")
      }
    }
    recognizer = null
    lastPartial = null
  }

  /** Destroy everything; call from Activity onDestroy. */
  fun shutdown() {
    cancel()
    events = null
  }

  private fun onDeviceAvailable(): Boolean = try {
    Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
  } catch (t: Throwable) {
    false
  }

  private fun createOnDevice(): SpeechRecognizer =
    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)

  companion object {
    /** How long to wait for final results after the provider signals end-of-speech. */
    private const val GRACE_AFTER_END_MS = 3000L

    /** How long to wait for final results after we stopListening at the hard timeout. */
    private const val GRACE_AFTER_STOP_MS = 2500L
  }
}
