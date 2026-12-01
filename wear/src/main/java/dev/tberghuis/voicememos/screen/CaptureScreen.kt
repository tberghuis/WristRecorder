package dev.tberghuis.voicememos.screen

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import dev.tberghuis.voicememos.viewmodels.CaptureVm

/**
 * The entire watch UI: launch (double-press) → listening → text → queued.
 * No record button, no navigation — swipe/back to close.
 */
@Composable
fun CaptureRoot(vm: CaptureVm) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  // Exit button / 20 s idle timeout end here, so the next double-press is a true fresh
  // launch that starts listening without a tap.
  LaunchedEffect(vm.shouldFinish) {
    if (vm.shouldFinish) (context as? android.app.Activity)?.finish()
  }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) vm.startSession() else vm.notePermissionDenied()
  }

  // Lifecycle: start listening when the app comes to the foreground; never leave the
  // microphone active once the activity is stopped (screen sleep / navigation away).
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> {
          if (hasMicPermission(context)) vm.onForeground(hasPermission = true)
          else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        Lifecycle.Event.ON_STOP -> vm.stopAll()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colors.background)
      .clickable {
        when (vm.ui) {
          is CaptureVm.Ui.Listening, is CaptureVm.Ui.Finishing -> Unit // taps ignored mid-session

          else -> {
            if (hasMicPermission(context)) vm.startSession()
            else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
          }
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.padding(horizontal = 12.dp),
    ) {
      when (val ui = vm.ui) {
        CaptureVm.Ui.WaitingPermission, CaptureVm.Ui.Idle -> {
          Icon(
            imageVector = Icons.Filled.Mic,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(36.dp),
          )
          Text("Quick Notes", style = MaterialTheme.typography.title3)
          Text(
            "Tap to start",
            style = MaterialTheme.typography.caption2,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f),
          )
        }

        CaptureVm.Ui.Listening, CaptureVm.Ui.Finishing -> {
          ListeningHeader(vm)
          if (ui == CaptureVm.Ui.Finishing) {
            CircularProgressIndicator(
              modifier = Modifier.size(20.dp),
              strokeWidth = 2.dp,
            )
          } else {
            Icon(
              imageVector = Icons.Filled.Mic,
              contentDescription = "listening",
              tint = Color(0xFFFF5252),
              modifier = Modifier.size(40.dp),
            )
          }
          Text(
            vm.partialText.ifBlank {
              if (ui == CaptureVm.Ui.Finishing) "…" else "Listening…"
            },
            style = MaterialTheme.typography.body2,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
          )
          Footer(vm)
        }

        is CaptureVm.Ui.Done -> {
          ModeChip(vm)
          Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = "done",
            tint = Color(0xFF69F0AE),
            modifier = Modifier.size(36.dp),
          )
          Text(
            ui.text,
            style = MaterialTheme.typography.body2,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 4.dp),
          )
          Text(
            "Saved — tap for another note",
            style = MaterialTheme.typography.caption2,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f),
          )
          ExitRow(vm)
        }

        is CaptureVm.Ui.Failed -> {
          ModeChip(vm)
          Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "failed",
            tint = Color(0xFFFF8A80),
            modifier = Modifier.size(36.dp),
          )
          Text(
            ui.reason,
            style = MaterialTheme.typography.body2,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 4.dp),
          )
          Text(
            "Tap to retry",
            style = MaterialTheme.typography.caption2,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f),
          )
          ExitRow(vm)
        }
      }
    }
  }

  // Keep the screen awake only while a session is live; no brightness changes, no
  // unnecessary animation (Prompt.md phase 11).
  val keepAwake = vm.ui == CaptureVm.Ui.Listening || vm.ui == CaptureVm.Ui.Finishing
  DisposableEffect(keepAwake) {
    val activity = context as? android.app.Activity
    if (keepAwake) {
      activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    onDispose {
      if (keepAwake) {
        activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      }
    }
  }
}

@Composable
private fun ExitRow(vm: CaptureVm) {
  Text(
    text = "✕ Exit",
    style = MaterialTheme.typography.caption2,
    color = MaterialTheme.colors.primaryVariant,
    modifier = Modifier
      .padding(top = 6.dp)
      .clickable { vm.exit() }
      .padding(horizontal = 10.dp, vertical = 4.dp),
  )
}

@Composable
private fun ListeningHeader(vm: CaptureVm) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    ModeChip(vm)
    val secs = (vm.elapsedMs / 1000).toInt()
    val max = vm.maxDurationSeconds()
    Text(
      "%d:%02d / %d:%02d".format(secs / 60, secs % 60, max / 60, max % 60),
      style = MaterialTheme.typography.caption1,
      color = MaterialTheme.colors.onSurface.copy(alpha = 0.75f),
    )
  }
}

@Composable
private fun ModeChip(vm: CaptureVm) {
  val mode = vm.mode ?: return
  // Both modes are calm/neutral colors: the recognition mode is information, never an alarm.
  val (label, color) = when (mode) {
    dev.tberghuis.voicememos.note.RecognitionMode.ON_DEVICE ->
      "ON-DEVICE" to Color(0xFF80CBC4)

    dev.tberghuis.voicememos.note.RecognitionMode.SYSTEM_FALLBACK ->
      "BUILT-IN" to Color(0xFF90A4AE)
  }
  Text(
    text = label,
    style = MaterialTheme.typography.caption2,
    color = color,
    modifier = Modifier
      .padding(bottom = 4.dp)
      .background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
      .padding(horizontal = 8.dp, vertical = 2.dp),
  )
  vm.modeNotice?.let {
    Text(
      it,
      style = MaterialTheme.typography.caption2,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f),
      modifier = Modifier.fillMaxWidth(),
      textAlign = TextAlign.Center,
    )
  }
}

@Composable
private fun Footer(vm: CaptureVm) {
  if (vm.pendingCount > 0) {
    Text(
      "Queued for phone: ${vm.pendingCount}",
      style = MaterialTheme.typography.caption2,
      color = MaterialTheme.colors.primaryVariant,
      modifier = Modifier.padding(top = 6.dp),
    )
  }
}

private fun hasMicPermission(context: android.content.Context) =
  context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
    PackageManager.PERMISSION_GRANTED
