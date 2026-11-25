# Quick Notes — summary of changes vs upstream WristRecorder

Fork basis: `tberghuis/WristRecorder` master (611 commits, v1.16.0), MIT license preserved
unchanged. Development branch: `feature/quick-notes`. Upstream kept as the `upstream` remote
once the fork remote is configured (see docs/quick-notes-setup.md §0).

## Identity

| | upstream | Quick Notes fork |
|---|---|---|
| wear applicationId | `dev.tberghuis.wristrecorder` | `dev.zraken.quicknotes` |
| mobile applicationId | `dev.tberghuis.wristrecorder` | `dev.zraken.quicknotes` |
| app label | Wrist Recorder | Quick Notes |
| data-layer capability | `wear` | `quicknotes` (declared on BOTH watch and phone) |
| deep link | `wristrecorder://wristrecorder/toggle-recording` | `quicknotes://quicknotes/capture` |
| Kotlin namespace / package | `dev.tberghuis.voicememos` | unchanged (minimize churn) |

## What was removed (audio pipeline — Prompt.md: no audio ever)

Watch (`:wear`):
- `RecordingService`, `RecordingServiceManager` — AudioRecord PCM capture + mic FGS.
- `PlaybackService` (Media3 session), `DeleteFileService`, recording list/detail pages,
  settings page, back-override recording UX, `HomeScreen`/`HomeViewModel`.
- `UploadRecordingsWorker` + zip-over-ChannelClient (`/sendzip`) upload path.
- Manifest: foreground-service + notification permissions (recognition is activity-scoped,
  ≤15 s, so no FGS needed — the microphone also can never outlive the visible session).
- Dependencies dropped: media3 (session/exoplayer), wear-ongoing, horologist,
  accompanist-permissions (replaced with the standard permission launcher), wear-input,
  wear navigation.

Phone (`:mobile`):
- `ChannelClientListenerService`, `ProcessZipWorker` (zip receive + WAV conversion),
  `WrSimplePlayer`, all recording viewmodel-controllers/cards/screens.
- Media3 dependency.

Shared (`:common`):
- `AudioController`, `RawPcmMediaSourceFactory`, `createWavHeader`, `deleteFile`,
  recording filename `format`. Kept: `logd`. Added: `note/Models.kt` (shared Note model).

## What was added

`:diagnostic` (new module, Milestone 2 / Phase 0):
- Standalone Wear OS diagnostic APK: SDK/release/derived Wear OS version,
  `isRecognitionAvailable`, `isOnDeviceRecognitionAvailable`, enumerated
  `android.speech.RecognitionService` components, recognizer init checks,
  `checkRecognitionSupport` language lists (via a dynamic proxy so it works across the
  API 33 → 36 callback-shape changes), live 10 s on-device/system speech tests.
  All output mirrored to logcat `QNDIAG`.

`:wear` (Quick Notes capture):
- `note/RecognitionEngine.kt` — native `SpeechRecognizer` session engine:
  on-device first (`createOnDeviceSpeechRecognizer` + `EXTRA_PREFER_OFFLINE`), system
  `createSpeechRecognizer` only as an **explicitly reported** fallback (the UI shows a
  notice when fallback is in use or when an on-device failure forced a downgrade);
  independent hard timeout (default 15 s, configurable) that `stopListening()`s and then
  applies a final-result grace; early stop on `onEndOfSpeech` + grace; single-session
  guard with stale-token callback protection; recognizer `cancel()+destroy()` on every
  terminal path; no empty notes ever produced.
- `note/Models.kt` (in `:common`) — id, text, ISO-8601-with-offset capture timestamp,
  mode, language.
- `note/NoteStore.kt` — durable JSONL outbox; notes stay until the phone acks.
- `note/NoteTransport.kt` + `service/NoteDeliveryWorker.kt` — text-only `/note` messages
  to reachable `quicknotes`-capability nodes; WorkManager exponential-backoff retry;
  flush on boot, on note add, and on peer connect.
- `service/SyncService.kt` — rewritten: `/note-ack`, `/config`, `/clear-notes`.
- `viewmodels/CaptureVm.kt`, `screen/CaptureScreen.kt`, `MainActivity.kt` — launch →
  immediate listening (no button, no home screen), minimal UI (listening indicator,
  elapsed/max time, ON-DEVICE / FALLBACK chip, live partial text, success/error), subtle
  one-shot haptics on start/success/failure, keep-screen-on only during a session,
  `cancel()` on ON_STOP, auto-loop to listening after each note.

`:mobile` (Quick Notes companion):
- `WatchNotesService` — `/note` receiver: parse → **dedupe on unique id** → insert →
  always ack → enqueue delivery. No channel/audio listener exists anymore.
- `data/NotesDb.kt`, `data/NotesRepository.kt` — framework SQLite (`quicknotes.db`):
  `notes` + `deliveries` (per-destination status/attempts/error). Watch capture timestamp
  is authoritative and stored both as epoch millis and original ISO-8601-with-offset.
- `data/MobileSettings.kt` — DataStore settings incl. the bot token (private storage,
  never logged, never in source).
- `deliver/TelegramClient.kt` — Bot API via `HttpURLConnection`: `sendMessage` with
  `message_thread_id`, `getMe`/`getChat` connection test; Prompt.md message format
  ("Quick Note / date — time / blank / text").
- `deliver/DeliveryWorker.kt` — Telegram fan-out with network constraint + backoff;
  permanent (auth/config) errors mark FAILED instead of retrying forever.
- `vm/NotesVm.kt`, `vm/SettingsVm.kt`, `screen/NotesScreen.kt`, `screen/SettingsScreen.kt`,
  `MainActivity.kt` — Notes tab (chronological list, search, edit, delete, copy, share,
  delivery chips, per-note/global retry) and Settings tab (recognition prefs pushed to the
  watch via `/config`, destination toggles, Telegram test, privacy explainer, delete-all
  local data, clear watch outbox).

## Deliberate deviations (documented decisions)

1. **No Room.** Prompt.md prefers Room "if consistent with the existing project
   architecture" — upstream has *no* database and no annotation-processor setup, and the
   AGP 9 built-in-Kotlin toolchain has no wired KSP/kapt here. Framework SQLiteOpenHelper
   gives the same durability/queries with zero build risk. Swap to Room is a mechanical
   follow-up if ever desired.
2. **No new third-party dependencies at all** (Telegram uses `HttpURLConnection`).
3. **Samsung Notes is a labeled manual share action.** The public Samsung/Wear ecosystem
   has no documented silent-insert API for third-party apps; per Prompt.md we do not claim
   silent insertion and do not use UI automation.
4. **No foreground microphone service.** The session is activity-scoped and ≤15 s by design;
   this also structurally guarantees "avoid leaving the microphone active after completion
   or cancellation" (activity stop ⇒ engine cancel).
5. **Distinct capability `quicknotes`** and new message paths, so a phone/watch that still
   has the original WristRecorder cannot mix traffic with this fork.
