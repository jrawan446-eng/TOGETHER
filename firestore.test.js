const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_1";
const BOB_UID = "bob_uid_2";
const EVE_UID = "eve_uid_3";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("public_directory").get());
  await assertFails(unauth.collection("chats").get());
  await assertFails(unauth.collection("watch_rooms").get());
  await assertFails(unauth.collection("workspaces").get());
});

test("Private user profile enforces owner-only access, no ghost fields, and createdAt immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  const validProfile = {
    userId: ALICE_UID,
    email: "alice@example.com",
    displayName: "Alice",
    username: "alice_w",
    countryCode: "+1",
    phoneNumber: "4155550101",
    e164Phone: "+14155550101",
    phoneVerified: true,
    statusText: "Available on TOGETHER",
    lastSeenVisibility: "EVERYONE",
    whoCanMessage: "EVERYONE",
    readReceiptsEnabled: true,
    darkThemeEnabled: true,
    discoverableByPhone: true,
    avatarColorHex: "#6366F1",
    blockedUids: [],
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validProfile));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: pastDate(1000),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...validProfile,
      isAdmin: true,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      statusText: "Watching a movie!",
      updatedAt: pastDate(500),
    })
  );
});

test("Public directory allows global query while preventing cross-user tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("public_directory").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "alice_w",
      usernameLower: "alice_w",
      displayName: "Alice",
      statusText: "Ready",
      online: true,
      lastSeenVisibility: "EVERYONE",
      avatarColorHex: "#6366F1",
      phoneHash: "abc123hash",
      phoneMasked: "+1 ••• 0101",
      discoverableByPhone: true,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("public_directory").where("usernameLower", "==", "alice_w").limit(10).get()
  );
  await assertFails(
    bobDb.collection("public_directory").get()
  );
  await assertFails(
    bobDb.collection("public_directory").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("Chats and denormalized messages enforce membership and filtered queries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = pastDate();

  const chatPayload = {
    chatType: "DIRECT",
    title: "Alice & Bob",
    createdBy: ALICE_UID,
    memberUids: [ALICE_UID, BOB_UID],
    participantSummary: "Alice, Bob",
    lastMessageText: "",
    lastMessageSenderId: "",
    e2eeEnabled: true,
    e2eeFingerprint: "E2EE-9F2A-11C4",
    disappearingHours: 0,
    pinnedByUids: [],
    archivedByUids: [],
    typingUids: [],
    activeActivityType: "NONE",
    activeSessionId: "",
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(aliceDb.collection("chats").doc("chat_1").set(chatPayload));
  await assertSucceeds(
    bobDb.collection("chats").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(eveDb.collection("chats").get());
  await assertFails(eveDb.collection("chats").doc("chat_1").get());

  // Message create with denormalized memberUids
  await assertSucceeds(
    aliceDb
      .collection("chats")
      .doc("chat_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        chatId: "chat_1",
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID],
        messageType: "TEXT",
        body: "E2EE:encrypted_payload",
        encrypted: true,
        mediaName: "",
        mediaMeta: "",
        replyToId: "",
        replyPreview: "",
        reactionSummary: "",
        edited: false,
        deleted: false,
        deliveryStatus: "SENT",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Bob can query & react, Eve cannot
  await assertSucceeds(
    bobDb
      .collection("chats")
      .doc("chat_1")
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertSucceeds(
    bobDb
      .collection("chats")
      .doc("chat_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        reactionSummary: "❤️:1",
        updatedAt: pastDate(500),
      })
  );
  await assertFails(
    bobDb
      .collection("chats")
      .doc("chat_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        body: "Tampered by Bob",
        updatedAt: pastDate(500),
      })
  );
  await assertFails(
    eveDb.collection("chats").doc("chat_1").collection("messages").doc("msg_1").get()
  );
});

test("Calls enforce terminal ENDED state lock, Dual Screen layouts, and Watch / Workspace / Shared AI rules", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").set({
      hostUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      title: "Dual Screen Sync",
      callType: "DUAL_SCREEN",
      status: "ACTIVE",
      sdpOffer: "v=0",
      sdpAnswer: "",
      screenShareUids: [ALICE_UID, BOB_UID],
      dualLayout: "SPLIT",
      bandwidthMode: "AUTO",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("calls").doc("call_1").update({
      dualLayout: "PIP",
      bandwidthMode: "LOW",
      updatedAt: pastDate(500),
    })
  );

  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").update({
      status: "ENDED",
      sdpAnswer: "v=0-ans",
      updatedAt: pastDate(400),
    })
  );

  // Terminal state lock: ENDED calls cannot be modified
  await assertFails(
    aliceDb.collection("calls").doc("call_1").update({
      dualLayout: "FULL_SWITCH",
      updatedAt: pastDate(300),
    })
  );

  // Watch room host lock enforcement
  await assertSucceeds(
    aliceDb.collection("watch_rooms").doc("watch_1").set({
      hostUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      title: "Movie Night",
      privacy: "FRIENDS",
      watchMode: "SYNC_VIDEO",
      videoTitle: "Blender Open Movie",
      youtubeVideoId: "aqz-KE-bpKQ",
      playbackState: "PAUSED",
      positionMs: 0,
      hostLocked: true,
      inviteCode: "TOG429",
      latestReaction: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // HostLocked = true prevents Bob from seeking/pausing, but allows reaction
  await assertFails(
    bobDb.collection("watch_rooms").doc("watch_1").update({
      playbackState: "PLAYING",
      positionMs: 12000,
      youtubeVideoId: "aqz-KE-bpKQ",
      videoTitle: "Blender Open Movie",
      watchMode: "SYNC_VIDEO",
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    bobDb.collection("watch_rooms").doc("watch_1").update({
      latestReaction: "🔥",
      updatedAt: pastDate(500),
    })
  );

  // Workspace & Shared AI membership checks
  await assertSucceeds(
    aliceDb.collection("workspaces").doc("ws_1").set({
      ownerUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      title: "Launch Sprint",
      sharedNotes: "Initial notes",
      sharedLinks: "",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("workspaces").doc("ws_1").update({
      sharedNotes: "Updated collaboratively by Bob",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(eveDb.collection("workspaces").doc("ws_1").get());

  await assertSucceeds(
    aliceDb.collection("shared_ai_sessions").doc("ai_1").set({
      ownerUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      title: "Product Brainstorm",
      mode: "BRAINSTORM",
      contextConsentGranted: true,
      linkedChatId: "chat_1",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb
      .collection("shared_ai_sessions")
      .doc("ai_1")
      .collection("turns")
      .doc("t_1")
      .set({
        sessionId: "ai_1",
        authorUid: BOB_UID,
        authorName: "Bob",
        memberUids: [ALICE_UID, BOB_UID],
        role: "user",
        text: "Suggest 3 launch taglines",
        createdAt: now,
      })
  );
});

test("Statuses enforce author ownership, bounded listing, viewer tracking, video fields, and delete restrictions", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertFails(unauth.collection("statuses").limit(10).get());

  await assertSucceeds(
    aliceDb.collection("statuses").doc("st_1").set({
      authorUid: ALICE_UID,
      authorName: "Alice",
      authorUsername: "alice_w",
      authorAvatarColorHex: "#6366F1",
      mediaType: "VIDEO",
      caption: "Sunset walk",
      imageBase64: "dGh1bWJuYWlsX2RhdGE=",
      videoUri: "content://media/external/video/media/42",
      videoDurationMs: 12000,
      bgColorHex: "#14B8A6",
      visibility: "CONTACTS_EXCEPT",
      allowedUids: [],
      excludedUids: ["eve_uid_3"],
      viewerUids: [],
      viewerEntries: [],
      reactionSummary: "",
      expiresAtMs: Date.now() + 86400000,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bounded list succeeds, unbounded list fails
  await assertSucceeds(bobDb.collection("statuses").limit(30).get());
  await assertFails(bobDb.collection("statuses").get());

  // Bob can record view + viewerEntries and reaction, cannot edit Alice's caption or delete Alice's status
  await assertSucceeds(
    bobDb.collection("statuses").doc("st_1").update({
      viewerUids: [BOB_UID],
      viewerEntries: [`${BOB_UID}|Bob|${Date.now()}`],
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    bobDb.collection("statuses").doc("st_1").update({
      reactionSummary: "🔥",
      updatedAt: pastDate(400),
    })
  );
  await assertFails(
    bobDb.collection("statuses").doc("st_1").update({
      caption: "Hijacked status",
      updatedAt: pastDate(300),
    })
  );
  await assertSucceeds(
    aliceDb.collection("statuses").doc("st_1").update({
      visibility: "ONLY_SHARE_WITH",
      allowedUids: [BOB_UID],
      excludedUids: [],
      updatedAt: pastDate(250),
    })
  );
  await assertFails(bobDb.collection("statuses").doc("st_1").delete());
  await assertSucceeds(aliceDb.collection("statuses").doc("st_1").delete());
});

