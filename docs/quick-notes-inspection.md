# Quick Notes — Phase 0 inspection of upstream WristRecorder

Inspection of the forked codebase (upstream `tberghuis/WristRecorder`, master @ 611 commits,
versionName 1.16.0) before implementing the "Wrist Recorder Quick Notes" modifications from
`Prompt.md`.

## 1. Gradle configuration

- **Wrapper:** Gradle 9.8.2 (`gradle/wrapper/gradle-wrapper.properties`).
- **Root `settings.gradle`:** modules `:mobile`, `:wear`, `:common`; repos = google + mavenCentral
  (`FAIL_ON_PROJECT_REPOS`). Uses `foojay-resolver-convention` 0.10.0 toolchain resolver.
- **Version catalog** `gradle/libs.versions.toml`:
  - AGP **9.5.0**, Kotlin **2.4.21** (compose compiler plugin `org.jetbrains.kotlin.plugin.compose`).
    Note: `org.jetbrains.kotlin.android` is *not* applied anywhere — AGP 9's built-in Kotlin support
    compiles the Kotlin sources. Any annotation-processor choice (Room) must work with that.
  - Compose BOM 2026.09.00, Wear Compose material & material3 1.7.1, `compose-navigation` (wear) 1.7.1,
    activity-compose 1.13.0, lifecycle 2.11.0, accompanist-permissions 0.37.3,
    play-services-wearable **20.0.1**, coroutines-play-services 1.11.0, WorkManager 2.12.0,
    DataStore-preferences 1.3.0, Media3 1.11.1 (exoplayer+session), wear-ongoing 1.1.0,
    horologist-compose-layout 0.7.15, core-splashscreen 1.2.0, wear-input 1.2.0.
- **Toolchain:** `jvmToolchain(17)` in `:wear`/`:mobile`; source/target 11 in `:mobile`/`:common`, 17 in `:wear`.
- **Build types:** both app modules have `debug { applicationIdSuffix = ".debug" }` (with a distinct
  debug launcher icon) and release with R8 minify (`:wear` release keeps `isShrinkResources = false`
  deliberately — resource shrinking broke the Wearable capability client).

## 2. Module layout & application IDs

| module   | type      | namespace                     | applicationId                  | minSdk | targetSdk | version |
|----------|-----------|-------------------------------|--------------------------------|--------|-----------|---------|
| `:wear`  | app       | `dev.tberghuis.voicememos`    | `dev.tberghuis.wristrecorder`  | 28     | 36        | 35 / 1.16.0-wear |
| `:mobile`| app       | `dev.tberghuis.voicememos`    | `dev.tberghuis.wristrecorder`  | 31     | 36        | 10035 / 1.16.0-mobile |
| `:common`| library   | `dev.tberghuis.voicememos.common` | —                | 28     | —         | — |

## 3. Wear OS application architecture

- `MainActivity` (ComponentActivity, `launchMode=singleTop`, splashscreen): Compose `WearApp()` =
  `SwipeDismissableNavHost`, start destination `home`, second route `recording_detail/{file}`.
- `HomeScreen`: 3-page `HorizontalPager` — page 0 `RecordingPage` (big record/stop UI), page 1
  `RecordingList`, page 2 `SettingsPage`.
- **Recording pipeline:** `RecordingService` (`LifecycleService`, foreground type `microphone`) +
  `common/AudioController` (`AudioRecord`, PCM 8 kHz mono 16-bit) writing `wristrecorder_<ts>.pcm`
  files into internal `filesDir`. `RecordingServiceManager` bind-connects the UI to the service;
  `isRecordingFlow` drives UI state. Uses `androidx.wear.ongoing.OngoingActivity` for the
  ongoing-activity chip ("REC mm:ss").
- **Upload:** `SyncService` (WearableListenerService, paths `/upload-recordings`, `/delete-all-watch`)
  enqueues `UploadRecordingsWorker`, which zips all `wristrecorder_*` files and streams them over
  `ChannelClient` path `/sendzip`.
- **Playback:** `PlaybackService` (Media3 `MediaSessionService`) + `RawPcmMediaSourceFactory`.
- Persistence: plain files in `filesDir`; `SettingsRepository` on DataStore-preferences.
- WorkManager is initialised on-demand (`tools:node="remove"` for the startup initializer).

## 4. Mobile companion architecture

- `MainActivity` + Compose Material3 (`screen/MobileScreen.kt`), `MobileViewModel` with
  `MoveRecordingsVmc`/`PrivateRecordingsVmc`/`SharedRecordingsVmc`, `WrSimplePlayer` (Media3).
