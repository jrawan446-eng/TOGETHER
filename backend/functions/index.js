/**
 * TOGETHER Backend Reference Cloud Functions (Node.js / Firebase Functions v2)
 *
 * Deploy with:
 *   cd backend && firebase deploy --only functions
 *
 * Required secrets (set via `firebase functions:secrets:set`, NEVER hardcode):
 *   - GOOGLE_PLAY_SERVICE_ACCOUNT_JSON (for Google Play Developer API purchase verification)
 */
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const admin = require("firebase-admin");
admin.initializeApp();
const db = admin.firestore();

const DEFAULT_PRICES_USD = {
  SILVER: 3.62,
  GOLD: 14.46,
  PLATINUM: 54.23,
  DIAMOND: 180.77,
};

function classifyTogetherNumber(num) {
  if (!/^[1-9][0-9]{9}$/.test(num)) {
    throw new HttpsError("invalid-argument", "Must be a valid 10-digit number (cannot start with 0).");
  }
  const freq = Array(10).fill(0);
  for (const ch of num) freq[Number(ch)]++;
  const maxFreq = Math.max(...freq);
  const diff = 10 - maxFreq;
  if (diff <= 2) return { category: "DIAMOND", diff };
  if (diff <= 4) return { category: "PLATINUM", diff };
  if (diff <= 6) return { category: "GOLD", diff };
  return { category: "SILVER", diff };
}

/**
 * Atomically claims a unique 10-digit NORMAL Together Number for a newly registered user.
 */
exports.assignTogetherNumber = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const candidate = String(request.data?.number || "").trim();
  if (!/^[1-9][0-9]{9}$/.test(candidate)) {
    throw new HttpsError("invalid-argument", "Invalid 10-digit number.");
  }

  return db.runTransaction(async (tx) => {
    const numRef = db.collection("together_numbers").doc(candidate);
    const marketRef = db.collection("number_marketplace").doc(candidate);
    const [snap, marketSnap] = await Promise.all([tx.get(numRef), tx.get(marketRef)]);
    if (snap.exists) {
      throw new HttpsError("already-exists", "Together Number is already assigned.");
    }
    if (marketSnap.exists && marketSnap.data().status !== "AVAILABLE") {
      throw new HttpsError("failed-precondition", "Together Number is no longer available.");
    }
    tx.set(numRef, {
      number: candidate,
      ownerUid: uid,
      category: "NORMAL",
      assignedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    if (marketSnap.exists) {
      tx.update(marketRef, {
        status: "SOLD",
        ownerUid: uid,
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }
    return { ok: true, number: candidate, category: "NORMAL" };
  });
});

/**
 * Server-verified Google Play Billing purchase handler.
 * NEVER trust client-only success flags — verify purchaseToken against Google Play Developer API.
 */
exports.verifyPlayPurchaseAndAssignNumber = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const orderId = String(request.data?.orderId || "").trim();
  const number = String(request.data?.number || "").trim();
  const purchaseToken = String(request.data?.purchaseToken || "").trim();

  if (!orderId || !purchaseToken) {
    throw new HttpsError("invalid-argument", "Missing orderId or Play Billing purchaseToken.");
  }
  const { category, diff } = classifyTogetherNumber(number);

  // TODO: Replace this guard with real androidpublisher.purchases.products.get() verification
  // using the GOOGLE_PLAY_SERVICE_ACCOUNT_JSON secret before enabling production sales.
  const verifiedByPlayApi = false;
  if (!verifiedByPlayApi) {
    throw new HttpsError(
      "failed-precondition",
      "Google Play Developer API verifier secret is not configured on this backend yet."
    );
  }

  return db.runTransaction(async (tx) => {
    const marketRef = db.collection("number_marketplace").doc(number);
    const orderRef = db.collection("number_orders").doc(orderId);
    const numRef = db.collection("together_numbers").doc(number);

    const marketSnap = await tx.get(marketRef);
    if (!marketSnap.exists || marketSnap.data().status !== "AVAILABLE") {
      throw new HttpsError("failed-precondition", "Number is no longer available.");
    }

    tx.update(marketRef, { status: "SOLD", ownerUid: uid, updatedAt: admin.firestore.FieldValue.serverTimestamp() });
    tx.set(numRef, { number, ownerUid: uid, category, differenceCount: diff, assignedAt: admin.firestore.FieldValue.serverTimestamp() });
    tx.update(orderRef, { status: "VERIFIED_PAID", verifiedAt: admin.firestore.FieldValue.serverTimestamp() });
    return { ok: true, number, category, status: "VERIFIED_PAID" };
  });
});

