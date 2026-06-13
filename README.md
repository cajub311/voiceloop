# VoiceLoop 🎙️

**Talk instead of type.** Tap the mic once, then have a fully hands-free conversation with Claude. Your words are transcribed, sent to Anthropic, and the reply is read back out loud. Perfect for walking, driving, cooking, or when you just don't want to type.

Single-file web app + an optional native Android wrapper. No build step for the web app. No backend. Installs as a PWA.

## Features

- **Always-on voice loop** — one tap to start the mic, then talk naturally. Use voice commands to control everything.
- **Voice commands** (say these anytime):
  - “send now” — sends your dictation to Claude and gets a reply
  - **“text Mom saying I'm running late”** — composes a message and opens your texting app (in the Android app build it sends directly after you confirm with **“yes, send it”**)
  - **“tell Dave I'll call him tonight”** — same, no “saying” needed
  - **“read my messages”** — reads your recent texts aloud (Android app build)
  - **“share that”** — shares the last reply to any app via the system share sheet
  - “stop now” — stops the AI from speaking / cancels
  - “read now” — replays the last reply
  - “scratch that” — clears what you just said, keep going
  - “new chat” — starts fresh
- **Connect to other apps** — send by **SMS, WhatsApp, email, or the share sheet** (pick your default in Settings → Connect apps). Add `…on whatsapp` / `…by email` to any message to override.
- **Receive shared text** — share text from any Android app *into* VoiceLoop and it gets read aloud (Web Share Target).
- **Keep screen awake** — holds a wake lock so the loop keeps running while you're listening.
- **Type instead of talk** — tap ⌨︎ for a text bar (auto-appears when there's no mic or no speech support, e.g. Firefox). Typed “text Mom saying hi” works too.
- **One-tap install** — an ⬇ Install button appears when the browser allows it; no digging through menus.
- **Conversation memory** — your chat is restored when you reopen the app (“new chat” clears it).
- **Auto-send on pause** (optional) — great for quick back-and-forth
- **Short spoken replies mode** — keeps answers conversational and brief (perfect for TTS)
- **Any voice + speed** in settings (uses your device's system voices)
- **Fully private** — your API key and conversation live only on your device. No server in the middle.
- **Installable PWA** — real manifest + service worker, offline app shell, Add to Home Screen on phone or desktop.

## Reading & sending texts when the phone is locked

This is the headline ask, and it needs an honest answer. A **browser PWA cannot** run the mic, speak, or read/send SMS while the screen is off or the tab is backgrounded — the OS suspends web pages, and the web platform has no SMS access at all. What the PWA *can* do today: compose messages to any app via deep links / the share sheet, receive shared text, and read it aloud while in the foreground.

To **read your inbox and send texts with the phone locked**, build the included **native Android wrapper** (Capacitor). It adds real `READ_SMS`/`SEND_SMS` permissions plus a foreground service that keeps the loop alive with the screen off. Full step-by-step build guide: **[`native/README-ANDROID.md`](native/README-ANDROID.md)**. A complete breakdown of what works where: **[`docs/CAPABILITIES.md`](docs/CAPABILITIES.md)**.

> Note: Google Play restricts SMS permissions to default messaging apps, so this is meant for **sideloading / personal use**, not Play Store distribution.

## Quick Start

1. Get an Anthropic API key at [console.anthropic.com](https://console.anthropic.com)
2. Open `index.html` in Chrome (best support for speech recognition)
3. Tap ⚙︎ Settings → paste your key → Done
4. Tap the big mic orb and start talking

**Pro tip:** On Android/iOS, open in Chrome, then "Add to Home Screen" for the full mobile experience with safe area insets.

## Run it

**Local development:**
```bash
# Any static server works
npx serve
# or
python3 -m http.server
```

Open `http://localhost:3000` (or whatever port) in Chrome. Microphone requires HTTPS or localhost.

**Deploy (recommended):**

### One-click Vercel Deploy
[![Deploy with Vercel](https://vercel.com/button)](https://vercel.com/new/clone?repository-url=https://github.com/cajub311/voiceloop)

Or manually:
1. Push to GitHub
2. Import the repo in [Vercel](https://vercel.com)
3. Deploy as static site (zero config)

## Project Structure

```
voiceloop/
├── index.html              # The entire web app (HTML + CSS + vanilla JS)
├── manifest.webmanifest    # PWA manifest: icons, shortcuts, share_target
├── sw.js                   # Service worker: offline shell, push, notifications
├── icons/                  # App icons (SVG + PNG, incl. maskable)
├── docs/
│   └── CAPABILITIES.md     # What works in PWA vs native Android (with sources)
└── native/                 # Optional Capacitor Android wrapper
    ├── README-ANDROID.md   # Step-by-step build/sideload guide
    ├── capacitor.config.ts
    ├── package.json
    ├── web-bridge.js        # window.VoiceLoopNative shim the web app uses
    └── android-plugin/      # Custom SMS plugin + foreground service (Java)
```

The web app is still self-contained in `index.html` — fork it, tweak the system prompt, change colors. The `native/` folder is only needed for the locked-screen SMS features.

## How it works (tech)

- Web Speech API (`SpeechRecognition` + `SpeechSynthesis`) for STT/TTS
- Direct calls to Anthropic Messages API from the browser (with the `anthropic-dangerous-direct-browser-access` header)
- **Messaging**: voice grammar parses “text/tell/message … saying …”, resolves a recipient via the Contact Picker (or native contacts), then dispatches over `sms:` / `wa.me` / `mailto:` / `navigator.share` — or the native SMS plugin when wrapped.
- **PWA**: real manifest, service worker (offline shell + push), Web Share **Target** (receive text) and Web Share **API** (send text), Screen Wake Lock.
- **Native**: a custom Capacitor plugin (`SmsPlugin`) + a foreground service keep SMS listening and TTS alive with the screen off; an incoming-SMS broadcast receiver re-wakes the app.
- No frameworks, no bundler, no dependencies for the web app
- State persisted in localStorage (API key, voice prefs, default channel, etc.)
- Dark, high-contrast UI optimized for quick glances and factory-floor / on-the-go use

## Browser Support

- **Best:** Chrome / Chromium on desktop or Android
- Safari iOS 14.5+ (limited continuous recognition)
- Firefox: SpeechRecognition not supported

## Notes & Limitations

- Your Anthropic key is sent directly from your browser to Anthropic. Never commit it to a public repo.
- Long dictations work best with **Auto-send on pause = OFF** (only “send now” triggers the API call).
- The app keeps the mic session alive across replies so you can have natural back-and-forth.
- TTS can be interrupted instantly with “stop now”.

## Customization ideas (easy to add)

- Different system prompts per mode (therapist, coding buddy, union steward notes, etc.)
- Local RAG over your notes using browser storage
- Export conversation as text / audio
- Darker grimdark theme or custom accent colors
- Integration with your other tools (Stillness journal, Local10 hub, etc.)

## License

MIT — do whatever you want with it.

---

Built for hands-free life. If you're using this on the factory floor, in the car, or while walking the dog — this one's for you.

Questions or improvements? Open an issue or PR.