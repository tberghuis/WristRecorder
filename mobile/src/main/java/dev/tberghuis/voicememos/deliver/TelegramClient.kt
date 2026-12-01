package dev.tberghuis.voicememos.deliver

import dev.tberghuis.voicememos.common.logd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Minimal Telegram Bot API client using HttpURLConnection — no new dependency.
 *
 * Security rules honored (Prompt.md phase 4B):
 *  - The bot token is passed per-call; it is never logged (not even partially) and never
 *    stored in source.
 *  - On failure only the HTTP status / Telegram error *description* (not note content) is
 *    returned for the delivery-status record.
 */
object TelegramClient {

  sealed interface TgResult {
    data object Ok : TgResult
    data class Error(val message: String) : TgResult
  }

  /** Verify connectivity + token + that the bot can see the chat (getChat). */
  suspend fun test(botToken: String, chatId: String): TgResult =
    withContext(Dispatchers.IO) {
      val me = post(botToken, "getMe", body = null)
      if (me is TgResult.Error) return@withContext TgResult.Error("bot token invalid: ${me.message}")
      if (chatId.isBlank()) return@withContext TgResult.Ok // token works; no chat configured yet
      val chat = post(botToken, "getChat", JSONObject().apply {
        put("chat_id", normalizeChatId(chatId))
      })
      when (chat) {
        is TgResult.Ok -> TgResult.Ok
        is TgResult.Error -> TgResult.Error("chat not reachable: ${chat.message}")
      }
    }

  /**
   * sendMessage with optional forum-topic thread id (message_thread_id) per Prompt.md 4B.
   * [text] is what gets sent — caller formats it.
   */
  suspend fun sendMessage(
    botToken: String,
    chatId: String,
    threadId: String,
    useMarkdown: Boolean,
    text: String,
  ): TgResult = withContext(Dispatchers.IO) {
    if (botToken.isBlank() || chatId.isBlank())
      return@withContext TgResult.Error("telegram not configured")
    val tid: Long? = if (threadId.isBlank()) null else threadId.trim().toLongOrNull()
    if (threadId.isNotBlank() && tid == null)
      return@withContext TgResult.Error("topic/thread id is not a number")
    val body = JSONObject().apply {
      put("chat_id", normalizeChatId(chatId))
      put("text", text)
      if (useMarkdown) put("parse_mode", "Markdown")
      if (tid != null) put("message_thread_id", tid)
    }
    // text may contain personal note content — never log it.
    return@withContext post(botToken, "sendMessage", body)
  }

  /** Accepts -1001234567890, "1234567890", or "@groupname"-style ids unchanged. */
  private fun normalizeChatId(raw: String): Any {
    val trimmed = raw.trim()
    return trimmed.toLongOrNull() ?: trimmed
  }

  private fun post(botToken: String, method: String, body: JSONObject?): TgResult {
    var conn: HttpURLConnection? = null
    return try {
      // URL contains the token — do NOT log the URL itself.
      val url = URL("https://api.telegram.org/bot$botToken/$method")
      conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15_000
        readTimeout = 20_000
        doOutput = body != null
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
      }
      if (body != null) {
        conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
      }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.let {
        BufferedReader(it.reader(StandardCharsets.UTF_8)).use { r -> r.readText() }
      } ?: ""
      if (code in 200..299) {
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (json?.optBoolean("ok") == true) TgResult.Ok
        else TgResult.Error("unexpected response (http $code)")
      } else {
        val desc = runCatching { JSONObject(text).optString("description") }
          .getOrNull().orEmpty()
        // Telegram descriptions do not contain note content.
        TgResult.Error("http $code ${desc.take(200)}")
      }
    } catch (t: Throwable) {
      logd("telegram $method failed: ${t.javaClass.simpleName}") // no message text: may hold URL
      TgResult.Error(t.javaClass.simpleName)
    } finally {
      conn?.disconnect()
    }
  }
}
