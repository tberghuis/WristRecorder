package dev.tberghuis.voicememos.note

import android.content.Context
import dev.tberghuis.voicememos.common.logd
import java.io.File
import java.util.Collections

/**
 * Watch-side note outbox. Recognized text is persisted here immediately after a successful
 * session, and stays until the phone acks delivery (Prompt.md phase 2: "retain the text
 * locally on the watch until delivery is possible", "if recognition succeeds but phone
 * delivery fails, the note must not be lost").
 *
 * JSON-lines file in internal storage. Only text — no audio ever touches disk.
 */
class NoteStore private constructor(private val file: File) {

  // In-memory mirror guarded by a lock; file is the durable copy.
  private val pending = Collections.synchronizedList(mutableListOf<Note>())

  init {
    load()
  }

  private fun load() {
    pending.clear()
    if (!file.exists()) return
    file.readLines().forEach { raw ->
      if (raw.isBlank()) return@forEach
      Note.fromJson(raw)?.let { pending.add(it) }
    }
  }

  private fun persist() {
    synchronized(pending) {
      file.writeText(pending.joinToString("\n") { it.toJson() } + if (pending.isEmpty()) "" else "\n")
    }
  }

  fun add(note: Note) {
    if (pending.any { it.id == note.id }) {
      logd("NoteStore duplicate add ignored ${note.id}")
      return
    }
    pending.add(note)
    persist()
    logd("NoteStore added ${note.id} pending=${pending.size}")
  }

  fun pendingSnapshot(): List<Note> = synchronized(pending) { pending.toList() }

  fun pendingCount(): Int = pending.size

  fun markDelivered(noteId: String) {
    val removed = pending.removeAll { it.id == noteId }
    if (removed) {
      persist()
      logd("NoteStore acked $noteId remaining=${pending.size}")
    }
  }

  fun clear() {
    pending.clear()
    persist()
  }

  companion object {
    @Volatile
    private var INSTANCE: NoteStore? = null

    fun getInstance(context: Context): NoteStore = INSTANCE ?: synchronized(this) {
      INSTANCE ?: NoteStore(File(context.filesDir, "quicknotes_outbox.jsonl"))
        .also { INSTANCE = it }
    }
  }
}
