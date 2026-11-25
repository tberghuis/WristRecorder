package dev.tberghuis.voicememos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.wear.compose.material.MaterialTheme
import dev.tberghuis.voicememos.common.logd
import dev.tberghuis.voicememos.screen.CaptureRoot

/**
 * Quick Notes: launched from the launcher, the Home-button double-press shortcut, or
 * `quicknotes://quicknotes/capture` — every entry point goes straight into the capture
 * screen, which starts listening immediately. There is no home screen and no button
 * to press (Prompt.md phases 1 and 6).
 */
class MainActivity : ComponentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)
    logd("onCreate intent data ${intent?.data}")
    setContent {
      MaterialTheme {
        CaptureRoot()
      }
    }
  }
}
