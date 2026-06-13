# VoiceLoop 🎙️

**Talk instead of type.** Tap the mic once, then have a fully hands-free conversation with Claude. Your words are transcribed, sent to Anthropic, and the reply is read back out loud. Perfect for walking, driving, cooking, or when you just don't want to type.

Single-file web app. No build step. No backend. Installs as a PWA.

## Features

- **Always-on voice loop** — one tap to start the mic, then talk naturally. Use voice commands to control everything.
- **Voice commands** (say these anytime):
  - “send now” — sends your dictation and gets a reply
  - “stop now” — stops the AI from speaking / cancels
  - “read now” — replays the last reply
  - “scratch that” — clears what you just said, keep going
  - “new chat” — starts fresh
- **Auto-send on pause** (optional) — great for quick back-and-forth
- **Short spoken replies mode** — keeps answers conversational and brief (perfect for TTS)
- **Any voice + speed** in settings (uses your device's system voices)
- **Fully private** — your API key and conversation live only in your browser. No server in the middle.
- **Installable PWA** — Add to Home Screen on phone or desktop for app-like experience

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
├── index.html   # The entire app (HTML + Tailwind-ish CSS + vanilla JS)
└── README.md
```

Everything is self-contained in `index.html`. Fork it, tweak the system prompt, change colors, add features — it's designed to be easy to hack on.

## How it works (tech)

- Web Speech API (`SpeechRecognition` + `SpeechSynthesis`) for STT/TTS
- Direct calls to Anthropic Messages API from the browser (with the `anthropic-dangerous-direct-browser-access` header)
- No frameworks, no bundler, no dependencies
- State persisted in localStorage (API key, voice prefs, etc.)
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