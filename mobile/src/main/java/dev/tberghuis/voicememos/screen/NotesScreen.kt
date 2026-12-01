package dev.tberghuis.voicememos.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tberghuis.voicememos.data.DeliveryState
import dev.tberghuis.voicememos.data.NotesDb
import dev.tberghuis.voicememos.data.NoteWithDelivery
import dev.tberghuis.voicememos.vm.NotesVm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val stampFmt = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
  vm: NotesVm,
  snackbar: SnackbarHostState,
  modifier: Modifier = Modifier,
) {
  var editing by remember { mutableStateOf<NoteWithDelivery?>(null) }
  var deleting by remember { mutableStateOf<NoteWithDelivery?>(null) }
  val context = LocalContext.current
  val snackbarScope = rememberCoroutineScope()
  val show: (String) -> Unit = { msg ->
    snackbarScope.launch { snackbar.showSnackbar(msg) }
  }

  Column(modifier = modifier.fillMaxSize()) {
    TopAppBar(
      title = { Text("Quick Notes") },
      actions = {
        TextButton(onClick = { vm.retryFailedDeliveries() }) { Text("Retry all") }
      },
    )
    OutlinedTextField(
      value = vm.query,
      onValueChange = { vm.onQueryChange(it) },
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp),
      singleLine = true,
      leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "search") },
      trailingIcon = {
        if (vm.query.isNotEmpty()) {
          IconButton(onClick = { vm.onQueryChange("") }) {
            Icon(Icons.Filled.Close, contentDescription = "clear search")
          }
        }
      },
      placeholder = { Text("Search notes") },
    )

    if (vm.notes.isEmpty()) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          if (vm.query.isNotBlank()) "No notes match your search"
          else "No notes yet.\nDouble-press the watch Home button and speak.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.typography.bodyMedium.color.copy(alpha = 0.6f),
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
          start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp
        ),
      ) {
        items(vm.notes, key = { it.id }) { note ->
          NoteCard(
            note = note,
            onCopy = {
              val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
              cm.setPrimaryClip(ClipData.newPlainText("Quick Note", vm.shareText(note)))
              show("Copied")
            },
            onShare = {
              val send = vm.shareIntent(note)
              context.startActivity(Intent.createChooser(send, "Samsung Notes / share"))
              vm.markSamsungShared(note.id)
              show("Shared — pick Samsung Notes")
            },
            onEdit = { editing = note },
            onDelete = { deleting = note },
            onRetry = { vm.retryNote(note) },
          )
        }
      }
    }
  }

  // Edit dialog -------------------------------------------------------------
  editing?.let { note ->
    var text by remember(note.id) { mutableStateOf(note.text) }
    AlertDialog(
      onDismissRequest = { editing = null },
      title = { Text("Edit note") },
      text = {
        OutlinedTextField(
          value = text,
          onValueChange = { text = it },
          modifier = Modifier.fillMaxWidth(),
          minLines = 3,
        )
      },
      confirmButton = {
        TextButton(onClick = {
          if (text.isNotBlank()) vm.updateText(note.id, text.trim())
          editing = null
        }) { Text("Save") }
      },
      dismissButton = {
        TextButton(onClick = { editing = null }) { Text("Cancel") }
      },
    )
  }

  // Delete confirm ----------------------------------------------------------
  deleting?.let { note ->
    AlertDialog(
      onDismissRequest = { deleting = null },
      title = { Text("Delete note?") },
      text = { Text(note.text, maxLines = 4, overflow = TextOverflow.Ellipsis) },
      confirmButton = {
        TextButton(onClick = {
          vm.delete(note.id)
          deleting = null
          show("Note deleted")
        }) { Text("Delete") }
      },
      dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun NoteCard(
  note: NoteWithDelivery,
  onCopy: () -> Unit,
  onShare: () -> Unit,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
  onRetry: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          stampFmt.format(Date(note.capturedAtMillis)),
          style = MaterialTheme.typography.labelLarge,
        )
        AssistChip(
          onClick = {},
          label = {
            Text(
              dev.tberghuis.voicememos.note.RecognitionMode.labelFor(note.mode),
              style = MaterialTheme.typography.labelSmall,
            )
          },
          leadingIcon = null,
        )
      }
      if (note.edited) {
        Text(
          "edited",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.outline,
        )
      }
      Text(
        note.text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(vertical = 6.dp),
        maxLines = 8,
        overflow = TextOverflow.Ellipsis,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DeliveryChip("Notes", note.deliveries[NotesDb.DEST_BUILTIN])
        DeliveryChip("Telegram", note.deliveries[NotesDb.DEST_TELEGRAM])
        DeliveryChip("Samsung", note.deliveries[NotesDb.DEST_SAMSUNG])
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
      ) {
        val telegramFailed =
          note.deliveries[NotesDb.DEST_TELEGRAM]?.status == NotesDb.STATUS_FAILED
        if (telegramFailed) {
          IconButton(onClick = onRetry) {
            Icon(Icons.Filled.Refresh, contentDescription = "retry telegram",
              tint = MaterialTheme.colorScheme.error)
          }
        }
        IconButton(onClick = onCopy) {
          Icon(Icons.Filled.ContentCopy, contentDescription = "copy")
        }
        IconButton(onClick = onShare) {
          Icon(Icons.Filled.Share, contentDescription = "share to Samsung Notes")
        }
        IconButton(onClick = onEdit) {
          Icon(Icons.Filled.Edit, contentDescription = "edit")
        }
        IconButton(onClick = onDelete) {
          Icon(Icons.Filled.Delete, contentDescription = "delete",
            tint = MaterialTheme.colorScheme.error)
        }
      }
    }
  }
}

@Composable
private fun DeliveryChip(name: String, state: DeliveryState?) {
  if (state == null) return
  val (label, color) = when (state.status) {
    NotesDb.STATUS_SUCCESS -> "✓" to Color(0xFF2E7D32)
    NotesDb.STATUS_FAILED -> "✗" to MaterialTheme.colorScheme.error
    NotesDb.STATUS_PENDING -> "…" to MaterialTheme.colorScheme.outline
    NotesDb.STATUS_AWAITING_MANUAL -> "share?" to MaterialTheme.colorScheme.tertiary
    else -> "?" to MaterialTheme.colorScheme.outline
  }
  Text(
    "$name $label",
    style = MaterialTheme.typography.labelMedium,
    color = color,
    modifier = Modifier.padding(end = 4.dp),
  )
}

