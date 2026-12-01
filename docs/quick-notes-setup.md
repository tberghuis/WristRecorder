# Quick Notes — build & setup instructions (Ubuntu + Galaxy Watch6 Classic + Samsung phone)

## 0. Repository / fork status

- Upstream preserved: `git remote add upstream https://github.com/tberghuis/WristRecorder`
  (currently this is the clone's `origin`; it becomes `upstream` when the fork is set up).
- **Fork pending GitHub authentication** — this dev machine has no `gh` CLI and no stored
  GitHub credentials. To finish Prompt.md §3:
  1. Provide a GitHub personal access token (classic, `repo` scope) — the assistant should
     receive it via an env var or interactive prompt, never pasted into committed files.
  2. Fork via API:
     `curl -fsSL -X POST -H "Authorization: Bearer $GITHUB_TOKEN" -H "Accept: application/vnd.github+json" https://api.github.com/repos/tberghuis/WristRecorder/forks`
  3. Remotes:
     `git remote rename origin upstream`
     `git remote add origin ssh://git@github.com/zraken/WristRecorder.git` (or HTTPS+token)
  4. `git push -u origin feature/quick-notes` (after user confirmation).
- License: original MIT + copyright of Thomas Berghuis preserved untouched. No changes
  submitted upstream (per Prompt.md §3.8).

## 1. Build (verified on this machine)

Prereqs already present here: JDK 17 (`~/tools/jdk-17*`), Android SDK (`~/android-sdk`)
with `platforms;android-37.0` + `build-tools;37.0.0` (installed during this project),
Gradle wrapper 9.8.2 (auto-downloads).

```bash
cd WristRecorder
./gradlew :diagnostic:assembleDebug   # Phase 0 diagnostic (Milestone 2)
./gradlew :wear:assembleDebug         # Quick Notes watch app
./gradlew :mobile:assembleDebug       # Quick Notes phone companion
# optional release builds:
./gradlew :wear:assembleRelease :mobile:assembleRelease
```

Actual APK paths (debug, verified):
- `diagnostic/build/outputs/apk/debug/diagnostic-debug.apk`
- `wear/build/outputs/apk/debug/wear-debug.apk`        → package `dev.zraken.quicknotes.debug`, label "Quick Notes"
- `mobile/build/outputs/apk/debug/mobile-debug.apk`    → package `dev.zraken.quicknotes.debug`

Note: debug APKs are unminified (~7–69 MB). Release builds are the ones to distribute long-term.

## 2. Install via ADB (Ubuntu)

Watch (Galaxy Watch6 Classic): enable Developer mode on the watch
(Settings → About device → tap **Software version / Build number** 7×), then
Settings → Developer options → **USB debugging** ON.
- USB: plug the watch into the PC with a data cable → `adb devices` should list it.
- Wireless (pair once via the phone or a previous USB session):
  `adb pair <watch-ip>:<pair-port>` (enter pairing code from the watch),
  then `adb connect <watch-ip>:<port>`.

```bash
ADB=~/android-sdk/platform-tools/adb
$ADB devices -l
$ADB install -r -g diagnostic/build/outputs/apk/debug/diagnostic-debug.apk
$ADB install -r -g wear/build/outputs/apk/debug/wear-debug.apk

# phone (enable Wireless debug / USB debugging on the Samsung phone):
$ADB install -r mobile/build/outputs/apk/debug/mobile-debug.apk
```

`-g` grants runtime permissions (RECORD_AUDIO) up front; without it the watch prompts on
first launch.

## 3. Phase 0 — run the recognition diagnostic on the real watch

```bash
$ADB shell am start -n dev.zraken.quicknotes.diagnostic/.DiagnosticActivity
# static report prints automatically; tap 'on-dev' then speak, tap 'system' then speak.
# capture everything:
$ADB logcat -d -s QNDIAG | tee qndiag-$(date +%F).log
```

Send the QNDIAG log back to complete Milestone 2 verification. **Until this is done on real
hardware, no claim is made that on-device recognition works on the Watch6 Classic.**

## 4. Watch configuration (double-press Home)

Phone path: **Galaxy Wearable → Watch settings → Buttons and gestures → Double press →
Quick Notes** (choose the app from the list).
Watch path: **Settings → Buttons and gestures → Double press Home button → Quick Notes**.

Then: lock the watch normally → double-press Home → Quick Notes opens and is *already
listening* (haptic tick, red mic, "0:00 / 0:15"). Speak, pause — early stop sends it; or
hold the full 15 s. Swipe down / back to exit; the mic is released instantly.

Manual deep-link test (equiv. to the shortcut):
`$ADB shell am start -a android.intent.action.VIEW -d quicknotes://quicknotes/capture -n dev.zraken.quicknotes.debug/dev.tberghuis.voicememos.MainActivity`

## 5. Phone configuration

1. Open Quick Notes on the phone. Notes arrive automatically via the paired Data Layer
   connection (BT/WiFi); nothing to pair beyond the normal Galaxy Wearable pairing.
2. Settings → Destinations:
   - **Telegram**: create a bot via @BotFather → paste token → add the bot to your group
     (make it admin with "Send messages"; for forum groups note the topic id — send a
     message in the topic and read `message_thread_id` from getUpdates or copy the topic
     link `…/GroupId/ThreadId`) → set chat id (`-100…`) + topic id → **Test connection**.
   - **Samsung Notes**: enable to show the per-note share row; tap Share → choose Samsung
     Notes in the sheet.
3. Settings → Recognition: on-device/fallback switches, language, max duration — pushed to
   the watch on change.

## 5b. OpenClaw (or any bot) reading the notes — bot-to-bot recipe

Verified working 2026-12-01. Four ingredients, all required:

1. **BotFather mini app** (the "Open" button in the BotFather chat — NOT the classic
   button menu): enable **Bot-to-Bot Communication Mode** on BOTH the Quick Notes bot and
   the receiving bot (Telegram docs say one suffices; in practice both were needed).
2. **App setting**: Settings → Telegram → "Bot-to-bot mention" = receiving bot's username.
   Each posted note then ends with `/note@<username>` — the command mention is what makes
   Telegram deliver the bot-authored message to the other bot.
3. **Receiving bot's access list**: frameworks usually admit bot senders through the same
   allowlist as humans. For OpenClaw: put the Quick Notes bot's numeric user ID (from
   `getMe`) into `channels.telegram.groupAllowFrom` (or the group's `allowFrom`), then
   `openclaw config validate && openclaw gateway restart`.
4. **Mention requirement**: if the receiving bot's group config requires a mention
   (OpenClaw default `requireMention: true`), make sure its mention detection counts
   `@username` inside the command mention; otherwise add a plain `@<username>` to the
   message or relax the policy for that group.

Debugging: `openclaw logs --follow` — look for `telegram: bot-loop protection dropped
message` (rate guard) or silence (access list / mention gate).

## 6. Quick smoke test after install

```bash
# watch outbox content (text only — verify no audio files exist):
$ADB shell run-as dev.zraken.quicknotes.debug ls -la /data/data/dev.zraken.quicknotes.debug/files
# expect: quicknotes_outbox.jsonl (+ datastore), NO .pcm/.wav/.mp3/.aac/.zip files
```
