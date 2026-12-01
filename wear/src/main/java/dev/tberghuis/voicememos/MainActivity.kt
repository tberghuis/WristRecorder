package dev.tberghuis.voicememos

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.wear.compose.material.MaterialTheme
import dev.tberghuis.voicememos.common.logd
import dev.tberghuis.voicememos.screen.CaptureRoot
import dev.tberghuis.voicememos.viewmodels.CaptureVm

/**
 * Quick Notes: launched from the launcher, the Home-button double-press shortcut, or
 * `quicknotes://quicknotes/capture` — every entry point goes straight into listening.
 * A re-launch while the app is still alive (onNewIntent) also counts as "fresh": it
 * starts a new session instead of resuming the idle one. There is no home screen and
 * no button to press (Prompt.md phases 1 and 6).
 */
class MainActivity : ComponentActivity() {

  private val vm: CaptureVm by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)
    logd("onCreate intent data ${intent?.data}")
    setContent {
      MaterialTheme {
        CaptureRoot(vm)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    logd("onNewIntent data ${intent.data} — fresh launch semantics")
    vm.freshLaunch(hasMicPermission())
  }

  private fun hasMicPermission(): Boolean =
    checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}
