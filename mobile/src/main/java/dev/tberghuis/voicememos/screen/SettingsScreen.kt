package dev.tberghuis.voicememos.screen

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
  vm: dev.tberghuis.voicememos.vm.SettingsVm,
  snackbar: SnackbarHostState,
  onNotesChanged: () -> Unit,
  context: Context,
  modifier: Modifier = Modifier,
) {
  val s by vm.state.collectAsState()
  val scope = rememberCoroutineScope()
  val show: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
  var confirmDeleteAll by remember { mutableStateOf(false) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(bottom = 24.dp),
  ) {
    TopAppBar(title = { Text("Quick Notes settings") })

    Section("Recognition (applies to the watch)") {
      RowSwitch("Prefer on-device recognition", s.preferOnDevice) {
        vm.setPreferOnDevice(it)
      }
      RowSwitch("Allow built-in voice recognition", s.allowFallback) { vm.setAllowFallback(it) }
      Text(
        "Built-in is the watch's own voice service — the normal recognition path on Galaxy " +
          "watches. It uses the offline language pack installed on the watch when available " +
          "(your Watch6 Classic was verified transcribing with Wi-Fi, Bluetooth and LTE all " +
          "off), but it is not contractually guaranteed to stay offline on every phrase. " +
          "Turn this off only if you want to allow strictly the on-device API (which must be " +
          "supported by the watch).",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
      )
      RowSwitch("Stop when speech completes", s.stopOnEndOfSpeech) {
        vm.setStopOnEndOfSpeech(it)
      }
      RowSwitch("Haptic feedback", s.hapticFeedback) { vm.setHapticFeedback(it) }
      Text("Maximum duration: ${s.maxDurationSeconds}s",
        style = MaterialTheme.typography.bodyMedium)
      Slider(
        value = s.maxDurationSeconds.toFloat(),
        onValueChange = { vm.setMaxDuration(it.toInt()) },
        valueRange = 3f..30f,
        steps = 26,
      )
      OutlinedTextField(
        value = s.language,
        onValueChange = { vm.setLanguage(it) },
        label = { Text("Recognition language (BCP-47, blank = watch default)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
      )
    }

    Section("Destinations") {
      RowSwitch("Built-in notes (always on)", checked = true, alwaysOn = true) {}
      RowSwitch("Telegram", s.telegramEnabled) { vm.setTelegramEnabled(it) }
      if (s.telegramEnabled) {
        OutlinedTextField(
          value = s.telegramBotToken,
          onValueChange = { vm.setTelegramToken(it) },
          label = { Text("Bot token") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = s.telegramChatId,
          onValueChange = { vm.setTelegramChatId(it) },
          label = { Text("Group / supergroup ID (e.g. -1001234567890)") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = s.telegramThreadId,
          onValueChange = { vm.setTelegramThreadId(it) },
          label = { Text("Topic / message_thread_id (optional)") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
          modifier = Modifier.fillMaxWidth(),
        )
        RowSwitch("Markdown formatting", s.telegramUseMarkdown) {
          vm.setTelegramMarkdown(it)
        }
        OutlinedTextField(
          value = s.telegramMentionBot,
          onValueChange = { vm.setTelegramMentionBot(it) },
          label = { Text("Bot-to-bot mention — other bot's username (optional)") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
          modifier = Modifier.fillMaxWidth(),
        )
        Text(
          "When set, each posted note ends with a line like '/note@username'. Telegram's " +
            "Bot-to-Bot Communication Mode then delivers the message to that bot, which " +
            "normally cannot see other bots' messages. Enable the mode in @BotFather's " +
            "mini app (the 'Open' button) for BOTH bots — empirically required, even " +
            "though Telegram's docs say one is enough. The receiving bot must also allow " +
            "this bot's numeric user ID in its sender access list (for OpenClaw: " +
            "channels.telegram.groupAllowFrom). Leave empty to post plain notes.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.outline,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(onClick = { vm.testTelegram { show(it) } }) { Text("Test connection") }
          TextButton(onClick = { vm.retryAllFailed() }) { Text("Retry failed") }
        }
      }
      RowSwitch("Samsung Notes (manual share)", s.samsungEnabled) { vm.setSamsungEnabled(it) }
      Text(
        "Samsung Notes has no documented silent-insertion API. When enabled, each note shows a " +
          "Share button that opens the Android share sheet — pick Samsung Notes there. " +
          "Automatic delivery without confirmation has NOT been verified on a Samsung phone.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
      )
    }

    Section("Privacy") {
      Text(
        "• No audio is ever recorded to a file, stored, or transferred. Recognition happens on " +
          "the watch; only the resulting text crosses to the phone.\n" +
          "• On-device recognition sends nothing to any server.\n" +
          "• Built-in recognition runs on the watch's own voice service and uses the installed " +
          "offline language pack when available; it may fall back to network processing for a " +
          "phrase the local model cannot handle.\n" +
          "• Note text is kept in this app's private database and sent only to the destinations " +
          "you enable. Tokens are stored privately and never logged.",
        style = MaterialTheme.typography.bodySmall,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { vm.clearWatchQueue { show(it) } }) { Text("Clear watch outbox") }
        Button(onClick = { confirmDeleteAll = true }) {
          Text("Delete all local notes", color = MaterialTheme.colorScheme.error)
        }
      }
    }

    Section("Watch setup reminder") {
      Text(
        "On the watch (or Galaxy Wearable app): Settings → Buttons and gestures → Double press " +
          "Home → Quick Notes. See docs/quick-notes-setup.md.",
        style = MaterialTheme.typography.bodySmall,
      )
    }
  }

  if (confirmDeleteAll) {
    AlertDialog(
      onDismissRequest = { confirmDeleteAll = false },
      title = { Text("Delete ALL notes on this phone?") },
      text = { Text("This permanently removes every note and delivery record stored by Quick " +
        "Notes on this phone. Already-delivered Telegram/Samsung copies are unaffected.") },
      confirmButton = {
        TextButton(onClick = {
          vm.deleteAllLocalData()
          onNotesChanged()
          confirmDeleteAll = false
          show("All local notes deleted")
        }) { Text("Delete everything") }
      },
      dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 6.dp),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      content()
    }
  }
}

@Composable
private fun RowSwitch(
  label: String,
  checked: Boolean,
  alwaysOn: Boolean = false,
  onChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(
      checked = if (alwaysOn) true else checked,
      onCheckedChange = if (alwaysOn) null else { onChange },
      enabled = !alwaysOn,
    )
  }
}
