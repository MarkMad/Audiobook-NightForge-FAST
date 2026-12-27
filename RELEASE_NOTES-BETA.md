**Download APK (beta test build):** [NightForge-FAST-v1.2.1-beta7.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.2.1-beta7/NightForge-FAST-v1.2.1-beta7.apk) — 57 MB · arm64 · Android 10+

---

# NightForge FAST v1.2.1-beta7 — test build

**New: full-screen read-along.** Requested in the r/tts comments on the launch post
("Can I get the text on full screen by any chance?").

Live listening already had an inline **Read along** text box on the book page. Next
to it there is now a **Full screen** button that opens an immersive reader:

- The chapter text fills the whole display; status/navigation bars are hidden
  (swipe from an edge to peek at them) and the screen stays awake.
- The sentence being heard is highlighted and followed automatically — it stays
  in the upper part of the screen as playback moves on, including when the next
  chapter starts.
- Tap any sentence to jump playback to it.
- Text size: **A− / A+** (18–30 sp, default 22 sp; kept across rotation).
- Bottom controls: sentence position/time, previous/next sentence, play/pause,
  previous/next chapter.
- **X** or the system back gesture leaves full screen and returns to the book
  page; listening keeps playing. If listening is stopped from elsewhere, the
  full-screen view closes itself.
- Works in all four interface languages (English, हिन्दी, Français, Español).

### What else is in this build

Everything from stable **v1.2.0** (and `v1.2.0-beta6`): 8 voices in English / Hindi /
French / Spanish, live listening with read-along, natural pauses + sentence-start
pitch easing, Android system TTS engine, single-file `.m4b` + chapter exports,
Markdown import, GitHub issue #1 fixes, Back button with confirmation.

Installs **alongside** stable NightForge FAST as "NightForge FAST Beta"
(`com.forge.nightforgefast.beta`); the stable app and its library are untouched.

## What to test

1. Open a book → **Listen now** (or resume) → tap **Full screen** next to Read along.
2. Let it play through several sentences (ideally a longer chapter): does the
   highlight follow the voice and does the page scroll to keep it in view?
3. Tap a sentence further down the page — does playback jump there?
4. Try **A− / A+**, pause/play, previous/next sentence, previous/next chapter.
5. Press **X** or the system back gesture: back on the book page, with listening
   still running and the status/navigation bars restored.
6. Let a chapter end while full screen is open — does it continue into the next
   chapter properly?
7. Any layout/inset issues on your device (cutouts, gesture nav, tablets, landscape)
   — tell us the device, Android version and what happened.

Source: https://github.com/kingfish600/Audiobook-NightForge-FAST
