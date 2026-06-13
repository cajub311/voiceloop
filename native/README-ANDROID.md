# VoiceLoop → Android APK (Capacitor wrapper)

This `native/` folder turns the VoiceLoop web app (`../index.html`) into an
installable Android app that can **read your SMS inbox, receive incoming texts,
and send texts — even with the screen off / phone locked**.

A plain PWA *cannot* do that: browsers have no SMS API and get suspended in the
background. The native capability comes from two things wrapped around the same
web UI:

1. A small **custom Capacitor plugin** (`Sms`) that calls Android's `SmsManager`
   and reads `content://sms`.
2. A **foreground service** + **wake lock** that keep the process alive so the
   SMS receiver and text-to-speech keep running while the display is off.

Nothing in the original repo is modified. The web app is bundled, not edited.

---

## Quick start (one command)

```bash
cd native
bash setup.sh        # or: npm run setup
```

`setup.sh` does the whole project setup for you — it checks prerequisites,
runs `npm install`, stages the web app into `www/` (including the PWA's
`manifest.webmanifest`, `sw.js`, and `icons/` when present), generates the
Android project (`npx cap add android`), installs the custom SMS plugin
(copies the Java sources, registers `SmsPlugin` in `MainActivity.java`,
merges the manifest additions), and runs `npx cap sync android`.

It is **idempotent**: re-run it any time (e.g. after editing `../index.html`)
and it only does what is still needed.

Then build and install:

```bash
npx cap open android        # Android Studio: pick device, press Run
# — or, fully on the command line (needs Android SDK + JDK 17):
npm run build:apk           # cd android && ./gradlew assembleDebug
npm run install:device      # adb install -r the debug APK
```

Sections 1–4 below describe what `setup.sh` automates, kept as a manual
reference. For a **signed release APK** see section 5.

---

## 0. Honest expectations / limitations

- **Sideloading / personal use only.** Google Play restricts the `READ_SMS` /
  `SEND_SMS` / `RECEIVE_SMS` permissions to apps whose *default* function is SMS
  (default-SMS-handler, etc.). A personal VoiceLoop build installed via APK is
  fine; publishing it to Play will be rejected unless you go through their SMS
  permissions declaration. This guide targets **sideloading**.
- **The foreground service notification is mandatory.** Android requires a
  visible, ongoing notification ("VoiceLoop is active") whenever the service
  runs. You can't legally hide it.
- **Battery optimisation.** Aggressive OEM battery managers (Xiaomi, Samsung,
  Huawei, etc.) may still kill the service. Exempt VoiceLoop in
  *Settings → Apps → VoiceLoop → Battery → Unrestricted* for reliable screen-off
  operation.
- **Sending an SMS costs whatever your carrier charges** and goes out silently
  from your own number.
- The microphone-driven UI (Web Speech API) works inside the Capacitor WebView,
  but doing *fully* hands-free wake-word listening with the screen off would
  need native speech APIs — out of scope here. The foreground service keeps the
  WebView's TTS/JS alive, which covers reading incoming texts aloud.

---

## 1. Prerequisites

| Tool | Version | Notes |
|------|---------|-------|
| Node.js | 18 LTS or 20 LTS | `node -v` |
| npm | 9+ | ships with Node |
| JDK | 17 | Capacitor 6 / AGP 8 require JDK 17. `java -version` |
| Android Studio | Hedgehog (2023.1) or newer | installs the Android SDK |
| Android SDK | API 34 (compile/target), build-tools 34.x | via Android Studio SDK Manager |
| A device or emulator | Android 7.0 (API 24)+ | a real phone is needed to actually send/receive SMS |

Set `JAVA_HOME` to your JDK 17 and make sure `adb` is on your `PATH`
(`~/Library/Android/sdk/platform-tools` on macOS, `%LOCALAPPDATA%\Android\Sdk\platform-tools`
on Windows).

---

## 2. One-time project setup (manual reference — `setup.sh` does all of this)

> Everything in this section and section 3 is automated by
> `bash setup.sh` (see *Quick start* above). Read on only if you want to do
> it by hand or understand what the script does.

All commands are run **from inside this `native/` directory.**

```bash
cd native

# 2a. Install Capacitor + the Android platform tooling.
npm install

# 2b. Stage the web app. Capacitor copies whatever is in webDir (./www) into the
#     APK. We copy the repo's index.html into a clean www/ folder so we never
#     touch the original. Add web-bridge.js so the app gets native SMS powers.
mkdir -p www
cp ../index.html ./www/index.html
cp ./web-bridge.js ./www/web-bridge.js
# setup.sh also copies ../manifest.webmanifest, ../sw.js and ../icons/ when
# they exist, so the wrapped app matches the PWA. Do the same here if you
# stage by hand, and copy any future web assets into www/ too.
```

> **Wiring the bridge into the UI — already automatic.**
> `index.html` detects when it's running inside Capacitor (`window.Capacitor`)
> and loads `web-bridge.js` itself, which defines `window.VoiceLoopNative`. The
> app already calls `sendSms`, `listMessages`, `onIncomingSms`, and
> `startListening` through it (see the messaging section of `index.html`). You
> just need to make sure `web-bridge.js` sits next to `index.html` in `www/`
> (the `cp` above does that). No manual `<script>` tag required. In a plain
> browser `window.Capacitor` is undefined, so the bridge is never requested.

```bash
# 2c. Generate the native Android project (creates native/android/).
npx cap add android

# 2d. Copy web assets + sync native deps/config into the Android project.
npx cap sync android
```

---

## 3. Install the custom SMS plugin into the Android project (manual reference)

> `setup.sh` performs all four steps below automatically and idempotently
> (it derives the package path from the `.java` files, injects the
> `registerPlugin` call, and merges the manifest entries, skipping anything
> already in place).

