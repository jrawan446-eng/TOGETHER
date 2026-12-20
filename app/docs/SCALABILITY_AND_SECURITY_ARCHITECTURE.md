# TOGETHER — Security Posture & Scalability Architecture (Sections 44 & 46)

## 1. Honest Encryption & Security Posture (Section 44)

### What Is Implemented Today
- **Authentication:** Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption`) federated into Firebase Authentication. Anonymous sign-in and insecure email/password bypasses are not used.
- **Database Access Control:** Zero-trust Cloud Firestore rules (`firestore.rules`) enforced against the named Firestore database configured in `R.string.firestore_database_id`. Ownership, friendship/participant membership, non-writable server fields (e.g. `verifiedBadge`), and `PRODUCT` / `social_posts` / `business_catalog` / `work_documents` / `work_spreadsheets` rules are deployed.
- **QR Code Safety:** Both Personal (`together://peer?...`) and Business (`together://business?...`) QR URIs contain strictly public routing/profile metadata and an optional public ECDH key. Zero authentication tokens, passwords, refresh tokens, or private keys are ever embedded in QR codes.
- **Transport Encryption:** HTTPS/TLS for Firebase Firestore, Firebase AI Logic, and Google Sheets REST API v4. WebRTC uses DTLS-SRTP for media streams.
- **Message Payload Encryption (`CryptoManager.kt`):** Uses standard `AES/GCM/NoPadding` (256-bit key, 128-bit authentication tag, random 12-byte IV via `SecureRandom`). When a peer's ECDH public key handshake has completed (`sharedKeyHex` present), messages are sealed in `TG2:` envelopes using the ECDH-derived shared session key.
- **No Embedded Private Secrets:** No privileged backend service account keys, TURN long-term secrets, or private Gemini API keys are hardcoded in the APK. AI requests route through Firebase AI Logic with App Check.

### Honest Limitations (Not Overclaimed)
- **NOT Signal Protocol / Double Ratchet:** The current implementation does **not** provide Double Ratchet per-message key ratcheting, post-compromise security, or full forward secrecy equivalent to Signal Protocol.
- **Pre-Handshake Fallback Key:** When a peer has not yet completed the ECDH key exchange (`sharedKeyHex` blank), `CryptoManager.deriveChatKey` falls back to a deterministic key derived via `SHA-256("TOGETHER_SESSION_KEY_V1:$chatId:$fingerprint")`. Treat pre-handshake fallback as **payload obfuscation, not true end-to-end encryption**.
- **Client-Side Abuse Controls:** Rate limiting, admin custom-claim verification, server-side FCM dispatch, and automated spam moderation require a trusted backend layer (Cloud Functions / Cloud Run) in production.

---

## 2. Backend Scalability & Capacity Plan (Section 46)

### Workload Assumptions (Baseline per User / Day)
| Metric | Assumption | Basis |
|---|---|---|
| DAU / Registered | 35% | Messaging + social super-app global benchmark |
| Peak Concurrent Connections | 12% of DAU (~4.2% of registered) | Evening overlap across PK (UTC+5), SA (UTC+3), UK (UTC+0/+1), US |
| Messages Sent / DAU / Day | 45 msgs | Typical 1:1 + group + business inquiries |
| Peak Msg Burst Factor | 4× average msg/sec | Evening peak & status reaction bursts |
| Audio/Video Call Minutes / DAU / Day | 4.0 min | Blended voice (80%) + video (20%) |
| Calls Needing TURN Relay | 18% | Carrier-grade NAT / strict symmetric NAT (mobile carriers in PK/SA) |
| Blended Relay Bitrate | 450 kbps (audio ~40 kbps, video ~1.2 Mbps) | Adaptive WebRTC bitrate |
| Daily Social/Status Media Upload / DAU | 2.5 MB | Compressed thumbnails/photos + short clips |

### Capacity Tiers
| Tier | Registered | DAU (35%) | Peak Concurrent | Avg Msg/s | Peak Msg/s (4×) | Call Min / Day | TURN Egress Peak (approx) | New Media / Day |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **10K** | 10,000 | 3,500 | 420 | 1.8 | 7.3 | 14,000 | ~11 Mbps | 8.75 GB |
| **100K** | 100,000 | 35,000 | 4,200 | 18.2 | 73 | 140,000 | ~110 Mbps | 87.5 GB |
| **1M** | 1,000,000 | 350,000 | 42,000 | 182 | 729 | 1,400,000 | ~1.1 Gbps | 875 GB |
| **2M** | 2,000,000 | 700,000 | 84,000 | 365 | 1,458 | 2,800,000 | ~2.2 Gbps | 1.75 TB |
| **5M** | 5,000,000 | 1,750,000 | 210,000 | 911 | 3,646 | 7,000,000 | ~5.5 Gbps | 4.38 TB |

### Infrastructure Evolution by Tier
- **10K–100K Users (Current Firebase Foundation + Managed TURN):**
  - Cloud Firestore (named multi-region or `asia-south1`/`europe-west1` closest to PK/UK/SA) with composite indexes on `social_posts(audience, createdAtMs)`, `business_catalog(businessOwnerUid, published, sortOrder)`, and `friend_requests(recipientUid, status)`.
  - Cloud Storage + Firebase App Check for media uploads (required before large HD video playback at scale).
  - Single managed `coturn` / Metered TURN pair in Frankfurt (`eu-central`) + Mumbai/Singapore (`ap-south`/`ap-southeast`) with ephemeral HMAC-SHA1 time-limited credentials issued by a backend endpoint.
- **1M–5M Users (Global Distributed Production Architecture):**
  - **Edge & Signaling:** Regional autoscaled WebSocket/gRPC gateways behind global anycast load balancing (EU, South Asia, Middle East, North America) with sticky session draining.
  - **Hot State & Presence:** Redis Cluster for online/last-seen presence TTLs, typing indicators, unread counters, rate-limit token buckets, and active call signaling routing.
  - **Database Sharding & Read Scaling:** Partitioned/multi-region database with strict time-series partitioning for messages, read replicas for feed/storefront queries, and nightly PITR automated backups.
  - **Async Queues:** Cloud Pub/Sub / Kafka workers decoupling push notification fan-out (FCM), media transcoding (HLS adaptive video for Shorts/Status), content moderation scanning, and audit logging.
  - **Media Storage & CDN:** S3/GCS origin buckets + signed short-lived URLs behind Cloud CDN / Cloudflare across PoPs in Karachi/Mumbai, Riyadh/Dubai, London, and US-East.
  - **Observability:** OpenTelemetry traces, Prometheus/Grafana dashboards (p95 send-to-ack latency, TURN failure %, FCM delivery lag, Firestore read/write cost per DAU), automated rollback alerts, and DR failover runbooks.

---

## 3. Two-Device Testing Disclosure (Section 48)
This build was compiled and verified inside a cloud Linux container with **no Android emulator, no ADB access, and no paired physical devices across Pakistan/UK/USA/Saudi Arabia networks**. End-to-end live two-device WebRTC calling, cross-NAT TURN traversal, real FCM background wakeup, and physical camera QR scanning must be executed on real devices before public release.
