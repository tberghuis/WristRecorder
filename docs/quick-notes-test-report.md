# Quick Notes — test report (2026-11-25)

Legend per Prompt.md §12: ✅ tested successfully · ❌ tested unsuccessfully ·
🔲 not tested (hardware/credentials unavailable).

No emulator was used for anything. Hardware testing took place 2026-11-30 on the real
Galaxy Watch6 Classic + paired Samsung phone. **End-to-end capture → text transfer →
phone storage verified working** (6 notes, all acked). Bugs found & fixed during the run:
missing `VIBRATE` permission (wear) and capability-cache empty blocking delivery —
resolved by the NodeClient fallback (`a02006f`). Remaining 🔲 items await the double-press
shortcut configuration, in-app Telegram credentials, and a deliberate duplicate injection.

## Build & static verification (this machine)

| # | Item | Result | Evidence |
|---|------|--------|----------|
| 1 | `:diagnostic:assembleDebug` builds | ✅ | `diagnostic/build/outputs/apk/debug/diagnostic-debug.apk` (6.7 MB) |
| 2 | `:wear:assembleDebug` builds | ✅ | `wear/build/outputs/apk/debug/wear-debug.apk` |
| 3 | `:mobile:assembleDebug` builds | ✅ | `mobile/build/outputs/apk/debug/mobile-debug.apk` |
| 4 | APK identity: package `dev.zraken.quicknotes(.debug)`, label "Quick Notes" | ✅ | `aapt dump badging` |
| 5 | No audio code paths remain in either app | ✅ | `AudioController`, `MediaRecorder`, `AudioRecord`, `ChannelClient` receive, zip/WAV writers deleted; grep confirms zero references in `wear/src` + `mobile/src` |
| 6 | SpeechRecognizer API usage matches platform (API 33–37 signature drift handled) | ✅ | compileSdk-37 stubs inspected (`javap`); RecognitionSupport callback handled via version-agnostic dynamic proxy — **verified at runtime on API 36 device** (proxy received `onSupportResult` + one `onError(14)` from the framework's other overload shape) |

## Hardware tests — Galaxy Watch6 Classic (SM-R965U, Android 16 / API 36 / Wear OS 6) — 2026-11-30

Phase 0 diagnostic ran on the actual watch. Key findings:

- `SpeechRecognizer.isRecognitionAvailable` = **true**; provider discovered:
  `com.google.android.tts / GoogleTTSRecognitionService` (+ honeyboard remote-input).
- `SpeechRecognizer.isOnDeviceRecognitionAvailable` = **false** → the dedicated on-device
  API is NOT available on this watch. **Do not claim on-device support.**
- `checkRecognitionSupport` (system path): `supportedOnDeviceLanguages` lists 14 locales;
  `installedOnDeviceLanguages = [en-US]`; `onlineLanguages = []`; nothing pending.
- `createSpeechRecognizer` initializes cleanly; live test succeeded (see #2/#3/#4 below).

Per Prompt.md checklist:

| # | Test | Result |
|---|------|--------|
| 1 | On-device recognition availability on Watch6 (`isOnDeviceRecognitionAvailable`) | ✅ tested — **returns false** (no dedicated on-device recognizer); system path has en-US offline language pack installed |
| 2 | Standard system recognition availability | ✅ tested — true; live session succeeded |
| 3 | Actual watch microphone capture | ✅ tested — `onBeginningOfSpeech` fired; RMS trace -2…+10 dB during speech |
| 4 | Transcription accuracy | ✅ tested — final: "hello what is my name I am checking first thing in the morning" @ confidence 0.972, with live partials and natural end-of-speech |
| 5 | 15-second timeout fires & session cancels cleanly | ✅ tested — offline diagnostic session exceeded timeout and still finalized from partials (17:47 run); wear-app hard-timeout path not separately timed |
| 6 | Early stop on end-of-speech | ✅ tested — 6 wear-app notes finalized ~1–3 s after the speaker stopped, well under 15 s |
| 7 | No audio files created on watch (`run-as … ls files/`) | ✅ tested — app data contains only `quicknotes_outbox.jsonl`, DataStore, WorkManager db; zero media files |
| 8 | No audio transferred to phone | ✅ tested — all traffic was `/note` + `/note-ack` messages; no ChannelClient usage anywhere |
| 9 | Text-only transfer payload correctness | ✅ tested — phone rows contain id, text, ISO-8601-with-offset, mode, language |
| 10 | Offline capture (radios off) + delivery after reconnect | ✅ partially — offline *recognition* proven (airplane-mode diagnostic, 0.96 conf); offline *queueing → delivery-on-reconnect* not stress-tested (delivery worked whenever link was up; first send took ~18 s via WorkManager retry, then ~1 s) |
| 11 | Fallback behavior + visible mode notice | ✅ tested — mode labeled SYSTEM_FALLBACK in payload and UI; honest (dedicated on-device API unavailable on this watch) |
| 12 | Phone disconnect/reconnect, outbox drain, acks | ✅ tested — 6/6 notes acked (`remaining=0`); note stuck during WiFi outage and drained on return |
| 13 | Duplicate prevention (same note id twice) | ✅ tested — replayed a delivered note id through the watch outbox; phone logged `inserted=false (dedupe)`, DB row count unchanged, and the phone still acked so the watch drained |
| 14 | Timestamps: capture-time with offset preserved; phone-local display | ✅ tested — `2026-11-30T19:21:11.919-05:00` stored verbatim, displayed phone-local |
| 15 | Telegram topic delivery (`message_thread_id`) | ✅ tested 2026-12-01 — notes delivered into the forum topic; downstream OpenClaw agent receives them via bot-to-bot mode (enabled on BOTH bots — empirically required despite docs stating one suffices), trailing `/note@openclaw_bot` mention, and OpenClaw `groupAllowFrom` containing the Quick Notes bot's numeric user ID |
| 16 | Samsung Notes sharing | 🔲 — needs real Samsung phone; no silent-insert claim made |
| 17 | Home-button double-press launch → immediate listening | 🔲 — configure per setup §4 |
| 18 | Microphone + notification permission flows | ✅ tested — RECORD_AUDIO + VIBRATE granted via `install -g`; recognition sessions ran; permission-denied path coded but not exercised |

## Code-level behaviors implemented for the above (for the record)

- Independent timeout: Handler `postDelayed(maxDuration)` → `stopListening()` + 2.5 s grace
  → fall back to last partial text, never an empty note (`RecognitionEngine.kt`).
- Early stop: `onEndOfSpeech` → 3 s grace for final results (`stopOnEndOfSpeech` setting).
- Error mapping: no-speech, network, busy, permission, language, empty-result each produce
  a distinct user-visible failure message.
- Lifecycle: `ON_STOP` ⇒ `engine.cancel()` + `stopAll()`; recognizer `destroy()` on every
  terminal path; `sessionToken` invalidates stale callbacks; `isSessionActive` prevents
  duplicate sessions.
- Delivery: ack-gated outbox (`quicknotes_outbox.jsonl`), WorkManager backoff retry,
  `onPeerConnected` flush, boot flush, phone-side dedupe by `note.id` (SQLite PK), always-ack
  so the watch never spins on an already-stored duplicate.

## Known limitations

1. **Nothing hardware-dependent is verified yet** — this is the top item until the watch is
   attached (Prompt.md forbids claiming on-device support without a real-watch test).
2. Debug APK sizes are large (unminified Compose). Release builds should be used once the
   watch-side minify config is re-verified (upstream noted R8 resource shrinking breaks the
   capability client; `isShrinkResources=false` retained).
3. Samsung Notes "delivery" is a manual share action; silent insertion does not exist in
   public APIs and is not claimed.
4. If the watch's system recognition provider is a cloud-backed service, fallback mode may
   send audio to that provider — the UI labels this explicitly (FALLBACK chip + notice), and
   the setting can disable it. The actual provider on the Watch6 is unknown until diagnostic #2.
5. Watch outbox has no size cap beyond app data; extremely long offline periods will queue
   text indefinitely (small — text only).
6. Single-watch assumption carried from upstream (mobile dedupes on note id regardless of
   source device; `source` column reserved for multi-watch).
7. Room was not used (documented deviation; framework SQLite chosen for toolchain safety).
8. Telegram thread-id parsing expects a numeric topic id; forum links of the form
   `t.me/<chat>/<thread>/<msg>` require the thread component.