`npx cap add android` scaffolds a standard project but does **not** know about
our custom plugin. Wire it in once:

1. **Copy the Java sources** into the app's package
   `com.voiceloop.app` (matches `appId` in `capacitor.config.ts`):

   ```bash
   PKG=native/android/app/src/main/java/com/voiceloop/app
   mkdir -p "$PKG"
   cp android-plugin/SmsPlugin.java                 "$PKG/"
   cp android-plugin/VoiceLoopForegroundService.java "$PKG/"
   cp android-plugin/SmsBroadcastReceiver.java       "$PKG/"
   ```
   (Run from the repo root, or adjust paths. `MainActivity.java` already exists
   in that folder from `cap add android`.)

2. **Register the plugin with the bridge.** Open
   `native/android/app/src/main/java/com/voiceloop/app/MainActivity.java`
   and register `SmsPlugin` before `super.onCreate`:

   ```java
   package com.voiceloop.app;

   import android.os.Bundle;
   import com.getcapacitor.BridgeActivity;

   public class MainActivity extends BridgeActivity {
       @Override
       public void onCreate(Bundle savedInstanceState) {
           registerPlugin(SmsPlugin.class);   // <-- add this line
           super.onCreate(savedInstanceState);
       }
   }
   ```

3. **Merge the manifest entries.** Open
   `native/android/app/src/main/AndroidManifest.xml` and copy in the blocks from
   `android-plugin/AndroidManifest-additions.xml`:
   - the `<uses-permission>` lines go directly inside `<manifest>` (before
     `<application>`),
   - the `<service>` and `<receiver>` go inside `<application>`.

4. **Re-sync** so Gradle picks everything up:

   ```bash
   cd native
   npx cap sync android
   ```

---

## 4. Open & run in Android Studio

```bash
cd native
npx cap open android
```

- Let Gradle sync finish (first run downloads the Gradle wrapper + AGP).
- Pick your connected device (USB debugging on) or an emulator.
- Press **Run ▶**. The app installs and launches.
- On first use of SMS features, Android shows runtime permission prompts for
  SMS and (on Android 13+) notifications — grant them. `VoiceLoopNative.ensurePermissions()`
  triggers these.

To verify screen-off operation: from the UI call `VoiceLoopNative.startBackground()`
and `VoiceLoopNative.startListening()`, lock the phone, text it from another
phone — the foreground notification stays up and the incoming text fires your
`onIncomingSms` callback.

---

## 5. Build a signed release APK (for sideloading)

### 5a. Create a keystore (once)

```bash
keytool -genkey -v \
  -keystore voiceloop-release.keystore \
  -alias voiceloop \
  -keyalg RSA -keysize 2048 -validity 10000
```

Keep this file and its passwords safe — you need them for every future update.

### 5b. Tell Gradle about it

Add to `native/android/key.properties` (do not commit this):

```properties
storeFile=/absolute/path/to/voiceloop-release.keystore
storePassword=YOUR_STORE_PASSWORD
keyAlias=voiceloop
keyPassword=YOUR_KEY_PASSWORD
```

Then in `native/android/app/build.gradle`, inside `android { }`:

```gradle
def keystoreProperties = new Properties()
def keystorePropertiesFile = rootProject.file("key.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(new FileInputStream(keystorePropertiesFile))
}

signingConfigs {
    release {
        storeFile file(keystoreProperties['storeFile'])
        storePassword keystoreProperties['storePassword']
        keyAlias keystoreProperties['keyAlias']
        keyPassword keystoreProperties['keyPassword']
    }
}

buildTypes {
    release {
        signingConfig signingConfigs.release
        minifyEnabled false
    }
}
```

### 5c. Build it

In Android Studio: **Build → Generate Signed Bundle / APK → APK → release**.

Or from the command line:

```bash
cd native/android
./gradlew assembleRelease
```

The signed APK lands at:

```
native/android/app/build/outputs/apk/release/app-release.apk
```

---

## 6. Sideload onto your phone

**Via USB (adb):**
```bash
adb install -r native/android/app/build/outputs/apk/release/app-release.apk
```

**Without a computer:** copy the `.apk` to the phone (email/Drive/USB), open it
with a file manager, and allow "Install unknown apps" for that app when prompted.

After install, open VoiceLoop, grant the SMS + notification permissions, and
turn off battery optimisation for the app (see §0) for reliable locked-screen
behaviour.

---

## 7. Updating the app later

1. Re-run `bash setup.sh` — it restages `www/` from the repo root and re-syncs
   the Android project (steps it already did are skipped).
   (Manual equivalent: `cp ../index.html ./www/index.html && npx cap sync android`.)
2. Bump `versionCode` / `versionName` in `native/android/app/build.gradle`.
3. Rebuild the signed APK (§5c) with the **same** keystore and reinstall.

---

## File map

| File | Role |
|------|------|
| `setup.sh` | one-command, idempotent project setup (everything up to opening Android Studio) |
| `package.json` | Capacitor deps + helper scripts (`setup`, `build:apk`, `install:device`, …) |
| `capacitor.config.ts` | appId, appName, `webDir: www`, Anthropic allow-nav |
| `web-bridge.js` | `window.VoiceLoopNative` shim; native SMS or web fallback |
| `android-plugin/SmsPlugin.java` | `Sms` Capacitor plugin: send/list/listen + permissions |
| `android-plugin/SmsBroadcastReceiver.java` | manifest receiver; wakes the app on SMS when killed |
| `android-plugin/VoiceLoopForegroundService.java` | foreground service + wake lock for screen-off |
| `android-plugin/AndroidManifest-additions.xml` | permissions, service, receiver to merge |
