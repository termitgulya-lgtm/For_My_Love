#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "Android SDK not found; use a Codemagic machine with Android SDK installed." >&2
  exit 1
fi
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"
printf 'sdk.dir=%s\n' "$SDK" > local.properties
if [ ! -f "$SDK/platforms/android-35/android.jar" ] || [ ! -x "$SDK/build-tools/35.0.0/apksigner" ]; then
  SDKMANAGER="$(command -v sdkmanager || true)"
  if [ -z "$SDKMANAGER" ]; then
    SDKMANAGER="$(find "$SDK/cmdline-tools" -path '*/bin/sdkmanager' -type f | head -n 1)"
  fi
  test -n "$SDKMANAGER"
  # sdkmanager may close stdin before yes finishes; don't fail on that SIGPIPE.
  (set +o pipefail; yes | "$SDKMANAGER" --sdk_root="$SDK" --licenses >/dev/null)
  "$SDKMANAGER" --sdk_root="$SDK" "platforms;android-35" "build-tools;35.0.0"
fi

# Download the exact Gradle version compatible with AGP 8.7.3.
DIST_DIR="$GRADLE_USER_HOME/fml-distributions"
GRADLE="$DIST_DIR/gradle-8.9/bin/gradle"
mkdir -p "$DIST_DIR"
if [ ! -x "$GRADLE" ]; then
  ZIP="$DIST_DIR/gradle-8.9-bin.zip"
  curl --fail --location --retry 3 --output "$ZIP.tmp" "https://services.gradle.org/distributions/gradle-8.9-bin.zip"
  mv "$ZIP.tmp" "$ZIP"
  echo "d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab  $ZIP" | shasum -a 256 -c -
  unzip -q -o "$ZIP" -d "$DIST_DIR"
  rm "$ZIP"
fi
"$GRADLE" --version
"$GRADLE" --no-daemon --stacktrace :app:assembleDebug
mkdir -p artifacts
cp app/build/outputs/apk/debug/app-debug.apk artifacts/For_My_Love_V18.apk
"$SDK/build-tools/35.0.0/apksigner" verify --verbose --print-certs artifacts/For_My_Love_V18.apk
python3 scripts/verify_assets.py --apk artifacts/For_My_Love_V18.apk
shasum -a 256 artifacts/For_My_Love_V18.apk > artifacts/apk-sha256.txt
ls -lh artifacts
