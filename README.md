# Quick Notes (fork of Wrist Recorder)

> **This branch (`feature/quick-notes`) is a modified fork of
> [tberghuis/WristRecorder](https://github.com/tberghuis/WristRecorder) (MIT, © 2022 Thomas
> Berghuis) that replaces audio recording with Pebble Index 01-style voice-to-text capture
> for the Samsung Galaxy Watch6 Classic:** double-press Home → speak up to 15 s → the
> recognized **text** (never audio) lands in the phone companion and your enabled
> destinations (built-in notes / Telegram / Samsung Notes share).
>
> Start here: [docs/quick-notes-changes.md](docs/quick-notes-changes.md) ·
> [docs/quick-notes-setup.md](docs/quick-notes-setup.md) ·
> [docs/quick-notes-test-report.md](docs/quick-notes-test-report.md) ·
> [Prompt.md](../Prompt.md)
>
> The original WristRecorder audio features below are **removed on this branch** and remain
> available on the `master`/upstream history.

---

# Wrist Recorder (original)
Wrist Recorder is an open source audio recording app for WearOS.

Features:
* Record and playback audio.
* "Record" and "End Recording" can be initiated with the physical watch button (STEM1).
* Companion phone app to download recordings from watch.

<a href='https://play.google.com/store/apps/details?id=dev.tberghuis.wristrecorder'><img alt='Get it on Google Play' src='https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png' width="200"/></a>

## screenshots
<img alt='screenshot home' src='https://github.com/tberghuis/WristRecorder/raw/master/assets/white-background-Screenshot_20221001_062314.png' width="200"/> <img alt='screenshot list' src='https://github.com/tberghuis/WristRecorder/raw/master/assets/white-background-Screenshot_20221001_062731.png' width="200"/> <img alt='screenshot detail' src='https://github.com/tberghuis/WristRecorder/raw/master/assets/white-background-Screenshot_20221001_062755.png' width="200"/>

<img alt='screenshot phone companion app' src='https://github.com/tberghuis/WristRecorder/raw/master/assets/mobile-screenshot.png' width="200"/>

## tech
Compose, Navigation, Hilt, AudioRecord, AudioTrack