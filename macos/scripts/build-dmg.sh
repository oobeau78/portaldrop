#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

VERSION="${VERSION:-1.0.0}"
APP_DIR="dist/PortalDrop.app"
DMG_STAGE="/tmp/portaldrop-dmg-stage"
OUT_DMG="${OUT_DMG:-dist/PortalDrop-${VERSION}-macOS.dmg}"

if [[ ! -d "$APP_DIR" ]]; then
  echo "Error: $APP_DIR not found. Run ./macos/scripts/build-app.sh first." >&2
  exit 1
fi

rm -rf "$DMG_STAGE" "$OUT_DMG"
mkdir -p "$DMG_STAGE"
cp -R "$APP_DIR" "$DMG_STAGE/PortalDrop.app"
ln -s /Applications "$DMG_STAGE/Applications"

echo "Creating compressed DMG at $OUT_DMG..."
hdiutil create \
  -volname "PortalDrop ${VERSION}" \
  -srcfolder "$DMG_STAGE" \
  -ov -format UDZO \
  -imagekey zlib-level=9 \
  "$OUT_DMG"

# Auto-detect Developer ID Application cert if SIGNING_IDENTITY is unset
IDENTITY="${SIGNING_IDENTITY:-}"
if [[ -z "$IDENTITY" ]]; then
  IDENTITY="$(security find-identity -v -p codesigning 2>/dev/null | awk -F'"' '/Developer ID Application/{print $2; exit}')"
fi

if [[ -n "$IDENTITY" ]]; then
  echo "Signing DMG with Developer ID: $IDENTITY"
  codesign --force --timestamp --sign "$IDENTITY" "$OUT_DMG"
  codesign --verify --verbose=2 "$OUT_DMG"

  if [[ -n "${NOTARY_PROFILE:-}" ]]; then
    echo "Notarizing DMG via keychain profile '$NOTARY_PROFILE'..."
    xcrun notarytool submit "$OUT_DMG" --keychain-profile "$NOTARY_PROFILE" --wait
    xcrun stapler staple "$OUT_DMG"
    xcrun stapler validate "$OUT_DMG"
    spctl -a -t open --context context:primary-signature -v "$OUT_DMG"
  elif [[ -n "${APPLE_NOTARY_APPLE_ID:-}" ]] && [[ -n "${APPLE_NOTARY_TEAM_ID:-}" ]] && [[ -n "${APPLE_NOTARY_APP_PASSWORD:-}" ]]; then
    echo "Notarizing DMG via Apple ID credentials..."
    xcrun notarytool submit "$OUT_DMG" \
      --apple-id "$APPLE_NOTARY_APPLE_ID" \
      --team-id "$APPLE_NOTARY_TEAM_ID" \
      --password "$APPLE_NOTARY_APP_PASSWORD" \
      --wait
    xcrun stapler staple "$OUT_DMG"
    xcrun stapler validate "$OUT_DMG"
    spctl -a -t open --context context:primary-signature -v "$OUT_DMG"
  else
    echo "Warning: DMG is signed but NOT notarized (set NOTARY_PROFILE or APPLE_NOTARY_* env vars)."
  fi
else
  echo "Note: No 'Developer ID Application' certificate found; DMG is unsigned."
fi

shasum -a 256 "$OUT_DMG"
echo "DMG ready: $OUT_DMG"
