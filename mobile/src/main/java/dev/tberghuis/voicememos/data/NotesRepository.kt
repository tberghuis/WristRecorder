package dev.tberghuis.voicememos.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.tberghuis.voicememos.note.Note
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phone-side local database — the source of truth for notes (Prompt.md phase 3).
 *
 * Uses the framework SQLiteOpenHelper directly instead of Room on purpose: the upstream
 * project has no Room and no annotation-processor configured, and the AGP 9 built-in
 * Kotlin toolchain has no KSP/kapt wiring here. A hand-written SQLite layer adds zero
 * build risk while providing the same durability and query capability. (Documented as a
 * deliberate deviation in docs/quick-notes-changes.md.)
 */
class NotesDb(context: Context) : SQLiteOpenHelper(context, "quicknotes.db", null, 1) {

  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE notes(
        id TEXT PRIMARY KEY,
        text TEXT NOT NULL,
        captured_at INTEGER NOT NULL,
        captured_at_iso TEXT NOT NULL,
        mode TEXT NOT NULL,
        language TEXT,
        source TEXT NOT NULL DEFAULT 'watch',
        received_at INTEGER NOT NULL,
        edited INTEGER NOT NULL DEFAULT 0
      )
      """.trimIndent()
    )
    db.execSQL(
      """
      CREATE TABLE deliveries(
        note_id TEXT NOT NULL,
        destination TEXT NOT NULL,
        status INTEGER NOT NULL,
        attempts INTEGER NOT NULL DEFAULT 0,
        last_error TEXT,
        updated_at INTEGER NOT NULL,
        PRIMARY KEY(note_id, destination),
        FOREIGN KEY(note_id) REFERENCES notes(id) ON DELETE CASCADE
      )
      """.trimIndent()
    )
    db.execSQL("CREATE INDEX idx_notes_captured ON notes(captured_at DESC)")
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    // single version so far
  }

  companion object {
    const val DEST_BUILTIN = "builtin"
    const val DEST_TELEGRAM = "telegram"
    const val DEST_SAMSUNG = "samsung"

    const val STATUS_PENDING = 0
    const val STATUS_SUCCESS = 1
    const val STATUS_FAILED = 2
    const val STATUS_AWAITING_MANUAL = 3

    @Volatile
    private var INSTANCE: NotesDb? = null

    fun getInstance(context: Context): NotesDb = INSTANCE ?: synchronized(this) {
      INSTANCE ?: NotesDb(context.applicationContext).also { INSTANCE = it }
    }
  }
}

/** UI-friendly note with per-destination delivery states. */
data class NoteWithDelivery(
  val id: String,
  val text: String,
  val capturedAtMillis: Long,
  val capturedAtIso: String,
  val mode: String,
  val language: String,
  val source: String,
  val edited: Boolean,
  val deliveries: Map<String, DeliveryState>,
)

data class DeliveryState(val status: Int, val attempts: Int, val lastError: String?)

class NotesRepository(private val db: NotesDb) {

  private val displayFmt = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())

  /**
   * Inserts a note received from the watch. Returns false if it is a duplicate
   * (unique note id = duplicate prevention, Prompt.md phase 2/3).
   */
  fun insertIncoming(note: Note, destinationsEnabled: Set<String>): Boolean {
    val now = System.currentTimeMillis()
    db.writableDatabase.beginTransaction()
    try {
      val existing = db.readableDatabase.rawQuery(
        "SELECT 1 FROM notes WHERE id = ?", arrayOf(note.id)
      ).use { it.moveToFirst() }
      if (existing) {
        db.writableDatabase.setTransactionSuccessful()
        return false
      }
      db.writableDatabase.insert("notes", null, ContentValues().apply {
        put("id", note.id)
        put("text", note.text)
        put("captured_at", parseIso(note.capturedAtIso) ?: now)
        put("captured_at_iso", note.capturedAtIso)
        put("mode", note.mode.wire)
        put("language", note.language)
        put("source", "watch")
        put("received_at", now)
        put("edited", 0)
      })
      // Built-in destination: saving to the local DB *is* the delivery — always success.
      insertDeliveryRow(note.id, NotesDb.DEST_BUILTIN, NotesDb.STATUS_SUCCESS, now, null)
      if (destinationsEnabled.contains(NotesDb.DEST_TELEGRAM)) {
        insertDeliveryRow(note.id, NotesDb.DEST_TELEGRAM, NotesDb.STATUS_PENDING, now, null)
      }
      if (destinationsEnabled.contains(NotesDb.DEST_SAMSUNG)) {
        // Samsung Notes has no verified silent API — the row waits for the manual
        // "Share to Samsung Notes" action on the note card.
        insertDeliveryRow(note.id, NotesDb.DEST_SAMSUNG, NotesDb.STATUS_AWAITING_MANUAL, now, null)
      }
      db.writableDatabase.setTransactionSuccessful()
      return true
    } finally {
      db.writableDatabase.endTransaction()
    }
  }

  private fun insertDeliveryRow(
    noteId: String, dest: String, status: Int, now: Long, error: String?
  ) {
    db.writableDatabase.insertWithOnConflict(
      "deliveries", null, ContentValues().apply {
        put("note_id", noteId)
        put("destination", dest)
        put("status", status)
        put("attempts", 0)
        put("last_error", error)
        put("updated_at", now)
      }, SQLiteDatabase.CONFLICT_IGNORE
    )
  }

  fun list(query: String?): List<NoteWithDelivery> {
    val sql = if (query.isNullOrBlank())
      "SELECT * FROM notes ORDER BY captured_at DESC LIMIT 500"
    else
      "SELECT * FROM notes WHERE text LIKE ? ORDER BY captured_at DESC LIMIT 500"
    val args = if (query.isNullOrBlank()) null else arrayOf("%$query%")
    val out = mutableListOf<NoteWithDelivery>()
    db.readableDatabase.rawQuery(sql, args).use { c ->
      val idxId = c.getColumnIndexOrThrow("id")
      val idxText = c.getColumnIndexOrThrow("text")
      val idxCap = c.getColumnIndexOrThrow("captured_at")
      val idxIso = c.getColumnIndexOrThrow("captured_at_iso")
      val idxMode = c.getColumnIndexOrThrow("mode")
      val idxLang = c.getColumnIndexOrThrow("language")
      val idxSrc = c.getColumnIndexOrThrow("source")
      val idxEd = c.getColumnIndexOrThrow("edited")
      while (c.moveToNext()) {
        val id = c.getString(idxId)
        out.add(
          NoteWithDelivery(
            id = id,
            text = c.getString(idxText),
            capturedAtMillis = c.getLong(idxCap),
            capturedAtIso = c.getString(idxIso),
            mode = c.getString(idxMode),
            language = c.getString(idxLang) ?: "",
            source = c.getString(idxSrc),
            edited = c.getInt(idxEd) != 0,
            deliveries = deliveryStates(id),
          )
        )
      }
    }
    return out
  }

  private fun deliveryStates(noteId: String): Map<String, DeliveryState> {
    val map = mutableMapOf<String, DeliveryState>()
    db.readableDatabase.rawQuery(
      "SELECT destination, status, attempts, last_error FROM deliveries WHERE note_id = ?",
      arrayOf(noteId)
    ).use { c ->
      while (c.moveToNext()) {
        map[c.getString(0)] = DeliveryState(c.getInt(1), c.getInt(2), c.getString(3))
      }
    }
    return map
  }

  fun updateText(noteId: String, text: String) {
    db.writableDatabase.update("notes", ContentValues().apply {
      put("text", text)
      put("edited", 1)
    }, "id = ?", arrayOf(noteId))
  }

  fun delete(noteId: String) {
    db.writableDatabase.delete("deliveries", "note_id = ?", arrayOf(noteId))
    db.writableDatabase.delete("notes", "id = ?", arrayOf(noteId))
  }

  fun setDeliveryStatus(
    noteId: String, destination: String, status: Int, error: String? = null
  ) {
    val cur = deliveryStates(noteId)[destination]
    insertDeliveryRowOrUpdate(noteId, destination, status, (cur?.attempts ?: 0) + (if (status == NotesDb.STATUS_PENDING) 0 else 1), error)
  }

  /** Mark an attempt (increments attempts) and set the new status. */
  private fun insertDeliveryRowOrUpdate(
    noteId: String, destination: String, status: Int, attempts: Int, error: String?
  ) {
    db.writableDatabase.insertWithOnConflict(
      "deliveries", null, ContentValues().apply {
        put("note_id", noteId)
        put("destination", destination)
        put("status", status)
        put("attempts", attempts)
        put("last_error", error)
        put("updated_at", System.currentTimeMillis())
      }, SQLiteDatabase.CONFLICT_REPLACE
    )
  }

  /** Notes with unfinished automatic deliveries (builtin/telegram), for the retry worker. */
  fun notesAwaitingDelivery(destination: String): List<Pair<NoteWithDelivery, DeliveryState>> {
    return list(null).mapNotNull { n ->
      n.deliveries[destination]
        ?.takeIf { it.status == NotesDb.STATUS_PENDING || it.status == NotesDb.STATUS_FAILED }
        ?.let { Pair(n, it) }
    }
  }

  fun ensureTelegramRowEnabled(noteId: String) {
    if (deliveryStates(noteId)[NotesDb.DEST_TELEGRAM] == null) {
      insertDeliveryRow(noteId, NotesDb.DEST_TELEGRAM, NotesDb.STATUS_PENDING,
        System.currentTimeMillis(), null)
    }
  }

  fun deleteAll() {
    db.writableDatabase.delete("deliveries", null, null)
    db.writableDatabase.delete("notes", null, null)
  }

  /** Text body used for Telegram/clipboard/share — timestamp line then the note text. */
  fun formattedForExport(n: NoteWithDelivery): String =
    "Quick Note\n${displayFmt.format(Date(n.capturedAtMillis))}\n\n${n.text}"

  fun noteById(noteId: String): NoteWithDelivery? = list(null).firstOrNull { it.id == noteId }

  companion object {
    private fun parseIso(iso: String): Long? = runCatching {
      java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()
    }.getOrNull()
  }
}
