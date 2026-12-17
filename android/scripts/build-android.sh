#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

if [[ -z "${JAVA_HOME:-}" ]]; then
  if [[ -d "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home" ]]; then
    export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
  elif [[ -d "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" ]]; then
    export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
  elif [[ -d "$HOME/Library/Android/jdk" ]]; then
    export JAVA_HOME="$(find "$HOME/Library/Android/jdk" -maxdepth 3 -name "Home" -type d | head -n 1)"
  elif command -v /usr/libexec/java_home >/dev/null 2>&1; then
    export JAVA_HOME="$(/usr/libexec/java_home 2>/dev/null || true)"
  fi
fi

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"

if command -v gradle >/dev/null 2>&1; then
  GRADLE_BIN="$(command -v gradle)"
elif [[ -x "$HOME/Library/Android/gradle/gradle-8.10.2/bin/gradle" ]]; then
  GRADLE_BIN="$HOME/Library/Android/gradle/gradle-8.10.2/bin/gradle"
else
  GRADLE_BIN="$(find "$HOME/.gradle/wrapper/dists" -name gradle -type f 2>/dev/null | sort -r | head -n 1)"
fi

if [[ -z "${GRADLE_BIN:-}" || ! -x "$GRADLE_BIN" ]]; then
  echo "Error: Gradle binary not found. Install Gradle or check ~/.gradle/wrapper/dists." >&2
  exit 1
fi

TASK="${1:-assembleDebug}"
echo "Running Gradle ($TASK) with JAVA_HOME=${JAVA_HOME:-system} and GRADLE_BIN=$GRADLE_BIN..."
"$GRADLE_BIN" "$@" --no-daemon
