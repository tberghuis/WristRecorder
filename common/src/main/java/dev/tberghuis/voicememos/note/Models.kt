package dev.tberghuis.voicememos.note

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** How the note was transcribed. Reported to the user and carried in the transfer payload. */
enum class RecognitionMode(val wire: String) {
  ON_DEVICE("on-device"),
  SYSTEM_FALLBACK("system-fallback");

  companion object {
    fun fromWire(s: String?): RecognitionMode =
      entries.firstOrNull { it.wire == s } ?: SYSTEM_FALLBACK
  }
}

/**
 * A transcribed quick note. Text only — audio is never captured, stored, or transferred.
 *
 * [capturedAtIso] is the watch capture time as an ISO-8601 instant *with UTC offset*,
 * e.g. `2026-11-25T15:45:00.123+09:00`. The phone treats this as the authoritative event time.
 */
data class Note(
  val id: String,
  val text: String,
  val capturedAtIso: String,
  val mode: RecognitionMode,
  val language: String,
) {
  fun toJson(): String = JSONObject().apply {
    put("id", id)
    put("text", text)
    put("capturedAtIso", capturedAtIso)
    put("mode", mode.wire)
    put("language", language)
  }.toString()

  companion object {
    private const val WIRE_VERSION = 1

    /** ISO-8601 timestamp with numeric UTC offset, millisecond precision. */
    fun isoNow(millis: Long = System.currentTimeMillis()): String {
      val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
      return fmt.format(Date(millis))
    }

    fun isoWithOffset(millis: Long, tz: TimeZone): String {
      val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
      fmt.timeZone = tz
      return fmt.format(Date(millis))
    }

    fun fromJson(json: String): Note? = runCatching {
      val o = JSONObject(json)
      Note(
        id = o.getString("id"),
        text = o.getString("text"),
        capturedAtIso = o.getString("capturedAtIso"),
        mode = RecognitionMode.fromWire(o.optString("mode")),
        language = o.optString("language", ""),
      )
    }.getOrNull()

    fun newId(): String =
      "${System.currentTimeMillis()}-${(1000..9999).random()}"
  }
}
