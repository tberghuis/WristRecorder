package dev.tberghuis.voicememos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tberghuis.voicememos.screen.NotesScreen
import dev.tberghuis.voicememos.screen.SettingsScreen
import dev.tberghuis.voicememos.vm.NotesVm
import dev.tberghuis.voicememos.vm.SettingsVm

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent {
      MaterialTheme {
        QuickNotesApp()
      }
    }
  }
}

private const val TAB_NOTES = 0
private const val TAB_SETTINGS = 1

@Composable
fun QuickNotesApp() {
  val context = LocalContext.current
  val snackbar = remember { SnackbarHostState() }
  var tab by remember { mutableIntStateOf(TAB_NOTES) }
  val notesVm: NotesVm = viewModel()
  val settingsVm: SettingsVm = viewModel()

  Scaffold(
    snackbarHost = { SnackbarHost(snackbar) },
    bottomBar = {
      NavigationBar {
        NavigationBarItem(
          selected = tab == TAB_NOTES,
          onClick = { tab = TAB_NOTES },
          icon = { Icon(Icons.Filled.EditNote, contentDescription = null) },
          label = { Text("Notes") },
        )
        NavigationBarItem(
          selected = tab == TAB_SETTINGS,
          onClick = { tab = TAB_SETTINGS },
          icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
          label = { Text("Settings") },
        )
      }
    }
  ) { padding ->
    when (tab) {
      TAB_NOTES -> NotesScreen(
        vm = notesVm,
        snackbar = snackbar,
        modifier = Modifier
          .fillMaxSize()
          .padding(padding),
      )

      else -> SettingsScreen(
        vm = settingsVm,
        snackbar = snackbar,
        onNotesChanged = { notesVm.notifyChanged() },
        context = context,
        modifier = Modifier
          .fillMaxSize()
          .padding(padding),
      )
    }
  }
}
