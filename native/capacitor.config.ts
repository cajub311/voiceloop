import type { CapacitorConfig } from '@capacitor/cli';

/**
 * Capacitor configuration for VoiceLoop.
 *
 * IMPORTANT — about `webDir`:
 *   Capacitor copies the contents of `webDir` into the native Android project
 *   (android/app/src/main/assets/public) on every `npx cap sync` / `npx cap copy`.
 *   The VoiceLoop web app is a single `index.html` living in the REPO ROOT, which
 *   is the PARENT of this `native/` directory.
 *
 *   Capacitor refuses to copy a directory that does not contain an `index.html`
 *   and it copies the WHOLE directory, so we do NOT point `webDir` at the repo
 *   root directly (that would also drag in .git, README.md, etc.). Instead the
 *   recommended flow (see native/README-ANDROID.md) is:
 *
 *     1. Create a clean `native/www/` folder.
 *     2. Copy the repo's `index.html` into it (plus any future assets):
 *          cp ../index.html ./www/index.html
 *     3. Leave `webDir` pointing at that folder.
 *
 *   This keeps the build reproducible and never mutates the original index.html.
 */
const config: CapacitorConfig = {
  appId: 'com.voiceloop.app',
  appName: 'VoiceLoop',
  webDir: 'www',

  // Bundle the web assets straight into the APK (works fully offline).
  // If you'd rather load a live/hosted copy of VoiceLoop during development,
  // uncomment the `server.url` block below and run `npx cap copy` again.
  server: {
    androidScheme: 'https',
    // url: 'http://192.168.1.50:8080',   // dev: your machine serving index.html
    // cleartext: true,                    // dev only: allow http on the LAN
    allowNavigation: [
      // The web app talks directly to the Anthropic API; allow it through.
      'api.anthropic.com'
    ]
  },

  android: {
    // Allow the WebView to make requests; the app calls https://api.anthropic.com.
    allowMixedContent: false,
    // Keep the WebView awake-friendly; the foreground service does the heavy lifting.
    backgroundColor: '#0b0e14'
  },

  plugins: {
    // Tune the splash/keyboard plugins here if you add them later.
  }
};

export default config;
