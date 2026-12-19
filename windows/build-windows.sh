#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
echo "Building PortalDrop for Windows (amd64)..."

if command -v go-winres >/dev/null 2>&1; then
  go-winres make --in winres/winres.json --out rsrc
else
  echo "Note: go-winres not found; building without embedded PE version resource (.syso)."
  echo "Install with: go install github.com/tc-hib/go-winres@latest"
fi

mkdir -p dist
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o dist/PortalDrop.exe .

# Optional Authenticode signing if SIGN_CERT_PFX and SIGN_CERT_PASS are provided
if [[ -n "${SIGN_CERT_PFX:-}" ]] && command -v osslsigncode >/dev/null 2>&1; then
  osslsigncode sign -pkcs12 "$SIGN_CERT_PFX" -pass "${SIGN_CERT_PASS:-}" \
    -n "PortalDrop" -i "https://portaldrop.portaloneagency.com" \
    -t "http://timestamp.digicert.com" \
    -in dist/PortalDrop.exe -out dist/PortalDrop-signed.exe
  mv dist/PortalDrop-signed.exe dist/PortalDrop.exe
  echo "Signed dist/PortalDrop.exe with Authenticode certificate."
fi

cat > dist/README.txt << 'EOF'
PortalDrop for Windows (v1.0.0)
by Portal One Agency

1. Run PortalDrop.exe
2. Your browser will open http://127.0.0.1:47892 with your pairing QR code.
3. Open PortalDrop on Android -> "+ Pair Computer" -> scan the QR code.
4. Keep the PortalDrop window open while working:
   - Screenshots & photos paste straight into Ctrl+V and save to Downloads\PortalDrop.
   - 2FA codes & links copy straight to your clipboard.
EOF

OUT_ZIP="../firebase/public/downloads/PortalDrop-1.0.0-Windows.zip"
rm -f "$OUT_ZIP"
(cd dist && zip -q -9 "../../firebase/public/downloads/PortalDrop-1.0.0-Windows.zip" PortalDrop.exe README.txt)
shasum -a 256 "$OUT_ZIP"
echo "Packaged $OUT_ZIP"
