# TOGETHER — Setup, Backend Deployment & Two-Phone Testing Guide

This document covers the architecture, external credentials required for full production services, security notes, and a two-phone testing checklist for **TOGETHER** (`com.aistudio.together.vkpwqr`).

---

## 1. Navigation Shell & Core Modules
- **Bottom Navigation (exact 5 items)**: `Chat` | `Calls` | **central circular `TOGETHER`** | `Work` (`Together Work`) | `Stream` (`Together Stream`). No AI tab is placed in the bottom navigation bar.
- **Top Bar**:
  - **Top-Left**: Profile avatar button (opens Profile, unique 10-digit Together Number, Contacts, QR Discovery, Marketplace shortcut, Settings).
  - **Top-Right**: Status icon (opens dedicated 24-hour Status Stories section), QR Scanner shortcut, and overflow menu (Marketplace, Admin Console, Settings sections, Log Out).
- **In-Chat AI Assistant**: Accessible directly inside the **Chat** tab (and inside individual chats) with separate AI history — never mixed into private peer messages.

---

## 2. Together Number System & Classification Formula
Every user receives a unique 10-digit **Together Number**.
- **Formula**: `Difference Count = 10 - maxDigitFrequency`
  - **Diamond**: `0–2` (default `$180.77 USD`)
  - **Platinum**: `3–4` (default `$54.23 USD`)
  - **Gold**: `5–6` (default `$14.46 USD`)
  - **Silver**: `7–9` (default `$3.62 USD`)
  - **Normal**: Standard free registration number
- Prices are stored dynamically in `pricing_config` (configurable from the Admin Console; production mutations require the Firebase Auth custom claim `admin: true`).

---

## 3. External Services Requiring Your Credentials (Production)
The debug APK works directly on-device and across phones via **LAN NSD P2P + E2EE zero-storage relay (`ntfy.sh`) + WebRTC**. To enable optional production cloud billing, ads, and backend APIs, configure:

1. **Firebase API Key Error Fix (`API key not valid`)**
   - In the attached screenshot, Production Firebase Auth returned `API key not valid`. Verify that your `app/google-services.json` belongs to an active Firebase project (`gen-lang-client-0593046714`) with **Identity Toolkit API** enabled and unrestricted/matching Android package `com.aistudio.together.vkpwqr` + SHA-1/SHA-256 fingerprints.
   - Standard **Zero-OTP P2P Identity** registration and login work immediately on both phones without getting blocked on Firebase Auth or Google Sign-In.
2. **Firebase Firestore Rules & Cloud Functions**
   - Deploy rules: `firebase deploy --only firestore:rules`
   - Deploy functions in `/backend/functions/index.js`: `firebase deploy --only functions`
   - Grant admin claim to your admin account (`jrawan446@gmail.com`) via Firebase Admin SDK (`admin.auth().setCustomUserClaims(uid, { admin: true })`).
3. **Google Play Billing (Premium Number USD Sales)**
   - Create managed in-app products in Play Console: `together_num_silver`, `together_num_gold`, `together_num_platinum`, `together_num_diamond`.
   - Set `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` secret in Firebase Functions and implement the `androidpublisher` call inside `verifyPlayPurchaseAndAssignNumber`.
   - Client orders intentionally stay in `PENDING_VERIFICATION` until the backend confirms payment — never bypass server-side verification.
4. **Google AdMob**
   - Add your AdMob App ID in `AndroidManifest.xml` and Ad Unit IDs before enabling `ADMOB_CONFIGURED = true` in `MonetizationManager.kt`.
   - Ads are **strictly blocked** on calls, video meetings, Together Stream playback, Word document editing, and Excel spreadsheet editing.
5. **Optional TURN Server (Cross-NAT Fallback)**
   - WebRTC prefers direct P2P using STUN. For strict carrier NAT networks where direct P2P fails, enter your TURN URL/credentials in **Settings**.

---

## 4. Two-Phone Physical Testing Checklist
1. Install `app/build/outputs/apk/debug/app-debug.apk` on **Phone A** and **Phone B**.
2. Register two different users (e.g. `@alice` and `@bob`) using mobile numbers and passwords. Confirm each receives a **10-digit Together Number** inside top-left Profile.
3. Connect both phones to Wi-Fi (or mobile data). Open **QR Icon** on Phone A, scan from Phone B, and verify both appear as contacts.
4. **Chat & E2EE**: Send text, image, voice note, reply, reaction, delete, and verify delivery/read ticks on both phones.
5. **AI in Chat**: Tap **TOGETHER AI Assistant** card inside Chat tab and confirm AI opens separately from private chats.
6. **Voice & Video Calls**: Start a 1-to-1 voice call and video call between Phone A & B; verify accept/reject, mute, camera toggle, front/rear switch, speaker route, and duration.
7. **Status**: Open top-right **Status** icon, post a text/photo status, view it from the other phone, verify viewer tracking & delete.
8. **Together Work**:
   - Create a **Word Document**, test H1/H2/Bullet/Bold/Italic/Underline/Alignment, save snapshot, check Version History.
   - Create a **Spreadsheet**, enter numbers in `A1:A3` and `=SUM(A1:A3)`, `=AVERAGE(A1:A3)`, `=MIN(A1:A3)`, `=MAX(A1:A3)`, `=COUNT(A1:A3)` in `A4:A8`, verify live results.
   - Upload a file via **Shared Files**, rename and delete it.
   - Start a **Work Meeting** and tap **Docs** to edit documents while the call remains minimized and live.
9. **Together Stream**: Create a watch room, load a YouTube video, play/pause/seek, and send live messages in **Room Chat**.
10. **Marketplace & Admin**: Open **Numbers Market**, test the 10-digit availability & formula checker, submit a `PENDING_VERIFICATION` order, then inspect Pricing/Numbers/Orders/Reports/Health in **Admin Console**.
