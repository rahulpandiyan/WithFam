# WithFam — Google Play Store & Security Release Checklist

This checklist reflects the **implemented and verified** state of WithFam (`withfam-ec54d`) as of Wave 6.

## 1. Live Compliance URLs (Deployed on Firebase Hosting)
- **Privacy Policy:** `https://withfam-ec54d.web.app/privacy/`
- **Web Account Deletion URL:** `https://withfam-ec54d.web.app/delete-account/`
- **Guest Trip Link Viewer (`FR-34`):** `https://withfam-ec54d.web.app/trip/<token>` (`X-Robots-Tag: noindex, nofollow, noarchive`, zero cookies/analytics)
- **In-App Account Deletion (`FR-27`):** `Settings → Personal details → Delete account & data`
- **In-App Data Export (`FR-27`):** `Settings → Personal details → Export my data (JSON)` (excludes PIN hashes, encryption keys, and auth tokens)

## 2. Android Security & Manifest Posture (Verified)
- `android:usesCleartextTraffic="false"` — HTTPS/TLS enforced in transit.
- `android:allowBackup="false"`, `android:fullBackupContent="@xml/backup_rules"`, `android:dataExtractionRules="@xml/data_extraction_rules"` — all app data excluded from Android cloud backup and device-to-device transfer.
- `android.permission.READ_CONTACTS` **removed** — uses Android's system Contact Picker (`Intent.ACTION_PICK`) directly with temporary per-contact read access only.
- `WithFamCrypto` — hardware-backed Android Keystore `AES-256-GCM` (`wfenc1:`) with fresh 12-byte IVs, 128-bit GCM tag, AAD binding, and `#k=` QR key-exchange helpers.
- `MedicalIdStore` — double-sealed locally with `WithFamCrypto.encryptLocal` (never uploaded, zero Health Connect access).
- `NearbyDiskCache` — migrated off plaintext `SharedPreferences` to `EncryptedCheckInQueueStore` (legacy plaintext file wiped on init).
- `DuressPinStore` — salted SHA-256 hashes only (never plaintext).
- Hardcoded API/private key scan across `android/src/main/kotlin/*.kt` — **0 hits**.

## 3. Google Play Console Declarations (Manual Steps Before Publish)
- **Data Safety form:**
  - Data collected: **Precise & Approximate location** (App functionality & safety), **Personal info** (Email, Name, optional Phone), **Device or other IDs** (FCM push token).
  - Data encrypted in transit: **Yes**.
  - Users can request data deletion: **Yes** (paste `https://withfam-ec54d.web.app/delete-account/`).
  - Data sold / shared with ad networks or data brokers: **No**.
  - Note: Medical ID is strictly optional, device-local only, never uploaded or accessed by WithFam servers.
- **Permissions Declaration — Background Location (`ACCESS_BACKGROUND_LOCATION`):**
  - Core purpose: Voluntary adult family safety (saved-place arrival/departure alerts, live circle map, SOS).
  - Attach a 30–60 s screen recording showing: in-app prominent disclosure → user taps continue → system location prompt → live sharing active → pause/Bubble control.
- **Health Apps Declaration:**
  - Complete accurately (no Health Connect integration, no diagnosis, no medical advice — optional user-entered ICE text stored locally only).
- **Target Audience & Content:**
  - **18+ (Adult-only)** voluntary safety circles (do not list under-13 children).

## 4. Azure Relay Server Hygiene (`20.205.47.8`)
Already verified secure:
- `withfam-relay.service` runs as unprivileged `withfam:withfam` with `NoNewPrivileges=true`, `PrivateTmp=true`, `ProtectHome=true`, `ProtectSystem=strict`, `UMask=0077`.
- `/opt/withfam` (`750 root:withfam`), `credentials.json` (`640 root:withfam`), `relay.jar` (`640 root:withfam`).
- Binds strictly to `127.0.0.1:8082` and logs **zero PII** (no GPS, phone, email, or FCM tokens).

Manual owner actions recommended:
1. Enable `ufw` (allowing only `22`, `80`, `443`) or confirm Azure NSG blocks MySQL (`3306`) and port `2801` from the public internet.
2. Delete the stray 0-byte file in `~/` from Jul 19 whose filename looks like a plaintext password (unrelated project) and rotate that password if still used anywhere.

## 5. Remaining Physical-Device Release Gates
- Run the 6-phone India OEM battery & background delivery test matrix (Xiaomi/Redmi, Vivo/iQOO, Realme, OnePlus, Samsung, Pixel).
- Complete signed Play Store App Bundle (`.aab`) upload on Internal Testing track with Crashlytics/error monitoring review (opt-in, zero PII).
