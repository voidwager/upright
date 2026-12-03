# Upright

An Android alarm for heavy sleepers who can do easy mental maths in their sleep. It doesn't stop until you
get out of bed and scan a code in another room, then solve a puzzle that's actually hard.

## What it does

- **Turn it off by** (per alarm): scan + one puzzle (default), scan only, or puzzles only (3).
- **Scan spots:** any barcode or QR that's already somewhere you have to walk to (toothpaste tube, cereal box),
  or a QR the app makes for you to print (saved to Pictures/Upright). Reading is offline (CameraX + ZXing).
- **Puzzles:** Medium / Hard / Brutal. Multiplication like 487 × 36, sequences (quadratic, interleaved,
  tribonacci), and a memory grid that only lights up when you tap "Show me". A wrong answer adds a puzzle.
- **Heavy-sleeper defaults:** a built-in klaxon; the alarm stream goes to max and ignores silent mode; the volume
  fades up to full over a minute; constant vibration; the screen turns on over the lock screen; Back and the
  volume keys do nothing. While you work on a puzzle the sound drops to 30%, and comes back after 20 s idle.
- **Snoozes:** 0, 1 or 2 (5 min each). Every snooze makes the next ring one step harder.
- **Awake check:** 3 min after you stop it, it rings softly. Hold the button for 2 s within a minute, or the full
  alarm comes back, harder, with no snooze.
- **Can't be dodged by rebooting:** alarms live in device-protected storage, ring before the first unlock,
  and an alarm that was ringing, snoozed or awaiting its check is re-armed at boot.

## Install

On your phone (Android 13 or newer), download `Upright-1.0.apk` from the
[latest release](https://github.com/voidwager/upright/releases/latest) and open it. Then open the app, clear
everything on its "Before you rely on it" list, add a scan spot, and run **Test in 10 s** with the phone locked
before you trust it overnight.

## Build

Needs JDK 21 and the Android SDK (API 36).

```
gradlew assembleRelease
```

Release builds are signed with the key named in the gitignored `local.properties` (`upsign.store`,
`upsign.storePassword`, `upsign.alias`, `upsign.keyPassword`); without them the build falls back to the debug key.
Every release must use the same key, or Android refuses to install it over the old one. Before shipping a new
version: bump `versionCode`/`versionName` in `app/build.gradle`, then check
`aapt2 dump badging app/build/outputs/apk/release/app-release.apk`.

## Test

`tools/emu-test.ps1` runs a full ring cycle on the `ph_phone` emulator with the **debug** build (ring with the
screen off, wrong answer, solve, awake check missed → escalation, awake check passed, scan screen, snooze,
settings screens) and prints `[PASS]`/`[FAIL]` lines plus screenshots. Debug builds shorten the awake check
to 15 s / 30 s and log puzzle answers; neither is in release builds.

The emulator has no real camera, so **barcode scanning is only verifiable on a phone** (not yet tested on one).

`tools/klaxon.py` regenerates the alarm sound.
