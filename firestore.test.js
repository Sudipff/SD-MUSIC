const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated user: cannot read, list, write, or delete liked tracks", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const trackRef = unauthDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("liked_tracks")
    .doc("dQw4w9WgXcQ");

  await assertFails(trackRef.get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("liked_tracks").get()
  );
  await assertFails(
    trackRef.set({
      userId: ALICE_UID,
      videoId: "dQw4w9WgXcQ",
      title: "Never Gonna Give You Up",
      artist: "Rick Astley",
      thumbnail: "https://example.com/thumb.jpg",
      likedAtMs: Date.now(),
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(trackRef.delete());
});

test("Authenticated owner: valid Kotlin-aligned create, list, partial update, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const collectionRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("liked_tracks");

  // Minimal required payload (optional fields omitted via .filterValues { it != null })
  await assertSucceeds(
    collectionRef.doc("vid_abc-123").set({
      userId: ALICE_UID,
      videoId: "vid_abc-123",
      title: "Sample Song",
      artist: "Sample Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Full payload with optional fields
  await assertSucceeds(
    collectionRef.doc("dQw4w9WgXcQ").set({
      userId: ALICE_UID,
      videoId: "dQw4w9WgXcQ",
      title: "Full Track",
      artist: "Known Artist",
      thumbnail: "https://example.com/art.jpg",
      duration: "3:32",
      durationSeconds: 212,
      albumName: "Whenever You Need Somebody",
      albumBrowseId: "MPREb_12345",
      artistBrowseId: "UC12345_abc",
      likedAtMs: 1700000005000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // List query matching FirestoreLikedTracksRepository.observeLikedTracks
  await assertSucceeds(collectionRef.get());
  await assertSucceeds(collectionRef.doc("dQw4w9WgXcQ").get());

  // Partial update preserving immutable fields (userId, videoId, createdAt)
  await assertSucceeds(
    collectionRef.doc("dQw4w9WgXcQ").update({
      title: "Full Track (Remastered)",
      likedAtMs: 1700000010000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Unlike / delete
  await assertSucceeds(collectionRef.doc("vid_abc-123").delete());
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's liked tracks", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("liked_tracks")
      .doc("track_1")
      .set({
        userId: ALICE_UID,
        videoId: "track_1",
        title: "Alice Favorite",
        artist: "Artist A",
        thumbnail: "https://example.com/a.jpg",
        likedAtMs: 1700000000000,
        createdAt: new Date(Date.now() - 5000),
        updatedAt: new Date(Date.now() - 5000),
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceTrackRef = bobDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("liked_tracks")
    .doc("track_1");

  await assertFails(aliceTrackRef.get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("liked_tracks").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("liked_tracks")
      .doc("track_2")
      .set({
        userId: BOB_UID,
        videoId: "track_2",
        title: "Hijack",
        artist: "Bob",
        thumbnail: "",
        likedAtMs: 1700000000000,
        createdAt: new Date(Date.now() - 1000),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertFails(
    aliceTrackRef.update({
      title: "Tampered",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceTrackRef.delete());

  // Alice spoofing Bob's userId inside Alice's own subcollection must fail
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("liked_tracks")
      .doc("spoof_1")
      .set({
        userId: BOB_UID,
        videoId: "spoof_1",
        title: "Spoof",
        artist: "Alice",
        thumbnail: "",
        likedAtMs: 1700000000000,
        createdAt: new Date(Date.now() - 1000),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
});

test("Schema & Red-Team checks: reject extra/ghost keys, @DocumentId id, future timestamps, immutable edits, and bad bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const collectionRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("liked_tracks");

  // 1. Reject extra @DocumentId `id` field
  await assertFails(
    collectionRef.doc("doc_with_id").set({
      id: "doc_with_id",
      userId: ALICE_UID,
      videoId: "doc_with_id",
      title: "Song",
      artist: "Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 2. Reject ghost field
  await assertFails(
    collectionRef.doc("doc_ghost").set({
      userId: ALICE_UID,
      videoId: "doc_ghost",
      title: "Song",
      artist: "Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      isVerified: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 3. Reject mismatched videoId vs document ID
  await assertFails(
    collectionRef.doc("doc_a").set({
      userId: ALICE_UID,
      videoId: "doc_b",
      title: "Song",
      artist: "Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 4. Reject invalid document ID characters
  await assertFails(
    collectionRef.doc("invalid.id$here").set({
      userId: ALICE_UID,
      videoId: "invalid.id$here",
      title: "Song",
      artist: "Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 5. Reject tampered future timestamp
  await assertFails(
    collectionRef.doc("doc_future").set({
      userId: ALICE_UID,
      videoId: "doc_future",
      title: "Song",
      artist: "Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // 6. Reject explicit null optional field (Kotlin omits nulls via filterValues)
  await assertFails(
    collectionRef.doc("doc_null_opt").set({
      userId: ALICE_UID,
      videoId: "doc_null_opt",
      title: "Song",
      artist: "Artist",
      thumbnail: "",
      duration: null,
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 7. Reject oversized title (> 300 chars)
  await assertFails(
    collectionRef.doc("doc_long_title").set({
      userId: ALICE_UID,
      videoId: "doc_long_title",
      title: "A".repeat(301),
      artist: "Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 8. Setup valid doc and reject immutable createdAt / userId update
  await assertSucceeds(
    collectionRef.doc("doc_immut").set({
      userId: ALICE_UID,
      videoId: "doc_immut",
      title: "Original",
      artist: "Artist",
      thumbnail: "",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    collectionRef.doc("doc_immut").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    collectionRef.doc("doc_immut").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    collectionRef.doc("doc_immut").update({
      title: "",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
