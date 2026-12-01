# Quick Notes

**Speak it. It's on your phone, in your Telegram topic, and waiting for your agent —
before you've lowered your wrist.**

Quick Notes is a voice-to-text capture app for Wear OS (developed against the Samsung
Galaxy Watch6 Classic) with a companion Android app. Double-press the watch Home button,
dictate for up to 15 seconds, and the *recognized text* — never an audio file — is
delivered to your phone, stored locally with its capture timestamp, and fanned out to
your enabled destinations.

The experience is modeled on the Pebble Index 01: a dedicated, frictionless "say it and
forget it" capture loop on hardware you already wear.

## How it works

```
Watch (Wear OS)                          Phone (Android)
┌─────────────────────┐    text-only    ┌──────────────────────────┐
│ double-press Home   │   Data Layer    │ local notes DB (SQLite)  │
│ → SpeechRecognizer  │ ─── /note ───▶  │ list · search · edit     │
│   (on-device or the │ ◀── /note-ack ─ │ destinations:            │
│    watch's built-in │                 │  · Telegram (topics)     │
│    voice service)   │                 │  · Samsung Notes share   │
│ 15 s max · early    │                 │ settings · retry · dedupe│
│ stop · offline pack │                 └──────────────────────────┘
└─────────────────────┘
```

- **No audio is ever recorded to a file, stored, or transferred.** Recognition happens on
  the watch; only text crosses to the phone.
- On-device recognition is attempted first via the dedicated API; where unavailable
  (e.g. Wear OS 6 on the Watch6 Classic), the watch's built-in voice service is used and
  labeled **Built-in** — verified to transcribe with Wi-Fi, Bluetooth and LTE all off via
  the installed offline language pack.
- Notes queue durably on the watch until the phone acknowledges them; the phone
  deduplicates by note id and retries destination delivery with backoff.

## Documentation

| Document | Purpose |
|---|---|
| [docs/quick-notes-setup.md](docs/quick-notes-setup.md) | Build, install (ADB), watch/phone/Telegram configuration, double-press shortcut, OpenClaw bot-to-bot recipe |
| [docs/quick-notes-changes.md](docs/quick-notes-changes.md) | What changed relative to the upstream project and why |
| [docs/quick-notes-test-report.md](docs/quick-notes-test-report.md) | Real-hardware test matrix with honest verified/unverified status |
| [docs/quick-notes-inspection.md](docs/quick-notes-inspection.md) | Architectural inspection of the starting codebase |

## Build

```bash
./gradlew :wear:assembleDebug       # watch app      -> wear/build/outputs/apk/debug/
./gradlew :mobile:assembleDebug     # phone app      -> mobile/build/outputs/apk/debug/
./gradlew :diagnostic:assembleDebug # recognition diagnostic -> diagnostic/build/outputs/apk/debug/
```

Requires JDK 17 and an Android SDK with platform 37 (see setup doc).

## Credits & license

This project began as a fork of
[WristRecorder](https://github.com/tberghuis/WristRecorder) by Thomas Berghuis — an
open-source Wear OS *audio* recorder — and its development history, MIT license and
copyright notice are preserved. **Quick Notes is now a substantially different
application**: the audio recording, storage, playback and transfer pipeline was removed
entirely and replaced with on-watch speech recognition, text-only sync, a local notes
database and destination integrations. Feature questions about Quick Notes should not be
directed to the upstream project.

SPDX-License-Identifier: MIT — see [LICENSE](LICENSE).
