package dev.zraken.quicknotes.diagnostic

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Phase 0 diagnostic for Quick Notes (Prompt.md section 4).
 *
 * Runs entirely on the watch, reports:
 *  - Android SDK / release / model / derived Wear OS version
 *  - SpeechRecognizer.isRecognitionAvailable
 *  - SpeechRecognizer.isOnDeviceRecognitionAvailable
 *  - Visible recognition service components (package + class)
 *  - Language availability (RecognitionSupport on API 33+, with graceful degradation)
 *  - Whether on-device recognizer can initialize
 *  - Live speech test for on-device and system recognizer (text or error)
 *
 * Every report line is also emitted to logcat under tag QNDIAG so results can be captured with:
 *   adb logcat -d -s QNDIAG
 */
class DiagnosticActivity : Activity() {

  private lateinit var output: TextView
  private lateinit var overlay: TextView
  private lateinit var scroll: ScrollView
  private val report = StringBuilder()
  private val mainHandler = Handler(Looper.getMainLooper())

  private var activeRecognizer: SpeechRecognizer? = null
  private var timeoutRunnable: Runnable? = null
  private var gotResult = false
  private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    output = TextView(this).apply {
      setTypeface(android.graphics.Typeface.MONOSPACE)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
      setTextColor(Color.WHITE)
      setPadding(dp(10), dp(6), dp(10), dp(6))
    }

