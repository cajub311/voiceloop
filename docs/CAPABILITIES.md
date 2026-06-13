# VoiceLoop Capabilities: Pure PWA vs Capacitor Native Android

This document honestly describes what VoiceLoop can do as a **pure browser PWA** versus
as a **Capacitor-wrapped native Android app**, focused on the user goal:

> "easily connect to apps on Android, read text and send messages even if the phone is closed."

Short version: **a pure PWA can _hand off_ to other apps (open a pre-filled SMS / email /
WhatsApp draft, share text out, pick a contact) but it cannot read your SMS, cannot send
messages silently, and cannot keep listening/speaking while the screen is locked.** Doing
those last things requires a native wrapper (Capacitor) with Android permissions and a
foreground service — and, for SMS specifically, distribution outside the Google Play Store
(sideloading) is the practical route because of Play policy.

Researched/verified June 2026 against current (2025–2026) browser and Capacitor docs.

---

## Summary comparison

| Capability | Pure PWA (Chrome on Android) | Capacitor native | Notes |
|---|---|---|---|
| **Receive shared text/files _from_ other apps** | ✅ via `share_target` in manifest (Chrome/Android only, **installed PWA required**) | ✅ via share_target (in a TWA) or native share-intent plugin | Appears in Android share sheet only after install. |
| **Send/share text _out to_ other apps** | ✅ `navigator.share()` (opens system share sheet) | ✅ same API, plus native Share plugin | User picks the target app each time; cannot auto-target a specific app silently. |
| **Compose SMS to a specific number (draft)** | ✅ `sms:` link — opens messaging app pre-filled | ✅ same, or native plugin | Opens the app; user must press Send. |
| **Compose email / dial (draft)** | ✅ `mailto:` / `tel:` | ✅ same | Standard, well supported. |
| **Open WhatsApp with pre-filled message** | ✅ `https://wa.me/<num>?text=...` | ✅ same, or `intent://` | wa.me is the reliable browser route. |
| **Pick a contact** | ✅ Contact Picker API (Chrome/Android only) | ✅ same, or native Contacts plugin | User taps each contact; no bulk/silent access. |
| **Send SMS silently (no user tap)** | ❌ | ✅ `SEND_SMS` permission | Play policy heavily restricts; sideload in practice. |
| **Read incoming/inbox SMS** | ❌ | ✅ `READ_SMS` / `RECEIVE_SMS` + community plugin | Play policy: default SMS handler only; sideload in practice. |
| **Keep screen awake during a voice session** | ✅ Screen Wake Lock API (Baseline 2025) | ✅ same, plus native flags | Released automatically when tab/app hidden; must re-acquire. |
| **Keep listening/speaking with screen LOCKED / app backgrounded** | ❌ Web Speech API is suspended/throttled | ✅ foreground service + native TTS/STT | This is the core reason native is required for "phone closed". |
| **Run background logic when app closed** | ⚠️ Only Push API (user-visible) + limited Periodic Background Sync; **no long-running JS** | ✅ foreground service runs continuously | Service workers are short-lived event handlers, not background daemons. |

Legend: ✅ works · ⚠️ partial/constrained · ❌ not possible

---

## 1. Receiving shared content: Web Share Target API

The `share_target` member of the web app manifest registers an **installed** PWA in the
Android system share sheet, so other apps (e.g. a browser, notes app, gallery) can share
text/URLs/files _into_ VoiceLoop.

- **Support:** Chrome on Android only (and Chromium on Android, e.g. Samsung Internet). It
  is **not** supported on iOS Safari or desktop in practice, and the spec is still an early
  W3C draft.
- **Install required:** the PWA must be added to the home screen first; sites cannot inject
  themselves into the share intent chooser without being installed.
- **GET vs POST:**
  - `method: "GET"` — shared fields (`title`, `text`, `url`) arrive as URL query params on
    your `action` URL. Good for small text payloads. No files.
  - `method: "POST"` with `enctype: "multipart/form-data"` — required for **files** and
    larger payloads; your `action` URL receives a form POST (needs a service worker or
    server endpoint to read it).
- Example manifest:
  ```json
  "share_target": {
    "action": "/share-target/",
    "method": "GET",
    "params": { "title": "title", "text": "text", "url": "url" }
  }
  ```
  For files, use `method: "POST"`, `enctype: "multipart/form-data"`, and a `files` array in
  `params` listing `name` + accepted MIME types.

