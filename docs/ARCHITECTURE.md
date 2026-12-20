# TOGETHER Global Cloud Architecture (Part 1 Specification)

This document defines the global, internet-first architecture behind the **TOGETHER** Android application so users in Pakistan (`PK +92`), United Kingdom (`UK +44`), United States (`US +1`), Saudi Arabia (`SA +966`), and every supported country can communicate reliably over any internet connection without requiring a shared Wi-Fi or hotspot.

## Logical Service Separation

| Service | Current Implementation | Production Scaling Target |
|---|---|---|
| **Authentication & Identity** | Firebase Auth + Jetpack Credential Manager (Google Sign-In). Firebase UID is the sole internal account identity; public Together Numbers can never authenticate an account. | Firebase Auth with hardware-backed session revocation and custom admin claims (`request.auth.token.admin == true`). |
| **Primary Database (Source of Truth)** | Named Cloud Firestore database (`ai-studio-android-together-268b857c-8859-4cff-a5e5-33a24bc0edca`) mirrored locally in Room v5 (`together_local.db`) for instant offline UX. | Cloud Firestore / PostgreSQL with multi-region replication and atomic transactions on `together_numbers/{countryIso}_{digits}`. |
| **Cache & Presence Layer** | Room local mirror + in-memory `StateFlow` / `ConcurrentHashMap` deduplication. | Redis Cluster for ephemeral presence, typing indicators, and hot directory lookups. |
| **Global Real-Time Messaging & Signaling** | `CloudSignalingService` (Firestore real-time snapshot listener on `cloud_inbox/{uid}/packets`) as primary cross-network transport, with `P2pSignalingService` (WSS/HTTPS relay) as secondary fallback and LAN NSD strictly as an optional local optimization. | Horizontally scaled WebSocket gateways backed by Pub/Sub / Kafka fan-out. |
| **Voice/Video & NAT Traversal** | Native WebRTC (`stream-webrtc-android`) with STUN discovery (`stun.l.google.com`, `stun2.l.google.com`, `stun.cloudflare.com`) and automatic TURN relay support via `TurnConfig`. | Managed **coturn** TURN/STUN fleet in multiple regions (APAC, EU, NA, MENA) with ephemeral HMAC credentials issued by backend API. |
| **Push Notifications** | `TogetherMessagingService` (Firebase Cloud Messaging). | Server-side FCM trigger on offline `cloud_inbox` writes for instant wake-up delivery. |
| **Object Storage & Media** | Local encrypted cache + WebRTC DataChannel chunked transfer with SHA-256 verification. | Cloud Storage / S3 signed URLs with server-side malware scanning and CDN edge delivery. |
| **Monitoring & Backups** | Structured Logcat diagnostics + Firestore audit collection `number_ownership_history`. | Scheduled automated Firestore/PostgreSQL backups, Cloud Monitoring alerts, and immutable audit trails. |

## International Together Number Identity

- **Internal Identity:** Firebase Auth `uid` (immutable, never derived from the public number).
- **Public Identity:** Country-qualified key `{ISO}_{10_DIGITS}` (for example `PK_1112223333` displayed as `PK +92 | 1112223333`, and `GB_1112223333` displayed as `UK +44 | 1112223333`).
- **7-Tier Pattern Hierarchy (ascending rarity):**
  1. `FREE` — genuinely random digits (PKR 0 / $0.00)
  2. `SILVER` — simple repeated patterns (PKR 1,000 / $3.62)
  3. `GOLD` — ~5–6 matching digits / strong combos (PKR 4,000 / $14.46)
  4. `PLATINUM` — multi-group / 7+ matching patterns such as `1112223345` (PKR 15,000 / $54.23)
  5. `DIAMOND` — 9-of-a-kind, full 10-digit palindrome, alternating 2-digit, mirror half, or 8+ strong cluster (PKR 50,000 / $180.77)
  6. `SUPER DIAMOND` — all 10 digits identical `1111111111`..`9999999999` (PKR 150,000 / $540.00)
  7. `DIAMOND PRO MAX` — `0000000000` exclusively (PKR 500,000 / $1,800.00)
- **Registry Collections:**
  - `together_numbers/{countryIso}_{digits}` — permanent uniqueness lock & ownership state
  - `number_marketplace/{countryIso}_{digits}` — searchable inventory & pricing
  - `number_orders/{orderId}` — purchase order state (`PENDING_VERIFICATION` until backend payment verification)
  - `number_ownership_history/{eventId}` — immutable audit log of assignments/transfers/releases
