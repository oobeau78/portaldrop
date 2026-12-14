# PortalDrop Desktop Release & Code-Signing Guide (macOS & Windows)

This guide sets up **production-grade code signing, notarization, and GitHub Releases** for the **macOS** and **Windows** desktop companions linked from `https://portaldrop.portaloneagency.com`, so downloads pass **Google Chrome Safe Browsing**, **macOS Gatekeeper**, **Windows SmartScreen**, and **corporate malware protection** without warnings.

> Note: Neither platform requires submitting to the Mac App Store or Microsoft Store—these are direct-download website certificates.

---

## 1. Create the GitHub Repo & Push

```bash
git init -b main
git add .
git commit -m "feat: add desktop release & signing pipeline"
gh repo create oobeau78/portaldrop --public --source=. --push
```

*(A public repo lets anyone download from `github.com/oobeau78/portaldrop/releases/latest/download/...` with GitHub's high Safe Browsing domain reputation. If you prefer a private source repo, create a separate public `portaldrop-releases` repo for hosting release binaries.)*

---

## 2. macOS Signing & Notarization (Apple Developer Program — \$99/yr)

1. Enroll at [developer.apple.com](https://developer.apple.com/programs/) (Individual or Organization — Portal One Agency LLC).
2. In **Certificates, Identifiers & Profiles → Certificates**, create a **Developer ID Application** certificate (not "Mac App Distribution").
3. Download the `.cer`, double-click to import into **Keychain Access**, then export the certificate + private key as `developer-id.p12` with a strong password.
4. Encode the `.p12` to Base64:
   ```bash
   base64 -i developer-id.p12 | pbcopy
   ```
5. Create an **App-Specific Password** at [account.apple.com](https://account.apple.com) (Sign-In and Security → App-Specific Passwords) for `notarytool`.
6. Add these **GitHub Repository Secrets** (`Settings → Secrets and variables → Actions`):

| Secret | Value |
|---|---|
| `APPLE_CERT_P12_BASE64` | Base64 output from step 4 |
| `APPLE_CERT_PASSWORD` | Password used when exporting `developer-id.p12` |
| `APPLE_NOTARY_APPLE_ID` | Your Apple Developer email |
| `APPLE_NOTARY_TEAM_ID` | 10-character Team ID from developer.apple.com |
| `APPLE_NOTARY_APP_PASSWORD` | App-Specific Password from step 5 |

---

## 3. Windows Code Signing (Microsoft Azure Trusted Signing — ~\$9.99/mo)

Azure Trusted Signing is Microsoft's cloud Authenticode service and provides the fastest SmartScreen & Defender trust for website-downloaded `.exe` files.

1. In the [Azure Portal](https://portal.azure.com), create a **Trusted Signing Account** (Basic tier, ~\$9.99/mo).
2. Complete **Identity Validation** (Individual or Organization — Portal One Agency LLC) and create a **Public Trust** Certificate Profile.
3. Create an App Registration (Service Principal) in Microsoft Entra ID with the **Trusted Signing Certificate Profile Signer** role on the Trusted Signing Account.
4. Add these **GitHub Repository Secrets**:

| Secret | Value |
|---|---|
| `AZURE_TENANT_ID` | Entra ID Directory (tenant) ID |
| `AZURE_CLIENT_ID` | App Registration Application (client) ID |
| `AZURE_CLIENT_SECRET` | App Registration Client Secret |
| `AZURE_SIGNING_ENDPOINT` | Regional endpoint URL (e.g. `https://eus.codesigning.azure.net/`) |
| `AZURE_SIGNING_ACCOUNT` | Trusted Signing Account name |
| `AZURE_SIGNING_CERT_PROFILE` | Certificate Profile name |

---

## 4. Cut a Signed Release

Push a version tag:

```bash
git tag v1.0.1
git push origin v1.0.1
```

GitHub Actions (`.github/workflows/release-desktop.yml`) will automatically:
1. Build, sign, notarize, and staple **`PortalDrop-macOS.dmg`** (universal `arm64` + `x86_64`).
2. Run Go unit tests, embed `Portal One Agency` PE metadata + manifest, build, and Authenticode-sign **`PortalDrop-Windows.exe`** and **`PortalDrop-Windows.zip`**.
3. Generate **`SHA256SUMS.txt`** and publish everything to **GitHub Releases**.

---

## 5. Point the Landing Page to GitHub Releases & Verify Domain

1. Once `v1.0.1` is published, update the download links in `firebase/public/index.html` to:
   * Mac: `https://github.com/oobeau78/portaldrop/releases/latest/download/PortalDrop-macOS.dmg`
   * Windows: `https://github.com/oobeau78/portaldrop/releases/latest/download/PortalDrop-Windows.exe`
   * Checksums: `https://github.com/oobeau78/portaldrop/releases/latest/download/SHA256SUMS.txt`
2. Redeploy Firebase Hosting:
   ```bash
   cd firebase && firebase deploy --only hosting --project portaldrop-relay
   ```
3. Always share **`https://portaldrop.portaloneagency.com`** (not `portaldrop-relay.web.app`), and verify `portaldrop.portaloneagency.com` in **Google Search Console** so you can monitor Safe Browsing status.
