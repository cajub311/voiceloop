#!/usr/bin/env bash
#
# setup.sh — one-command Android build setup for VoiceLoop.
#
# Automates everything in README-ANDROID.md sections 2 & 3:
#   1. prerequisite checks (node >= 18, npm, python3; warns on JDK / Android SDK)
#   2. npm install
#   3. stages www/ (index.html, web-bridge.js, + PWA assets if present)
#   4. npx cap add android        (skipped if android/ already exists)
#   5. copies the custom SMS plugin Java sources into the Android project
#   6. registers SmsPlugin in MainActivity.java
#   7. merges android-plugin/AndroidManifest-additions.xml into the app manifest
#   8. npx cap sync android
#
# Safe to re-run at any time (every step is idempotent). Run it again after
# editing ../index.html to restage + resync the web assets.
#
set -euo pipefail

# Always operate from the native/ directory this script lives in.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

# ---------------------------------------------------------------- helpers ---
BOLD=$'\033[1m'; GREEN=$'\033[32m'; YELLOW=$'\033[33m'; RED=$'\033[31m'; RESET=$'\033[0m'

step() { printf '\n%s==> %s%s\n' "${BOLD}${GREEN}" "$*" "${RESET}"; }
info() { printf '    %s\n' "$*"; }
warn() { printf '%s    WARNING: %s%s\n' "${YELLOW}" "$*" "${RESET}"; }
die()  { printf '%sERROR: %s%s\n' "${RED}" "$*" "${RESET}" >&2; exit 1; }

# ----------------------------------------------------- 1. prerequisites -----
step "Checking prerequisites"

command -v node >/dev/null 2>&1 \
  || die "Node.js is not installed (need >= 18). Install it from https://nodejs.org and re-run."

NODE_VERSION="$(node --version)"
NODE_MAJOR="${NODE_VERSION#v}"; NODE_MAJOR="${NODE_MAJOR%%.*}"
case "$NODE_MAJOR" in
  ''|*[!0-9]*) die "Could not parse Node.js version from '$NODE_VERSION'." ;;
esac
[ "$NODE_MAJOR" -ge 18 ] \
  || die "Node.js >= 18 required, found $NODE_VERSION. Upgrade Node and re-run."
info "node $NODE_VERSION  OK"

command -v npm >/dev/null 2>&1 \
  || die "npm is not installed (it normally ships with Node.js)."
info "npm $(npm --version)  OK"

command -v python3 >/dev/null 2>&1 \
  || die "python3 is required (used to patch MainActivity.java and AndroidManifest.xml)."
info "python3 $(python3 --version 2>&1 | awk '{print $2}')  OK"

if command -v java >/dev/null 2>&1; then
  info "java found  OK (Capacitor 6 needs JDK 17 to compile the APK)"
else
  warn "No 'java' on PATH. You need JDK 17 to BUILD the APK, but project setup can continue."
fi

if [ -n "${ANDROID_HOME:-}" ] || [ -n "${ANDROID_SDK_ROOT:-}" ]; then
  info "Android SDK: ${ANDROID_HOME:-$ANDROID_SDK_ROOT}  OK"
else
  warn "ANDROID_HOME / ANDROID_SDK_ROOT not set. Install Android Studio (it bundles the SDK)."
  warn "Setup will still prepare the project; you just won't be able to compile until the SDK exists."
fi

# ----------------------------------------------------- 2. npm install -------
step "Installing npm dependencies (Capacitor CLI + core + android)"
npm install --no-audit --no-fund \
  || die "npm install failed. Check your network connection and the output above."

# ----------------------------------------------------- 3. stage www/ --------
step "Staging web app into www/"
[ -f ../index.html ] || die "../index.html not found — run this script from inside the repo's native/ directory."
mkdir -p www
cp ../index.html       www/index.html
cp ./web-bridge.js     www/web-bridge.js
info "copied index.html + web-bridge.js"

# Optional PWA assets: bundle them too so the wrapped app matches the web app.
for f in manifest.webmanifest sw.js; do
  if [ -f "../$f" ]; then
    cp "../$f" "www/$f"
    info "copied $f"
  fi
done
if [ -d ../icons ]; then
  rm -rf www/icons
  cp -R ../icons www/icons
  info "copied icons/"
fi

# ----------------------------------------------------- 4. cap add android ---
step "Generating the native Android project"
if [ -d android ]; then
  info "android/ already exists — skipping 'npx cap add android'"
