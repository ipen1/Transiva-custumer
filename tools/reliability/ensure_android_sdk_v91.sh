#!/usr/bin/env bash
# CI bootstrap for the existing AGP 9 toolchain; never skip the release gate.
set -euo pipefail

sdk=""
for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" /usr/local/lib/android/sdk "${HOME}/Android/Sdk"; do
    [[ -n "$candidate" && -d "$candidate" ]] || continue
    sdk="$(cd "$candidate" && pwd -P)"
    break
done
if [[ -z "$sdk" ]]; then
    echo "::error::Android SDK directory not found; set ANDROID_HOME to the installed SDK." >&2
    exit 1
fi
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"

manager=""
# The hosted runner does not necessarily put cmdline-tools in PATH.
for candidate in "$sdk/cmdline-tools/latest/bin/sdkmanager" "$sdk"/cmdline-tools/*/bin/sdkmanager "$sdk/tools/bin/sdkmanager"; do
    if [[ -x "$candidate" ]]; then manager="$candidate"; break; fi
done
if [[ -z "$manager" ]]; then manager="$(command -v sdkmanager || true)"; fi

packages_ready() {
    [[ -s "$sdk/platforms/android-36/android.jar" &&
       -x "$sdk/build-tools/36.0.0/aapt2" &&
       -x "$sdk/build-tools/36.0.0/d8" &&
       -x "$sdk/build-tools/36.0.0/dexdump" &&
       -x "$sdk/build-tools/36.0.0/zipalign" &&
       -x "$sdk/build-tools/36.0.0/apksigner" ]]
}
if packages_ready; then
    echo "Android API 36 and Build Tools 36.0.0 are already installed."
else
    if [[ -z "$manager" ]]; then
        echo "::error::Required SDK packages are absent and sdkmanager was not found under $sdk/cmdline-tools or PATH." >&2
        exit 1
    fi
    echo "Using SDK manager: $manager"
    "$manager" --sdk_root="$sdk" "platforms;android-36" "build-tools;36.0.0"
    if ! packages_ready; then
        echo "::error::Android API 36 or Build Tools 36.0.0 installation is incomplete." >&2
        exit 1
    fi
fi

# Persist the resolved SDK paths for later CI steps, including emulator tools.
if [[ -n "${GITHUB_ENV:-}" ]]; then
    printf 'ANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' "$sdk" "$sdk" >> "$GITHUB_ENV"
fi
if [[ -n "${GITHUB_PATH:-}" ]]; then
    for directory in "$sdk/platform-tools" "$sdk/emulator" "$sdk/build-tools/36.0.0"; do
        [[ ! -d "$directory" ]] || printf '%s\n' "$directory" >> "$GITHUB_PATH"
    done
    if [[ -n "$manager" ]]; then dirname "$manager" >> "$GITHUB_PATH"; fi
fi
echo "Android SDK verification passed: $sdk"
