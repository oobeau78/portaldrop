#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
export JAVA_HOME=$(find "$HOME/Library/Android/jdk" -maxdepth 3 -name "Home" -type d | head -n 1)
export ANDROID_HOME="$HOME/Library/Android/sdk"
GRADLE_BIN="$HOME/Library/Android/gradle/gradle-8.10.2/bin/gradle"

TASK="${1:-assembleDebug}"
echo "Running Gradle ($TASK) with JAVA_HOME=$JAVA_HOME..."
"$GRADLE_BIN" "$TASK" --no-daemon