    val buttons = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER
    }
    val buttonParams = {
      LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }
    buttons.addView(Button(this).apply {
      text = "static"
      setOnClickListener { runStaticChecks() }
    }, buttonParams())
    buttons.addView(Button(this).apply {
      text = "on-dev"
      setOnClickListener { startRecognitionTest(onDevice = true) }
    }, buttonParams())
    buttons.addView(Button(this).apply {
      text = "system"
      setOnClickListener { startRecognitionTest(onDevice = false) }
    }, buttonParams())

    val column = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
    }
    scroll = ScrollView(this).apply { addView(output) }
    column.addView(
      scroll,
      LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    column.addView(
      buttons,
      LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
      )
    )

    // Big, unmistakable countdown/status overlay — small log lines are easy to miss
    // on a wrist, especially as the screen dims.
    overlay = TextView(this).apply {
      textSize = 44f
      setTextColor(Color.WHITE)
      gravity = Gravity.CENTER
      setBackgroundColor(Color.argb(235, 0, 0, 0))
      visibility = View.GONE
    }

    val root = android.widget.FrameLayout(this)
    root.addView(
      column,
      android.widget.FrameLayout.LayoutParams(
        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        android.widget.FrameLayout.LayoutParams.MATCH_PARENT
      )
    )
    root.addView(
      overlay,
      android.widget.FrameLayout.LayoutParams(
        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        android.widget.FrameLayout.LayoutParams.MATCH_PARENT
      )
    )
    setContentView(root)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    // Ask for mic up front; static checks do not need it.
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
    } else {
      runStaticChecks()
    }
  }

  override fun onRequestPermissionsResult(
    requestCode: Int, permissions: Array<out String>, grantResults: IntArray
  ) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    if (requestCode == REQ_MIC) {
      if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
        runStaticChecks()
      } else {
        line("RECORD_AUDIO permission DENIED — live tests will not work")
      }
    }
  }

  // ---------------------------------------------------------------- availability helpers

  /** isOnDeviceRecognitionAvailable is API 31+; never let a missing method crash the diagnostic. */
  private fun onDeviceAvailable(): Any = try {
    if (Build.VERSION.SDK_INT >= 31) SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
    else false
  } catch (t: Throwable) {
    "EXCEPTION ${t.javaClass.simpleName}: ${t.message}"
  }

  private fun systemAvailable(): Any = try {
    SpeechRecognizer.isRecognitionAvailable(this)
  } catch (t: Throwable) {
    "EXCEPTION ${t.javaClass.simpleName}: ${t.message}"
  }

  private fun createOnDevice(ctx: Context): SpeechRecognizer =
    SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)

  // ---------------------------------------------------------------- static checks

  private fun runStaticChecks() {
    clear()
    line("=== Quick Notes diagnostic ${timeFmt.format(Date())} ===")

    line("model            : ${Build.MANUFACTURER} ${Build.MODEL}")
    line("android release  : ${Build.VERSION.RELEASE} (codename ${Build.VERSION.CODENAME})")
    line("sdk_int          : ${Build.VERSION.SDK_INT}")
    line("build id         : ${Build.ID} / ${Build.DISPLAY}")
    line("wear os (derived): ${deriveWearOsVersion()}")
    line("locale           : ${Locale.getDefault().toLanguageTag()}")

    val sysAvail = systemAvailable()
    val devAvail = onDeviceAvailable()
    line("isRecognitionAvailable          : $sysAvail")
    line("isOnDeviceRecognitionAvailable  : $devAvail")

    listRecognitionServices()
    checkInit(::createOnDevice, "createOnDeviceSpeechRecognizer", devAvail == true)
    checkInit(SpeechRecognizer::createSpeechRecognizer, "createSpeechRecognizer", true)

    languageSupport()

    line("next: tap 'on-dev' then speak; then 'system'.")
    line("capture: adb logcat -d -s QNDIAG")
  }

  private fun deriveWearOsVersion(): String {
    // No public API exposes the Wear OS product version; map the SDK level.
    val sdk = Build.VERSION.SDK_INT
    return when {
      sdk >= 36 -> "Wear OS 6.x (API $sdk) [derived, unverified]"
      sdk == 35 -> "Wear OS 6.0 preview / API 35 [derived, unverified]"
      sdk == 34 -> "Wear OS 5.0 (API 34, Android 14) [derived, unverified]"
      sdk == 33 -> "Wear OS 4.0 (API 33, Android 13) [derived, unverified]"
      sdk in 28..30 -> "Wear OS 3.x (API $sdk, Android 11) [derived, unverified]"
      else -> "unknown (API $sdk)"
    }
  }

  private fun listRecognitionServices() {
    try {
      val services =
        packageManager.queryIntentServices(Intent("android.speech.RecognitionService"), 0)
      if (services.isEmpty()) line("recognition services: (none visible)")
      services.forEach { ri ->
        val info = ri.serviceInfo
        line("  svc: ${info.packageName} / ${info.name} enabled=${info.enabled} perm=${info.permission ?: "-"}")
      }
    } catch (t: Throwable) {
      line("  RecognitionService query failed: ${t.message}")
    }
    try {
      val activities =
        packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0)
      activities.forEach { ri ->
        line("  app: ${ri.activityInfo.packageName} / ${ri.activityInfo.name}")
      }
    } catch (t: Throwable) {
      line("  RECOGNIZE_SPEECH query failed: ${t.message}")
    }
    line("note: the actual default provider chosen by SpeechRecognizer is not a public API;")
    line("      the live tests below identify it empirically via which results arrive.")
  }

  private fun checkInit(
    factory: (Context) -> SpeechRecognizer,
    name: String,
    precondition: Boolean
  ) {
    if (!precondition) {
      line("$name : skipped (precondition false)")
      return
    }
    try {
      val r = factory(this)
      if (r == null) {
        line("$name : returned NULL")
      } else {
        r.setRecognitionListener(null)
        r.destroy()
        line("$name : initialize OK")
      }
    } catch (t: Throwable) {
      line("$name : EXCEPTION ${t.javaClass.simpleName}: ${t.message}")
    }
  }

  private fun languageSupport() {
    if (Build.VERSION.SDK_INT < 33) {
      line("checkRecognitionSupport requires API 33+ (this device ${Build.VERSION.SDK_INT}) — skipped")
      return
    }
    val langTag = Locale.getDefault().toLanguageTag()
    queryRecognitionSupport(onDevice = true, langTag)
    queryRecognitionSupport(onDevice = false, langTag)
  }

  private fun queryRecognitionSupport(onDevice: Boolean, langTag: String) {
    val mode = if (onDevice) "ON-DEVICE" else "SYSTEM"
    if (onDevice && onDeviceAvailable() != true) {
      line("$mode RecognitionSupport: skipped (on-device unavailable)")
      return
    }
    if (!onDevice && systemAvailable() != true) {
      line("$mode RecognitionSupport: skipped (system unavailable)")
      return
    }
    val recognizer = try {
      if (onDevice) createOnDevice(this) else SpeechRecognizer.createSpeechRecognizer(this)
    } catch (t: Throwable) {
      line("$mode RecognitionSupport: create EXCEPTION ${t.message}")
      return
    }
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
    }
    recognizer.setRecognitionListener(NoopListener)
    try {
      // The RecognitionSupportCallback shape changed across platform versions
      // (API 33: onSupportResult(Intent, RecognitionSupport) / onError(Intent, int);
      // API 36+: onSupportResult(RecognitionSupport) / onError(int)). A dynamic proxy
      // dispatches whichever overload the *device's* framework actually invokes,
      // so this diagnostic works on Wear OS 4/5 (API 33/34) and newer.
      val handler = java.lang.reflect.InvocationHandler { _, method, args ->
        mainHandler.post {
          when (method.name) {
            "onSupportResult" -> reportSupport(mode, (args?.lastOrNull() as? android.speech.RecognitionSupport))
            "onError" -> {
              val code = (args?.lastOrNull() as? Int) ?: -1
              line("$mode RecognitionSupport: onError $code (${errorName(code)})")
            }
          }
          try {
            recognizer.destroy()
          } catch (t: Throwable) {
            Unit
          }
        }
        null
      }
      val cb = java.lang.reflect.Proxy.newProxyInstance(
        javaClass.classLoader,
        arrayOf(android.speech.RecognitionSupportCallback::class.java),
        handler
      ) as android.speech.RecognitionSupportCallback

      recognizer.checkRecognitionSupport(
        intent,
        { runnable -> mainHandler.post(runnable) },
        cb
      )
    } catch (t: Throwable) {
      line("$mode RecognitionSupport: EXCEPTION ${t.javaClass.simpleName}: ${t.message}")
      recognizer.destroy()
    }
  }

  private fun reportSupport(mode: String, support: android.speech.RecognitionSupport?) {
    if (support == null) {
      line("$mode RecognitionSupport: null support")
      return
    }
    line("$mode RecognitionSupport:")
    // Getters were also added in waves (getInstalledOnDeviceLanguages is newer than 33),
    // so read them reflectively and skip anything the device lacks.
    for ((label, getter) in listOf(
      "supportedOnDeviceLanguages" to "getSupportedOnDeviceLanguages",
      "installedOnDeviceLanguages" to "getInstalledOnDeviceLanguages",
      "pendingOnDeviceLanguages" to "getPendingOnDeviceLanguages",
      "onlineLanguages" to "getOnlineLanguages",
    )) {
      val value = try {
        support.javaClass.getMethod(getter).invoke(support)
      } catch (t: Throwable) {
        "(not available on this OS version)"
      }
      line("  $label = $value")
    }
  }

  private object NoopListener : RecognitionListener {
    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onError(error: Int) = Unit
    override fun onResults(results: Bundle?) = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
  }

  // ---------------------------------------------------------------- live test

  private fun startRecognitionTest(onDevice: Boolean) {
    cleanupRecognizer()
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      line("mic permission not granted — cannot run test")
      return
    }
    val mode = if (onDevice) "ON-DEVICE" else "SYSTEM"
    val avail = if (onDevice) onDeviceAvailable() else systemAvailable()
    if (avail != true) {
      line("$mode test: availability=$avail — skipping")
      return
    }
    // 3-2-1 countdown (screen + haptic) so the speaker can start talking at t=0.
    line(">>> $mode test: get ready — speak when the watch vibrates...")
    var count = 3
    val ticker = object : Runnable {
      override fun run() {
        if (count > 0) {
          overlay.text = count.toString()
          overlay.visibility = View.VISIBLE
          line("  $count...")
          vibrate(40)
          count--
          mainHandler.postDelayed(this, 900)
        } else {
          overlay.text = "SPEAK\nNOW"
          vibrate(120)
          runTestBody(onDevice, mode)
          mainHandler.postDelayed(
            { if (activeRecognizer != null) overlay.text = "LISTENING…" }, 1200
          )
        }
      }
    }
    mainHandler.post(ticker)
  }

  private fun vibrate(ms: Long) {
    try {
      val v = getSystemService(VIBRATOR_SERVICE) as? android.os.Vibrator
      @Suppress("DEPRECATION")
      v?.vibrate(ms)
    } catch (t: Throwable) {
      Unit
    }
  }

  private var lastRmsLog = 0L

  private fun runTestBody(onDevice: Boolean, mode: String) {
    gotResult = false
    line(">>> $mode test started (speak NOW, max ${TEST_SECONDS}s)")

    val recognizer = try {
      if (onDevice) createOnDevice(this) else SpeechRecognizer.createSpeechRecognizer(this)
    } catch (t: Throwable) {
      line("$mode test: create EXCEPTION ${t.message}")
      return
    }
    activeRecognizer = recognizer

    val listener = object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) {
        line("$mode: ready-for-speech")
      }

      override fun onBeginningOfSpeech() {
        line("$mode: speech started")
      }

      override fun onRmsChanged(rmsdB: Float) {
        // Throttled mic level trace: distinguishes silence from engine no-match.
        val now = System.currentTimeMillis()
        if (now - lastRmsLog > 1000) {
          lastRmsLog = now
          line("$mode: rms=${rmsdB.roundToInt()}dB")
        }
      }

      override fun onBufferReceived(buffer: ByteArray?) {
        line("$mode: audio buffer ${buffer?.size ?: 0} bytes (transient in-memory only; nothing saved)")
      }

      override fun onEndOfSpeech() {
        line("$mode: end-of-speech reported")
      }

      override fun onError(error: Int) {
        line("$mode: ERROR ${errorName(error)} (code $error)")
        if (!gotResult) flash("✗ ${errorName(error).removePrefix("ERROR_")}")
        cleanupRecognizer()
      }

      override fun onResults(results: Bundle?) {
        gotResult = true
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (list.isNullOrEmpty()) {
          line("$mode: RESULTS empty")
          flash("✗ EMPTY")
        } else {
          flash("✓ GOT TEXT", 1200)
          line("$mode: RESULTS text='${list[0]}'")
          if (list.size > 1) line("$mode: alternatives: ${list.drop(1)}")
          val conf = results.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
          if (conf != null) line("$mode: confidence=${conf.joinToString()}")
        }
        cleanupRecognizer()
      }

      override fun onPartialResults(partialResults: Bundle?) {
        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!list.isNullOrEmpty()) line("$mode: partial '${list[0]}'")
      }

      override fun onEvent(eventType: Int, params: Bundle?) {
        line("$mode: event $eventType")
      }
    }
    recognizer.setRecognitionListener(listener)

    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
    }
    try {
      recognizer.startListening(intent)
    } catch (t: Throwable) {
      line("$mode: startListening EXCEPTION ${t.message}")
      cleanupRecognizer()
      return
    }

    timeoutRunnable = Runnable {
      if (activeRecognizer === recognizer) {
        line("$mode: test timeout after ${TEST_SECONDS}s — cancelled cleanly")
        cleanupRecognizer()
      }
    }.also { mainHandler.postDelayed(it, TEST_SECONDS * 1000L) }
  }

  private fun cleanupRecognizer() {
    if (::overlay.isInitialized) overlay.visibility = View.GONE
    timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    timeoutRunnable = null
    activeRecognizer?.let {
      try {
        it.cancel()
        it.destroy()
      } catch (t: Throwable) {
        line("recognizer destroy exception ${t.message}")
      }
    }
    activeRecognizer = null
  }

  // ---------------------------------------------------------------- util

  // Static int constants are inlined at compile time, so referencing API 31+ codes is safe
  // at any runtime API level. (ERROR_SERVICE was removed from the platform by API 37;
  // ERROR_SERVER is its modern successor.)
  private fun errorName(error: Int): String = when (error) {
    SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO"
    SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
    SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK"
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
    SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH"
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
    SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "ERROR_SERVER_DISCONNECTED"
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT"
    SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "ERROR_TOO_MANY_REQUESTS"
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "ERROR_LANGUAGE_NOT_SUPPORTED"
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "ERROR_LANGUAGE_UNAVAILABLE"
    SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> "ERROR_CANNOT_CHECK_SUPPORT"
    SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> "ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS"
    else -> "UNKNOWN"
  }

  private fun clear() {
    report.setLength(0)
    output.text = ""
  }

  private fun line(s: String) {
    Log.i(TAG, s)
    report.append(s).append('\n')
    runOnUiThread {
      output.append(s)
      output.append("\n")
      scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
  }

  /** Big transient center-screen message so test outcomes are visible without scrolling. */
  private fun flash(text: String, ms: Long = 1800) {
    overlay.text = text
    overlay.visibility = View.VISIBLE
    mainHandler.postDelayed({ overlay.visibility = View.GONE }, ms)
  }

  private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

  override fun onDestroy() {
    cleanupRecognizer()
    super.onDestroy()
  }

  companion object {
    const val TAG = "QNDIAG"
    const val REQ_MIC = 42
    const val TEST_SECONDS = 25L
  }
}
