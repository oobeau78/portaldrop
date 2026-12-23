#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
echo "Building PortalDrop (macOS universal arm64 + x86_64 release via swiftc)..."

VERSION="${VERSION:-1.0.0}"
APP_DIR="dist/PortalDrop.app"
TMP_BUILD="/tmp/portaldrop-mac-build"
STAGE_APP="$TMP_BUILD/PortalDrop.app"
rm -rf "$TMP_BUILD"
mkdir -p "$TMP_BUILD/arm64" "$TMP_BUILD/x86_64" \
  "$STAGE_APP/Contents/MacOS" "$STAGE_APP/Contents/Resources" "$STAGE_APP/Contents/Frameworks"

# Copy sources to local /tmp for fast compilation off Google Drive FUSE
cp -R Sources "$TMP_BUILD/Sources"

SDK_FLAGS=()
if [[ "$(xcode-select -p 2>/dev/null)" == "/Library/Developer/CommandLineTools" ]] && [[ -d "/Library/Developer/CommandLineTools/SDKs/MacOSX15.2.sdk" ]]; then
  SDK_FLAGS=(-sdk /Library/Developer/CommandLineTools/SDKs/MacOSX15.2.sdk)
fi

build_arch() {
  local arch="$1"
  local target="${arch}-apple-macosx14.0"
  local out="$TMP_BUILD/$arch"

  swiftc ${SDK_FLAGS[@]+"${SDK_FLAGS[@]}"} -O -parse-as-library \
    -target "$target" \
    "$TMP_BUILD"/Sources/PortalDropCore/*.swift \
    -emit-module -emit-library \
    -module-name PortalDropCore \
    -emit-module-path "$out/PortalDropCore.swiftmodule" \
    -o "$out/libPortalDropCore.dylib" \
    -Xlinker -install_name -Xlinker "@executable_path/../Frameworks/libPortalDropCore.dylib"

  swiftc ${SDK_FLAGS[@]+"${SDK_FLAGS[@]}"} -O -parse-as-library \
    -target "$target" \
    -I "$out" -L "$out" -lPortalDropCore \
    "$TMP_BUILD"/Sources/PortalDropApp/*.swift \
    -o "$out/PortalDrop"
}

build_arch arm64
build_arch x86_64

lipo -create \
  "$TMP_BUILD/arm64/libPortalDropCore.dylib" \
  "$TMP_BUILD/x86_64/libPortalDropCore.dylib" \
  -output "$STAGE_APP/Contents/Frameworks/libPortalDropCore.dylib"

lipo -create \
  "$TMP_BUILD/arm64/PortalDrop" \
  "$TMP_BUILD/x86_64/PortalDrop" \
  -output "$STAGE_APP/Contents/MacOS/PortalDrop"

cat > "$STAGE_APP/Contents/Info.plist" << EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleDevelopmentRegion</key>
  <string>en</string>
  <key>CFBundleExecutable</key>
  <string>PortalDrop</string>
  <key>CFBundleIdentifier</key>
  <string>com.portaloneagency.portaldrop.mac</string>
  <key>CFBundleInfoDictionaryVersion</key>
  <string>6.0</string>
  <key>CFBundleName</key>
  <string>PortalDrop</string>
  <key>CFBundlePackageType</key>
  <string>APPL</string>
  <key>CFBundleShortVersionString</key>
  <string>${VERSION}</string>
  <key>CFBundleVersion</key>
  <string>1</string>
  <key>LSMinimumSystemVersion</key>
  <string>14.0</string>
  <key>LSUIElement</key>
  <true/>
  <key>NSLocalNetworkUsageDescription</key>
  <string>PortalDrop uses your local Wi-Fi network to receive screenshots, photos, links, and 2FA codes instantly from your paired Android phone.</string>
  <key>NSBonjourServices</key>
  <array>
    <string>_portaldrop._tcp</string>
  </array>
</dict>
</plist>
EOF

# Strip any extended attributes (e.g. Google Drive / Finder metadata) before signing
xattr -cr "$STAGE_APP" 2>/dev/null || true

# Auto-detect Developer ID Application cert if SIGNING_IDENTITY is unset
IDENTITY="${SIGNING_IDENTITY:-}"
if [[ -z "$IDENTITY" ]]; then
  IDENTITY="$(security find-identity -v -p codesigning 2>/dev/null | awk -F'"' '/Developer ID Application/{print $2; exit}')"
fi

if [[ -n "$IDENTITY" ]]; then
  echo "Signing with Developer ID: $IDENTITY"
  codesign --force --deep --options runtime --timestamp --sign "$IDENTITY" "$STAGE_APP"
else
  echo "Note: No 'Developer ID Application' certificate found in Keychain; using ad-hoc signature."
  codesign --force --deep --sign - "$STAGE_APP"
fi

codesign --verify --deep --strict "$STAGE_APP"

mkdir -p dist
rm -rf "$APP_DIR"
cp -R "$STAGE_APP" "$APP_DIR"

OUT_ZIP="../firebase/public/downloads/PortalDrop-1.0.0-macOS.zip"
rm -f "$OUT_ZIP"
ditto -c -k --norsrc --keepParent "$STAGE_APP" "$OUT_ZIP"

if [[ -n "$IDENTITY" ]] && [[ -n "${NOTARY_PROFILE:-}" ]]; then
  echo "Submitting to Apple Notary service using profile '$NOTARY_PROFILE'..."
  xcrun notarytool submit "$OUT_ZIP" --keychain-profile "$NOTARY_PROFILE" --wait
  xcrun stapler staple "$STAGE_APP"
  rm -rf "$APP_DIR"
  cp -R "$STAGE_APP" "$APP_DIR"
  rm -f "$OUT_ZIP"
  ditto -c -k --norsrc --keepParent "$STAGE_APP" "$OUT_ZIP"
fi

shasum -a 256 "$OUT_ZIP"
echo "Built and packaged $OUT_ZIP successfully!"