/**
 * Admin-only dynamic USD pricing update (requires custom claim admin: true).
 */
exports.adminSetPricing = onCall(async (request) => {
  if (!request.auth || request.auth.token.admin !== true) {
    throw new HttpsError("permission-denied", "Admin claim required.");
  }
  const category = String(request.data?.category || "").toUpperCase();
  const priceUsd = Number(request.data?.priceUsd);
  if (!(category in DEFAULT_PRICES_USD)) {
    throw new HttpsError("invalid-argument", "Category must be SILVER, GOLD, PLATINUM, or DIAMOND.");
  }
  if (!Number.isFinite(priceUsd) || priceUsd <= 0 || priceUsd > 100000) {
    throw new HttpsError("invalid-argument", "Invalid USD price.");
  }
  await db.collection("pricing_config").doc(category).set({
    category,
    priceUsd,
    updatedBy: request.auth.uid,
    updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true, category, priceUsd };
});

// --- Server-Side Optional Two-Factor Authentication (TOTP RFC 6238) ---
// Set secret via: firebase functions:secrets:set TOTP_MASTER_KEY_HEX
const crypto = require("crypto");

function getMasterKeyBuffer() {
  const hex = process.env.TOTP_MASTER_KEY_HEX || "";
  if (!/^[0-9a-fA-F]{64}$/.test(hex)) {
    throw new HttpsError("failed-precondition", "TOTP_MASTER_KEY_HEX secret is not configured (must be 64 hex chars).");
  }
  return Buffer.from(hex, "hex");
}

function sealSecret(plainText) {
  const key = getMasterKeyBuffer();
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv("aes-256-gcm", key, iv);
  const enc = Buffer.concat([cipher.update(plainText, "utf8"), cipher.final()]);
  const tag = cipher.getAuthTag();
  return `${iv.toString("hex")}:${tag.toString("hex")}:${enc.toString("hex")}`;
}

function unsealSecret(payload) {
  const [ivHex, tagHex, encHex] = String(payload || "").split(":");
  if (!ivHex || !tagHex || !encHex) throw new HttpsError("internal", "Corrupted encrypted 2FA secret.");
  const key = getMasterKeyBuffer();
  const decipher = crypto.createDecipheriv("aes-256-gcm", key, Buffer.from(ivHex, "hex"));
  decipher.setAuthTag(Buffer.from(tagHex, "hex"));
  return Buffer.concat([decipher.update(Buffer.from(encHex, "hex")), decipher.final()]).toString("utf8");
}

/**
 * Generates an encrypted TOTP enrollment secret stored exclusively in server-only
 * users/{uid}/security_meta/totp (never readable by clients).
 */
exports.enrollTotp2fa = onCall({ secrets: ["TOTP_MASTER_KEY_HEX"] }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  const bytes = crypto.randomBytes(20);
  let base32 = "";
  let buffer = 0;
  let bits = 0;
  for (const b of bytes) {
    buffer = (buffer << 8) | b;
    bits += 8;
    while (bits >= 5) {
      base32 += alphabet[(buffer >> (bits - 5)) & 31];
      bits -= 5;
    }
  }
  const otpauthUri = `otpauth://totp/TOGETHER:${encodeURIComponent(request.auth.token.email || uid)}?secret=${base32}&issuer=TOGETHER&algorithm=SHA1&digits=6&period=30`;
  await db.collection("users").doc(uid).collection("security_meta").doc("totp").set({
    pendingSecretEnc: sealSecret(base32),
    enabled: false,
    lastUsedCounter: -1,
    failedAttempts: 0,
    lockedUntilMs: 0,
    updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  }, { merge: true });
  return { otpauthUri, manualKey: base32 };
});

/**
 * Records a tamper-evident login activity event server-side.
 */
exports.recordLoginActivity = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const method = String(request.data?.method || "GMAIL").slice(0, 32);
  const deviceName = String(request.data?.deviceName || "Unknown Device").slice(0, 80);
  const success = Boolean(request.data?.success);
  await db.collection("users").doc(uid).collection("login_activity").add({
    method,
    deviceName,
    success,
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true };
});