- `ChannelClientListenerService` (WearableListenerService, CHANNEL_EVENT on `/sendzip`): receives the
  zip to `filesDir/recordings.zip`, then `ProcessZipWorker` unzips → converts PCM→WAV
  (`common/createWavHeader.kt`) into `Music/Recordings/WristRecorder` via MediaStore, and broadcasts
  internal `ProcessZipResult` to refresh the UI.
- `MobileViewModel` sends `/upload-recordings` & `/delete-all-watch` to all reachable nodes with
  capability `wear`, listens on `/snackbar`.
- No database at all — recordings live on disk only. No `INTERNET` permission in the manifest.
- Storage paths: `WR_RELATIVE_PATH = Music/Recordings/WristRecorder`.

## 5. Wear OS Data Layer usage

- Capability `wear` declared via `res/values/wear.xml` `android_wear_capabilities`.
- `MessageClient` paths: phone→watch `/upload-recordings`, `/delete-all-watch`; watch→phone `/snackbar`.
- `ChannelClient` path: watch→phone `/sendzip` (bulk audio file stream).
- Node id of the sender is passed in the message payload (watch replies to that specific node).
- Standalone watch app: `com.google.android.wearable.standalone = true`.

## 6. Permissions & manifests

- **Wear:** `FOREGROUND_SERVICE(_MICROPHONE/_MEDIA_PLAYBACK)`, `POST_NOTIFICATIONS`, `RECORD_AUDIO`,
  `android.hardware.type.watch` feature, `uses-library com.google.android.wearable`.
  No `INTERNET` permission (none needed for local audio), no `<queries>`.
- **Mobile:** no permissions declared at all (MediaStore scoped storage; WorkManager notifications
  presumably not critical on API 31+ target for expedited workers... actually expedited workers do
  need a notification channel; upstream relies on defaults).

## 7. Button & deep-link handling

- Deep link: scheme/host `wristrecorder://` — `MainActivity` handles
  `wristrecorder://wristrecorder/toggle-recording` (onCreate + onNewIntent) → `vm.toggleRecording()`.
  Branches `00x-start-recording-deeplink` in upstream history show this is how external triggers start
  recording; the watch's STEM/double-press shortcut can launch this URL via Samsung's button settings.
- Back-button override composable (`composables/BackButtonOverride.kt`) is used on page 0 of the pager
  to stop recording instead of exiting (Galaxy stem/back handling — see upstream `dev-galaxy-stem`).
- No `KeyEvent`/`wear-input` interception in the release path; `wear-input` dep exists for button events.

## 8. Licensing & third-party dependencies

- MIT License, Copyright (c) 2022 Thomas Berghuis — must be preserved (done; untouched).
- All deps are AndroidX / Google / JetBrains OSS, all permissively licensed.

## 9. Planned Quick Notes changes (mapping to Prompt.md)

| Prompt phase | Change |
|---|---|
| Identity | applicationId → `dev.zraken.quicknotes` (keep namespace to minimize churn); app label "Quick Notes"; new capability `quicknotes` and message paths `/note`, `/note-ack`, `/note-delete-ok` so the fork cannot cross-talk with the original WristRecorder |
| P0 diagnostics | new self-contained `:diagnostic` Wear module (plain-View UI, no deps beyond AndroidX core) reporting SDK/Wear version, recognition availability, provider component, language support, live test result |
| P1 watch | replace RecordingService flow in `:wear` with `SpeechRecognizer` session started immediately on launch; 15 s independent timeout; early stop on onEndOfSpeech; on-device preferred / system fallback (mode reported to UI and in payload) |
| P2 transfer | text-only message payload (JSON: id, text, ts UTC ISO with offset, mode, language); watch-side outbox persisted (DataStore/file); ack + WorkManager retry; dedupe by note id |
| P3 phone | Room DB `notes` table; Quick Notes list/search/edit/delete/copy; delivery status per destination; capture timestamp authoritative |
| P4 destinations | Telegram Bot API `sendMessage` w/ `message_thread_id` (HttpURLConnection — no new HTTP dep); "Share to Samsung Notes" via `ACTION_SEND` chooser (honest: no verified silent API) |
| P5 settings | DataStore-backed settings screen: recognition prefs, destinations, privacy, delete-local-data |
| P6 button | launcher intent starts recognition immediately; document Galaxy Wearable → Watch settings → Buttons and gestures → Double press; verify via `adb` after hardware test |