else
  npx cap add android \
    || die "'npx cap add android' failed. See the Capacitor output above."
fi

# ------------------------------------------- 5. install plugin sources ------
step "Installing the custom SMS plugin sources"

# Derive the Java package path from the .java files' own `package` declaration,
# so this keeps working even if the package is ever renamed.
PLUGIN_PKG="$(sed -n 's/^[[:space:]]*package[[:space:]]\{1,\}\([A-Za-z0-9_.]\{1,\}\)[[:space:]]*;.*/\1/p' \
              android-plugin/SmsPlugin.java | head -n 1)"
[ -n "$PLUGIN_PKG" ] || die "Could not read the package declaration from android-plugin/SmsPlugin.java."
PLUGIN_DIR="android/app/src/main/java/${PLUGIN_PKG//.//}"
mkdir -p "$PLUGIN_DIR"
cp android-plugin/*.java "$PLUGIN_DIR/"
info "copied $(ls android-plugin/*.java | wc -l | tr -d ' ') Java file(s) -> $PLUGIN_DIR/"

# ------------------------------------------- 6. register plugin -------------
step "Registering SmsPlugin in MainActivity.java"

MAIN_ACTIVITY="$(find android/app/src/main/java -name MainActivity.java -print 2>/dev/null | head -n 1)"
[ -n "$MAIN_ACTIVITY" ] || die "MainActivity.java not found under android/app/src/main/java — did 'cap add android' succeed?"

PLUGIN_PKG="$PLUGIN_PKG" MAIN_ACTIVITY="$MAIN_ACTIVITY" python3 - <<'PY'
import os, re, sys

path = os.environ["MAIN_ACTIVITY"]
plugin_pkg = os.environ["PLUGIN_PKG"]
src = open(path, encoding="utf-8").read()

if "registerPlugin(SmsPlugin.class)" in src:
    print("    SmsPlugin already registered — nothing to do")
    sys.exit(0)

orig = src

# The plugin lives in the same package as MainActivity in the default layout,
# but add an explicit import if the packages ever differ.
m = re.search(r"^\s*package\s+([\w.]+)\s*;", src, re.M)
activity_pkg = m.group(1) if m else ""
if activity_pkg != plugin_pkg and f"import {plugin_pkg}.SmsPlugin;" not in src:
    src = re.sub(r"^(\s*package\s+[\w.]+\s*;\s*\n)",
                 r"\1\nimport %s.SmsPlugin;\n" % plugin_pkg, src, count=1, flags=re.M)

# registerPlugin must run before super.onCreate. Two cases:
#   a) MainActivity already has an onCreate -> inject before super.onCreate(...)
#   b) stock Capacitor 6 one-liner class    -> add a full onCreate override
if re.search(r"void\s+onCreate\s*\(", src):
    src, n = re.subn(r"(\n([ \t]*)super\.onCreate\s*\()",
                     r"\n\g<2>registerPlugin(SmsPlugin.class);\g<1>", src, count=1)
    if n == 0:
        sys.exit("ERROR: found onCreate() but no super.onCreate(...) call to anchor on "
                 "in %s — register SmsPlugin manually (see README-ANDROID.md §3.2)." % path)
else:
    if "import android.os.Bundle;" not in src:
        src = re.sub(r"^(\s*package\s+[\w.]+\s*;\s*\n)",
                     r"\1\nimport android.os.Bundle;\n", src, count=1, flags=re.M)
    body = ("{\n"
            "    @Override\n"
            "    public void onCreate(Bundle savedInstanceState) {\n"
            "        registerPlugin(SmsPlugin.class);\n"
            "        super.onCreate(savedInstanceState);\n"
            "    }\n"
            "}")
    src, n = re.subn(r"extends\s+BridgeActivity\s*\{\s*\}", "extends BridgeActivity " + body,
                     src, count=1)
    if n == 0:
        src, n = re.subn(r"(extends\s+BridgeActivity\s*\{)",
                         "extends BridgeActivity " + body[:-1].rstrip() + "\n", src, count=1)
        # The fallback above replaces the opening brace with a full body minus the
        # closing brace; the class's original closing brace still closes the class.
    if n == 0:
        sys.exit("ERROR: could not find 'extends BridgeActivity' in %s — "
                 "register SmsPlugin manually (see README-ANDROID.md §3.2)." % path)

if src != orig:
    open(path, "w", encoding="utf-8").write(src)
    print("    SmsPlugin registered in " + path)
PY

# ------------------------------------------- 7. merge manifest --------------
step "Merging AndroidManifest-additions.xml into the app manifest"

APP_MANIFEST="android/app/src/main/AndroidManifest.xml"
ADDITIONS="android-plugin/AndroidManifest-additions.xml"
[ -f "$APP_MANIFEST" ] || die "$APP_MANIFEST not found — did 'cap add android' succeed?"
[ -f "$ADDITIONS"   ] || die "$ADDITIONS not found."

APP_MANIFEST="$APP_MANIFEST" ADDITIONS="$ADDITIONS" python3 - <<'PY'
import os, re, sys

manifest_path = os.environ["APP_MANIFEST"]
manifest = open(manifest_path, encoding="utf-8").read()
additions = open(os.environ["ADDITIONS"], encoding="utf-8").read()

# Drop XML comments so commented-out (optional) entries are not merged.
additions = re.sub(r"<!--.*?-->", "", additions, flags=re.S)

def indent(block, pad):
    # Re-indent to `pad`, preserving the block's internal relative indentation.
    lines = block.strip("\n").splitlines()
    nonempty = [l for l in lines if l.strip()]
    common = min(len(l) - len(l.lstrip()) for l in nonempty)
    return "\n".join(pad + l[common:].rstrip() if l.strip() else "" for l in lines)

def name_of(element):
    m = re.search(r'android:name="([^"]+)"', element)
    return m.group(1) if m else None

permissions = re.findall(r"<uses-permission\b[^>]*?/>", additions, flags=re.S)
components  = re.findall(r"<service\b.*?/>|<receiver\b.*?</receiver>", additions, flags=re.S)
if not permissions or not components:
    sys.exit("ERROR: could not extract permissions/components from AndroidManifest-additions.xml")

added, skipped = [], []

# 1) <uses-permission> lines: insert directly before <application ...>.
new_perms = [p for p in permissions
             if name_of(p) and 'android:name="%s"' % name_of(p) not in manifest]
if new_perms:
    block = "\n".join(indent(p, "    ") for p in new_perms)
    manifest, n = re.subn(r"([ \t]*<application\b)",
                          block + "\n\n\\1", manifest, count=1)
    if n == 0:
        sys.exit("ERROR: no <application> tag found in " + manifest_path)
    added += [name_of(p) for p in new_perms]
skipped += [name_of(p) for p in permissions if name_of(p) not in added]

# 2) <service> / <receiver>: insert just before </application>.
for comp in components:
    name = name_of(comp)
    if name and ('android:name="%s"' % name in manifest
                 or 'android:name="%s"' % ("." + name.rsplit(".", 1)[-1]) in manifest):
        skipped.append(name)
        continue
    manifest, n = re.subn(r"([ \t]*</application>)",
                          "\n" + indent(comp, "        ") + "\n\n\\1",
                          manifest, count=1)
    if n == 0:
        sys.exit("ERROR: no </application> tag found in " + manifest_path)
    added.append(name)

if added:
    open(manifest_path, "w", encoding="utf-8").write(manifest)
    print("    merged %d entr%s:" % (len(added), "y" if len(added) == 1 else "ies"))
    for name in added:
        print("      + " + name)
if skipped:
    print("    already present (skipped): %d entr%s"
          % (len(skipped), "y" if len(skipped) == 1 else "ies"))
PY

# ------------------------------------------- 8. cap sync --------------------
step "Syncing web assets + native config (npx cap sync android)"
npx cap sync android \
  || die "'npx cap sync android' failed. See the Capacitor output above."

# ------------------------------------------- done ---------------------------
step "Done! Next steps"
cat <<EOF

  Build & run (pick one):

    A) Android Studio (recommended for the first build):
         npx cap open android
       then let Gradle sync, choose your device, and press Run.

    B) Command line (needs the Android SDK + JDK 17):
         npm run build:apk            # = cd android && ./gradlew assembleDebug
         npm run install:device       # = adb install -r the debug APK
       (or: cd android && ./gradlew assembleDebug
            adb install -r app/build/outputs/apk/debug/app-debug.apk)

  On the phone: grant the SMS + notification permission prompts, and set
  Settings -> Apps -> VoiceLoop -> Battery -> Unrestricted for reliable
  screen-off operation.

  Updated ../index.html later? Just re-run:  bash setup.sh
  (every step is idempotent; it restages www/ and re-syncs).

  For a signed release APK see README-ANDROID.md section 5.

EOF
