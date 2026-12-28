# Sourced by the Codemagic macOS runner. Noninteractive shells can omit the SDK tools.
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
for tools in "$ANDROID_HOME/cmdline-tools/latest/bin" "$ANDROID_HOME"/cmdline-tools/*/bin "$ANDROID_HOME/tools/bin"; do
    if [[ -x "$tools/sdkmanager" && -x "$tools/avdmanager" ]]; then
        break
    fi
done
if [[ ! -x "$tools/sdkmanager" || ! -x "$tools/avdmanager" ]]; then
    # Google's repository2-1.xml, command line tools for the macOS host.
    package=commandlinetools-mac_x86_64-17093898_latest.zip
    scratch=$(mktemp -d)
    curl --retry 3 -fsSL "https://dl.google.com/android/repository/$package" -o "$scratch/tools.zip"
    echo "cb496b3939f2e07eb999cf766d5201641c485d2f  $scratch/tools.zip" | shasum -c -
    unzip -q "$scratch/tools.zip" -d "$scratch"
    mkdir -p "$ANDROID_HOME/cmdline-tools"
    mv "$scratch/cmdline-tools" "$ANDROID_HOME/cmdline-tools/banana-qa"
    tools="$ANDROID_HOME/cmdline-tools/banana-qa/bin"
fi
export PATH="$tools:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
command -v sdkmanager
command -v avdmanager
