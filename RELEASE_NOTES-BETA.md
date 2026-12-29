**Download APK (beta test build):** [NightForge-FAST-v1.2.2-beta8.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.2.2-beta8/NightForge-FAST-v1.2.2-beta8.apk) — 60 MB · arm64 · Android 10+

---

# NightForge FAST v1.2.2-beta8 — test build

This beta fixes the four open requests from **bi4key** (GitHub issues **#2, #3, #4, #5**).
Issue #1 was fixed earlier (v1.2.0/v1.2.1). Stable **v1.2.1** is unchanged; this build installs
**alongside** it as "NightForge FAST Beta" (`com.forge.nightforgefast.beta`).

## 1. Notification controls while playing (#3)

Live listening and forged-audiobook playback now show an ongoing media notification with the same
transport buttons as the read-along screen:

**previous chapter · previous sentence / rewind 15 s · play/pause · next sentence / forward 15 s · next chapter**

- Works while the app is in the foreground, in the background, or on the lock screen; the playback
  runs in a `mediaPlayback` foreground service, so it keeps going when you switch apps.
- Live listening: buttons move between sentences and chapters; the notification shows
  `Chapter title · Sentence 12 of 143 · 1:40`.
- Forged playback (tap a chapter row): buttons change chapter, seek ±15 s inside the chapter, and
  the system media player gets a progress bar you can drag; the notification shows
  `Chapter title · 0:12 / 4:35`.
- Controls also appear in Android 13+ Quick Settings / media player, and headset/Bluetooth
  play-pause / next / previous / rewind / forward / stop keys work.
- Pause keeps the notification so you can resume; **Stop** (or swiping the system media player away,
  or the app's own Stop / X) stops playback and removes it.
- On Android 13+ the compact media card shows previous / play-pause / next; rewind and forward appear
  when expanded. On Android 10–12 the notification itself has the five buttons.

## 2. "Listen" is now a prominent box with three clear choices (#5)

The book page was reorganised. Directly under the title is an accent-highlighted **Listen** box with
three obvious actions (all with a one-line explanation):

1. **Listen audiobook** — live audio in the app, no file needed (becomes **Resume · Chapter N · m:ss**
   plus **Start from the beginning** when you have a saved position).
2. **Listen & Read** — starts live audio and opens the full-screen read-along reader right away, so
   you see the text immediately instead of having to find the toggle after starting.
3. **Make audiobook (to file)** — starts forging; shows progress/queued/complete states
   (progress, Stop and exports are in the **Audiobook file** section below).

**Voice & speed** (language, voice, preview, speed slider) is now its own card, so the listen options
are no longer buried under the voice picker. The **Audiobook file** card keeps the forge button,
progress, Queue/Stop, export destination, chapter `.m4a` export and single-file `.m4b` export exactly
as before. Chapters are listed at the bottom; the existing Back confirmation still protects a
running forge/listen.

## 3. Default audiobook language & voice on startup (#4)

Settings has a new **Default audiobook language & voice** card (right after App language):

- Pick a language and one of its voices; this becomes the default for **new imports** and for books
  that are still on the stock English default (`af_heart`) — applied at startup and immediately when
  you change it, so you no longer have to re-pick the language on every book.
- A voice you explicitly pick on a book's own page stays pinned, even if it is `af_heart`; other
  explicit choices (Hindi/French/Spanish/etc.) are never overwritten.
- **Apply to all books** sets every existing book to the current default and reports how many were
  updated (a book that is forging right now keeps its voice until that run finishes).
- Default persists across restarts; changes to an already-forged chapter's audio are not re-rendered
  (same as changing a book's voice today).

## 4. Model #2: Mesmer's fast English voice, benchmarked and added (#2)

Issue #2 pointed at the MesmerTools TTS benchmark. We downloaded their Apache-2.0 artifacts and
measured them against our bundled Paradee-8M-v1.3 int8 on 8 English sentences (host CPU, 1 thread,
UTMOS22-strong):

| Model | Size | RTF (1 thread) | UTMOS mean |
|---|---|---|---|
| Mesmer/Paradee **v2f_lite** | 2.64 MB | 0.002 (~500× realtime) | **4.454** |
| Mesmer/Paradee v2f | 3.42 MB | 0.003 | 4.421 |
| Mesmer/Paradee v2g | 2.32 MB | 0.002 | 4.363 |
| Our Paradee-8M-v1.3 int8 (8 voices) | 8.46 MB | 0.014 | 4.400 |

- **New English voice `heart_fast`** (2.6 MB, label *US female · Heart v2 (fast)*, model
  *Paradee v2f_lite (fast)*): ~6× faster than our current model in the desktop benchmark, UTMOS
  equal/slightly better on this sample, and it uses the same phoneme vocabulary and `input_ids`+`speed`
  interface. It is a **fifth English voice** (9 voices total: 5 English + 2 Hindi + 1 French +
  1 Spanish); the existing 8 voices and all four languages are unchanged.
- It works everywhere the other voices do: **Preview**, live **Listen / Listen & Read**, forged
  chapters, the **default voice** picker, and the Android system TTS engine (now 9 voices).
- Not integrated: Mesmer's 578 kB **Heart v4** and the nine **Phonon-31m-en** voices — these are
  `.pdn` weights for a WASM-only engine (`pdn`), not ONNX, so Android-native use would need that
  engine ported or a WebView; the ONNX v2f/v2g path needed none of that. Credits: Paradee by Sahil
  Mahendrakar / Kokoro-82M by hexgrad; v2f_lite & benchmark by MesmerTools (all Apache-2.0).
- Benchmark clips for your own ears: `mesmer-bench/clips/` in the workspace (not shipped in the APK).

## What to test

1. **Notification controls**: book → *Listen audiobook* → press Home → pull down Quick Settings /
   notification shade: previous chapter, play/pause, next chapter; expand for previous/next sentence.
   Pause, resume, skip sentences/chapters, then Stop or swipe the media player away.
2. Tap a **forged chapter row** → same controls: next/previous chapter, rewind/forward 15 s, pause/play,
   drag the progress bar (Android 13+), Stop. Lock the screen / switch apps and confirm playback and
   controls keep working.
3. **Listen box**: from a book page, *Listen audiobook* (and *Resume* if you have a saved position),
   *Listen & Read* (should land in full-screen read-along with audio already playing), and
   *Make audiobook (to file)* on a new/partially forged book; check the progress/queued/complete
   states and that the Audiobook file section still exports `.m4a` chapters and `.m4b`.
4. **Default voice**: Settings → Default audiobook language & voice → pick हिन्दी / Français / Español
   (or `heart_fast`) → existing stock books adopt it; pick a voice on a book page and confirm it stays
   pinned when you change the default; use **Apply to all books**; restart the app and check it persisted.
5. **heart_fast**: book → Voice → `heart_fast` → Preview, live Listen, and forge a chapter (or a tiny
   new TXT) — should be clearly faster; compare with `af_heart` on the same text.
6. Regression: all existing voices (English/Hindi/French/Spanish), read-along (inline + full screen),
   export, Back confirmation, and the four interface languages.

Source: https://github.com/kingfish600/Audiobook-NightForge-FAST