Refs: [MDN share_target](https://developer.mozilla.org/en-US/docs/Web/Progressive_web_apps/Manifest/Reference/share_target),
[Chrome for Developers — Web Share Target](https://developer.chrome.com/docs/capabilities/web-apis/web-share-target),
[TWA + Web Share Target](https://developer.chrome.com/docs/android/trusted-web-activity/web-share-target/).

---

## 2. Sending content out: Web Share API (`navigator.share`)

`navigator.share({ title, text, url })` opens the **native Android share sheet** so the
user can forward text/links (and files via `navigator.canShare({ files })`) to any app.

- **Support:** Android Chrome (since Chrome 61), Safari, Samsung Internet, Edge. Desktop
  Chrome support is partial; it is reliable mainly on Android/iOS and Safari. Not Baseline.
- **Constraints:**
  - Requires a **secure context (HTTPS)**.
  - Requires **transient user activation** — must be called from a real user gesture
    (e.g. a click/tap handler), not on page load or from a timer.
  - The **user chooses the destination app** each time. The PWA cannot silently pick a
    target app or send without the share sheet.
- Use `navigator.canShare(data)` to feature-detect before calling, especially for files.

Refs: [MDN Web Share API](https://developer.mozilla.org/en-US/docs/Web/API/Web_Share_API),
[MDN Navigator.share()](https://developer.mozilla.org/en-US/docs/Web/API/Navigator/share),
[web.dev share files](https://web.dev/patterns/files/share-files).

---

## 3. Deep links: `sms:`, `mailto:`, `tel:`, `whatsapp:`/`wa.me`, `intent://`

These open another app with a **pre-filled draft**. They always require the user to press
Send/Call — they never send silently. From a PWA they work via normal `<a href>` or
`window.location` (ideally from a user gesture).

### `sms:` (RFC 5724)
- Basic: `sms:+15551234567?body=Hello%20world` — opens the messaging app, recipient and
  body pre-filled.
- **Multiple recipients on Android:** comma-separated works:
  `sms:+15551230001,+15551230002?body=Hi` ⚠️ iOS does **not** implement RFC 5724 correctly,
  so comma-separated recipients fail on iPhone (Android-only behaviour).
- Numbers should be **E.164** (`+countrycode...`, no spaces).
- Body limits are carrier-imposed (~160 GSM-7 chars, ~70 if Unicode/emoji).
- Supported on Chrome and Firefox for Android.

### `mailto:`
- `mailto:a@b.com,c@d.com?subject=...&cc=...&bcc=...&body=...` — opens default mail app
  with everything pre-filled. Multiple recipients via comma. Widely supported.

### `tel:`
- `tel:+15551234567` — opens the dialer with the number ready to call. Widely supported.

### WhatsApp
- **Browser-reliable route:** `https://wa.me/<number>?text=<url-encoded>` (or
  `https://api.whatsapp.com/send?phone=<number>&text=...`). Opens WhatsApp with the chat +
  pre-filled message. Use this from a PWA.
- **In-app / explicit scheme:** `whatsapp://send?phone=...&text=...` works inside native
  contexts; for a browser prefer `wa.me`.

### `intent://` (Android Chromium only)
- Lets a browser launch a specific Android app/component with a graceful fallback:
  ```
  intent://send?phone=15551234567&text=Hi#Intent;scheme=whatsapp;package=com.whatsapp;S.browser_fallback_url=<encoded-url>;end
  ```
- `S.browser_fallback_url` is opened if the target app isn't installed. Chrome (Android)
  only; ignored elsewhere. For most messaging cases `wa.me` / `sms:` are simpler and
  cross-browser.

Refs: [SMS URLs / RFC 5724 (Seth Larson)](https://sethmlarson.dev/sms-urls),
[Branch — Android Chrome Intents](https://www.branch.io/resources/blog/technical-guide-to-android-chrome-intents/),
[AppsFlyer — WhatsApp deep links](https://www.appsflyer.com/blog/deep-linking/whatsapp-deep-link/).

---

## 4. Contact Picker API (`navigator.contacts.select`)

Lets the user pick one or more contacts from the device address book, returning selected
fields to the page.

- **Support: Android Chrome (and Chromium) only**, from Chrome 80, requires Android M+.
  **Not** available on desktop or iOS Safari.
- Entry point: `await navigator.contacts.select(properties, options)`.
  - `properties`: subset of `['name', 'email', 'tel', 'address', 'icon']`.
  - `options`: `{ multiple: true }` to allow multiple selections.
  - Use `await navigator.contacts.getProperties()` to discover which fields the device
    supports.
- **Privacy model:** must be called from a **user gesture**; the user explicitly selects
  exactly which contacts to share **each time**. There is **no** persistent or bulk access
  to the address book — the page never sees contacts the user didn't pick.

Refs: [Chrome — Contact Picker](https://developer.chrome.com/docs/capabilities/web-apis/contact-picker),
[MDN Contact Picker API](https://developer.mozilla.org/en-US/docs/Web/API/Contact_Picker_API),
[web.dev contacts pattern](https://web.dev/patterns/web-apps/contacts).

---

## 5. Screen Wake Lock API — keeping the screen on during a voice session

`navigator.wakeLock.request('screen')` prevents the display from dimming/locking **while
the page is visible**. Useful so VoiceLoop's screen doesn't sleep mid-conversation.

- **Support:** Baseline as of 2025 — Chrome/Edge 84+, Safari 16.4+, Firefox 126+, Samsung
  Internet 14+. Requires a **secure context (HTTPS)**.
- **Critical limitation:** the lock is **automatically released when the document becomes
  hidden** (tab switch, app backgrounded, or screen turned off). It does **not** keep the
  screen on after the user leaves or locks the phone. To survive returning to the tab, you
  must re-acquire it on the `visibilitychange` event when the document becomes visible
  again.
- Wake Lock keeps the screen awake; it does **not** grant any background CPU/JS execution.

Refs: [MDN Screen Wake Lock API](https://developer.mozilla.org/en-US/docs/Web/API/Screen_Wake_Lock_API),
[web.dev — Wake Lock in all browsers](https://web.dev/blog/screen-wake-lock-supported-in-all-browsers),
[caniuse wake-lock](https://caniuse.com/wake-lock).

---

## 6. Background execution limits — why a PWA can't "keep going when the phone is closed"

This is the heart of the user's request, and the honest answer for a pure PWA is: **it
can't keep listening or speaking with the screen locked or the tab in the background.**

### Why Web Speech (`SpeechRecognition` / `SpeechSynthesis`) stops
- When a tab is **backgrounded or the screen locks**, the browser throttles or suspends the
  page. `SpeechRecognition` typically relies on a network/audio pipeline (Chrome streams
  audio to a server); that connection is closed and recognition ends when the tab goes
  inactive. `SpeechSynthesis` (TTS) is likewise paused/stopped.
- **JS timers** (`setTimeout`/`setInterval`) are heavily throttled (often to ~1/minute or
  frozen entirely) in background tabs, and the page may be fully suspended/frozen by the
  OS to save battery. So polling loops and "keep the mic alive" hacks don't survive lock.

### What service workers and background APIs actually allow
- **Service workers** are **event-driven and short-lived** — they wake to handle an event
  (fetch, push, sync) and are terminated after a few seconds of idle (or if busy too long).
  They are **not** a general-purpose background thread; you cannot run a continuous
  microphone/voice loop in a service worker, and a service worker has **no** access to the
  microphone, `SpeechRecognition`, or `SpeechSynthesis` at all.
- **Push API** can wake the service worker to show a notification even when the app is
  closed — but Chrome/Android (and all browsers) require the push to be **user-visible**
  (it must show a notification). It cannot silently run arbitrary background work or capture
  audio. Good for "you got a message" nudges; not for background listening.
- **Periodic Background Sync** can run a sync handler occasionally when the app is
  installed — but it is Chromium-only, gated behind a `periodic-background-sync` permission,
  **not** available in a regular browser tab, and the **frequency is decided by the
  browser** based on engagement (think hours, not seconds). Not suitable for real-time
  voice or messaging.
- **Background Sync** (one-shot) only fires to retry work after connectivity returns and is
  similarly limited; it can't host a long-running session.

**Conclusion:** a pure PWA is a foreground experience. With Wake Lock you can keep the
screen on while the user is actively using it, but the moment the phone is locked or the
app is backgrounded, listening, speaking, and timers stop.

Refs: [MDN — Offline and background operation](https://developer.mozilla.org/en-US/docs/Web/Progressive_web_apps/Guides/Offline_and_background_operation),
[web.dev — Service workers](https://web.dev/learn/pwa/service-workers/),
[Chrome — Periodic Background Sync](https://developer.chrome.com/docs/capabilities/periodic-background-sync),
[MDN — Periodic Background Sync API](https://developer.mozilla.org/en-US/docs/Web/API/Web_Periodic_Background_Synchronization_API).

---

## 7. Reading / sending SMS with the phone locked — why this REQUIRES native

To **read inbox/incoming SMS** or **send SMS without the user tapping Send**, and to keep
doing so while the screen is locked, you need:

1. **Native Android permissions** that the web platform simply does not expose:
   - `READ_SMS` / `RECEIVE_SMS` to read messages.
   - `SEND_SMS` to send programmatically (no UI).
   These are not available to a PWA under any API. Capacitor (or any native wrapper) can
   request them via the Android manifest + runtime permission prompt, using community
   plugins such as `cap-read-sms` (read) and `capacitor-sms` (send/compose).
2. **A foreground service** to keep working while backgrounded/locked. Android kills
   background work aggressively; a foreground service (with an ongoing notification) is the
   sanctioned way to run continuously, e.g.
   `@capawesome-team/capacitor-android-foreground-service`. Android 14+ also requires
   declaring a **foreground service type**.

### Google Play policy is the real blocker (not the OS)
- Google Play **restricts `READ_SMS` / `RECEIVE_SMS` / `SEND_SMS`** (the SMS & Call Log
  permission groups) to apps that are the **device's default SMS/Phone handler**, and only
  for core functionality. A general voice-assistant that reads/sends SMS will **not** be
  approved for these permissions, and apps that declare them without qualifying are removed.
  `SEND_SMS` in particular is essentially default-SMS-app only.
- **Sideloading is the practical route.** The Android OS itself will still grant these
  permissions at runtime; the restriction is a **Play _distribution_ policy**. So a
  Capacitor build with `READ_SMS`/`SEND_SMS` + a foreground service works when installed
  via APK (sideload / direct download / internal distribution), just not via the public
  Play Store. Plan distribution accordingly.

Refs: [Play — Use of SMS/Call Log permission groups](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en),
[Play — Foreground service requirements](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en),
[Capawesome — Android Foreground Service plugin](https://capawesome.io/plugins/android-foreground-service/),
[cap-read-sms plugin](https://github.com/Ayush-Rajniwal/cap-read-sms),
[capacitor-sms plugin](https://github.com/moberwasserlechner/capacitor-sms).

---

## 8. Wrapping the PWA: TWA (Trusted Web Activity) vs Capacitor

Both turn the existing single-file web app into an installable Android app; they differ in
how much **native power** you can reach.

| | TWA (Bubblewrap) | Capacitor |
|---|---|---|
| What it is | A Chrome Custom Tab in fullscreen showing your hosted PWA | A native shell hosting a WebView + a JS↔native plugin bridge |
| Hosting | Loads your **live, deployed** PWA URL (needs Digital Asset Links verification) | Bundles the web assets in the app (can also load remote) |
| Native APIs | Limited to what the web platform exposes; for more you "fork Chrome" | Rich **plugin model** — call Android Java/Kotlin (SMS, contacts, foreground service, etc.) |
| Custom permissions (e.g. `READ_SMS`) | ❌ not really — bound to web capabilities | ✅ declare in manifest + request at runtime |
| Startup / weight | Lighter, fast cold start (~1.2s in one comparison) | Slightly heavier (~1.8s) but unlocks native features |
| Best when | A pure PWA is enough and you just want a Play listing | You need real device features the web can't do |

**For VoiceLoop's "read SMS / send messages while locked" goal, Capacitor is the correct
choice** — TWA cannot grant SMS permissions or run the native foreground service you need.
TWA would only make sense if you dropped the background-SMS requirement and shipped the
foreground PWA feature set (share, deep links, contact picker, wake lock).

Refs: [Bubblewrap vs Capacitor (Flex)](https://www.flex.com.ph/articles/bubblewrap-vs-capacitor-my-2-year-test-results),
[PWA/TWA/Capacitor/Electron — which to choose](https://javascript-conference.com/progressive-web-apps/pwa-twa-capacitor-electron-which-one-should-i-choose/),
[Capacitor docs](https://capacitorjs.com/).

---

## 9. Recommendation for VoiceLoop

- **Ship now as a PWA** for the things the web does well, all foreground: share text out
  (`navigator.share`), receive shares (`share_target`), compose SMS/email/WhatsApp drafts
  via deep links, pick contacts (Android Chrome), and hold a Screen Wake Lock during an
  active voice session (re-acquiring on `visibilitychange`).
- **Be honest in the UI** that with the screen locked / app in the background, listening and
  speaking will pause — this is a hard browser limit, not a bug.
- **For the "even if the phone is closed" SMS reading/sending**, build a **Capacitor**
  Android wrapper with `READ_SMS`/`SEND_SMS` (or `RECEIVE_SMS`) plus a **foreground
  service**, and **distribute by sideload / direct APK**, since Google Play will not allow
  those SMS permissions for this kind of app.
