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

test("Unauthenticated user: cannot read, list, write, or delete any user data or settings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceRoot = unauthDb.collection("users").doc(ALICE_UID);

  await assertFails(aliceRoot.collection("liked_tracks").doc("dQw4w9WgXcQ").get());
  await assertFails(aliceRoot.collection("liked_tracks").get());
  await assertFails(aliceRoot.collection("disliked_tracks").get());
  await assertFails(aliceRoot.collection("playlists").get());
  await assertFails(aliceRoot.collection("listening_history").get());
  await assertFails(aliceRoot.collection("deleted_lyrics").get());
  await assertFails(aliceRoot.collection("settings").doc("preferences").get());

  await assertFails(
    aliceRoot.collection("liked_tracks").doc("dQw4w9WgXcQ").set({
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
  await assertFails(aliceRoot.collection("playlists").doc("pl_1").delete());
});

test("Authenticated owner: valid Kotlin-aligned create, list, partial update, and delete succeed for liked & disliked tracks", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const likedRef = aliceDb.collection("users").doc(ALICE_UID).collection("liked_tracks");
  const dislikedRef = aliceDb.collection("users").doc(ALICE_UID).collection("disliked_tracks");

  await assertSucceeds(
    likedRef.doc("dQw4w9WgXcQ").set({
      userId: ALICE_UID,
      videoId: "dQw4w9WgXcQ",
      title: "Full Track",
      artist: "Known Artist",
      thumbnail: "https://example.com/art.jpg",
      duration: "3:32",
      durationSeconds: 212,
      albumName: "Album Name",
      albumBrowseId: "MPREb_12345",
      artistBrowseId: "UC12345_abc",
      likedAtMs: 1700000005000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    dislikedRef.doc("bad_vid-01").set({
      userId: ALICE_UID,
      videoId: "bad_vid-01",
      title: "Skip Track",
      artist: "Some Artist",
      thumbnail: "",
      dislikedAtMs: 1700000005000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(likedRef.get());
  await assertSucceeds(dislikedRef.get());

  await assertSucceeds(
    likedRef.doc("dQw4w9WgXcQ").update({
      title: "Full Track (Remastered)",
      likedAtMs: 1700000010000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(dislikedRef.doc("bad_vid-01").delete());
});

test("Authenticated owner: playlist create, batched playlist+track, rename, track removal, and orphan track rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const playlistsRef = aliceDb.collection("users").doc(ALICE_UID).collection("playlists");
  const plId = "550e8400-e29b-41d4-a716-446655440000";

  // Adding a track to a non-existent playlist must fail (existsAfter gate)
  await assertFails(
    playlistsRef.doc("missing_pl").collection("tracks").doc("vid_1").set({
      userId: ALICE_UID,
      playlistId: "missing_pl",
      videoId: "vid_1",
      title: "Orphan Track",
      artist: "Artist",
      thumbnail: "",
      position: 0,
      addedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Atomic batch create: playlist + initial track succeeds
  const batch = aliceDb.batch();
  batch.set(playlistsRef.doc(plId), {
    userId: ALICE_UID,
    playlistId: plId,
    name: "Late Night Vibes",
    createdAtMs: 1700000000000,
    updatedAtMs: 1700000000000,
    createdAt: created,
    updatedAt: created,
  });
  batch.set(playlistsRef.doc(plId).collection("tracks").doc("vid_1"), {
    userId: ALICE_UID,
    playlistId: plId,
    videoId: "vid_1",
    title: "Track One",
    artist: "Artist One",
    thumbnail: "https://example.com/1.jpg",
    position: 0,
    addedAtMs: 1700000000000,
    createdAt: created,
    updatedAt: created,
  });
  await assertSucceeds(batch.commit());

  await assertSucceeds(playlistsRef.get());
  await assertSucceeds(playlistsRef.doc(plId).collection("tracks").get());

  // Rename playlist preserving immutable createdAtMs and createdAt
  await assertSucceeds(
    playlistsRef.doc(plId).update({
      name: "Midnight Drive",
      updatedAtMs: 1700000009000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Mutating immutable createdAtMs fails
  await assertFails(
    playlistsRef.doc(plId).update({
      createdAtMs: 1700000009999,
      updatedAtMs: 1700000009999,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(playlistsRef.doc(plId).collection("tracks").doc("vid_1").delete());
  await assertSucceeds(playlistsRef.doc(plId).delete());
});

test("Authenticated owner: history, deleted lyrics, and full user preferences sync & validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const aliceRoot = aliceDb.collection("users").doc(ALICE_UID);

  // Listening history
  const histDoc = aliceRoot.collection("listening_history").doc("song_a");
  await assertSucceeds(
    histDoc.set({
      userId: ALICE_UID,
      videoId: "song_a",
      title: "First Song",
      artist: "Artist A",
      thumbnail: "",
      playedAtMs: 1700000000000,
      playCount: 1,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    histDoc.update({
      playedAtMs: 1700000050000,
      playCount: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Deleted lyrics
  await assertSucceeds(
    aliceRoot.collection("deleted_lyrics").doc("song_a").set({
      userId: ALICE_UID,
      videoId: "song_a",
      deletedAtMs: 1700000060000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // User preferences
  const prefsDoc = aliceRoot.collection("settings").doc("preferences");
  await assertSucceeds(
    prefsDoc.set({
      userId: ALICE_UID,
      searchSource: "ytmusic",
      selectedLanguages: ["bengali", "hindi"],
      preferredAudioQuality: 192,
      themeMode: "dark",
      appMode: "music",
      nowPlayingStyle: "apple_music",
      appIconStyle: "liquid_glass",
      lyricsStyle: "apple_music",
      animatedLyricsBackground: true,
      pulseToTheBeat: false,
      endlessQueue: true,
      strictPlaylistMatch: false,
      keepPlaybackWhenAppClosed: true,
      mainLyricsProvider: "auto",
      skipSilenceEnabled: false,
      displayName: "Sudip",
      preferencesUpdatedAtMs: 1700000070000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(prefsDoc.get());

  await assertSucceeds(
    prefsDoc.update({
      themeMode: "light",
      preferredAudioQuality: 320,
      pulseToTheBeat: true,
      strictPlaylistMatch: true,
      keepPlaybackWhenAppClosed: false,
      skipSilenceEnabled: true,
      preferencesUpdatedAtMs: 1700000080000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid enum, wrong settingId, oversized language list, or ghost field
  await assertFails(
    prefsDoc.update({
      themeMode: "neon_invalid",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceRoot.collection("settings").doc("other_doc").set({
      userId: ALICE_UID,
      searchSource: "ytmusic",
      selectedLanguages: [],
      preferredAudioQuality: 64,
      themeMode: "dark",
      appMode: "music",
      nowPlayingStyle: "apple_music",
      appIconStyle: "liquid_glass",
      lyricsStyle: "apple_music",
      animatedLyricsBackground: true,
      pulseToTheBeat: false,
      endlessQueue: true,
      mainLyricsProvider: "auto",
      preferencesUpdatedAtMs: 1700000070000,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Cross-user isolation: Bob cannot read, write, update, or delete Alice's playlists, history, or settings", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const aliceRoot = context.firestore().collection("users").doc(ALICE_UID);
    const created = new Date(Date.now() - 5000);
    await aliceRoot.collection("playlists").doc("pl_alice").set({
      userId: ALICE_UID,
      playlistId: "pl_alice",
      name: "Alice Private Mix",
      createdAtMs: 1700000000000,
      updatedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    });
    await aliceRoot.collection("settings").doc("preferences").set({
      userId: ALICE_UID,
      searchSource: "ytmusic",
      selectedLanguages: ["bengali"],
      preferredAudioQuality: 256,
      themeMode: "dark",
      appMode: "music",
      nowPlayingStyle: "apple_music",
      appIconStyle: "liquid_glass",
      lyricsStyle: "apple_music",
      animatedLyricsBackground: true,
      pulseToTheBeat: true,
      endlessQueue: true,
      mainLyricsProvider: "lrclib",
      preferencesUpdatedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceFromBob = bobDb.collection("users").doc(ALICE_UID);

  await assertFails(aliceFromBob.collection("playlists").get());
  await assertFails(aliceFromBob.collection("playlists").doc("pl_alice").update({
    name: "Hijacked",
    updatedAtMs: Date.now(),
    updatedAt: new Date(Date.now() - 1000),
  }));
  await assertFails(aliceFromBob.collection("playlists").doc("pl_alice").delete());
  await assertFails(aliceFromBob.collection("settings").doc("preferences").get());
  await assertFails(aliceFromBob.collection("settings").doc("preferences").update({
    themeMode: "light",
    updatedAt: new Date(Date.now() - 1000),
  }));
  await assertFails(aliceFromBob.collection("track_audio_status").get());
  await assertFails(aliceFromBob.collection("track_audio_status").doc("vid_1").set({
    userId: BOB_UID,
    videoId: "vid_1",
    status: "unplayable",
    checkedAtMs: Date.now(),
    createdAt: new Date(Date.now() - 1000),
    updatedAt: new Date(Date.now() - 1000),
  }));
});

test("Track audio status: unauthenticated denial, valid unplayable/playable write/update, and invalid status rejection", async () => {
  const created = new Date(Date.now() - 5000);
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("track_audio_status").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("track_audio_status").doc("badVid01").set({
      userId: ALICE_UID,
      videoId: "badVid01",
      status: "unplayable",
      checkedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const statusRef = aliceDb.collection("users").doc(ALICE_UID).collection("track_audio_status");

  await assertSucceeds(
    statusRef.doc("badVid01").set({
      userId: ALICE_UID,
      videoId: "badVid01",
      status: "unplayable",
      audioUrl: "https://example.com/audio.m4a",
      reason: "HTTP 403",
      errorCode: "UNAVAILABLE",
      title: "Broken Song",
      artist: "Some Artist",
      checkedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(statusRef.get());

  await assertSucceeds(
    statusRef.doc("badVid01").update({
      status: "playable",
      reason: "Verified on retry",
      checkedAtMs: 1700000090000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid status enum
  await assertFails(
    statusRef.doc("badVid02").set({
      userId: ALICE_UID,
      videoId: "badVid02",
      status: "broken",
      checkedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    statusRef.doc("badVid01").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(statusRef.doc("badVid01").delete());
});

test("Listen Together rooms: host create/sync, guest join/leave, hijack rejection, close lock, and scoped list", async () => {
  const created = new Date(Date.now() - 5000);
  const roomCode = "AB3K9M2P";
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceRooms = aliceDb.collection("listen_together_rooms");
  const bobRooms = bobDb.collection("listen_together_rooms");

  // Unauthenticated reads/writes rejected
  await assertFails(unauthDb.collection("listen_together_rooms").doc(roomCode).get());
  await assertFails(unauthDb.collection("listen_together_rooms").where("hostUid", "==", ALICE_UID).get());

  // Unfiltered list query rejected
  await assertFails(aliceRooms.get());

  // Host creates active room
  await assertSucceeds(
    aliceRooms.doc(roomCode).set({
      roomCode,
      hostUid: ALICE_UID,
      hostName: "Sudip",
      status: "active",
      playing: true,
      positionMs: 12000,
      syncEpochMs: 1700000000000,
      playbackSpeed: 1.0,
      syncSeq: 1,
      lastAction: "create",
      trackVideoId: "dQw4w9WgXcQ",
      trackTitle: "Track One",
      trackArtist: "Artist One",
      trackThumbnail: "https://example.com/thumb.jpg",
      trackDuration: "3:32",
      trackDurationSeconds: 212,
      participantUids: [ALICE_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Sudip", role: "admin", joinedAtMs: 1700000000000 },
      ],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Scoped host query succeeds
  await assertSucceeds(aliceRooms.where("hostUid", "==", ALICE_UID).get());

  // Bob can read room by code
  await assertSucceeds(bobRooms.doc(roomCode).get());

  // Bob joins as participant (only participantUids, participants, updatedAt change)
  await assertSucceeds(
    bobRooms.doc(roomCode).update({
      participantUids: [ALICE_UID, BOB_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Sudip", role: "admin", joinedAtMs: 1700000000000 },
        { uid: BOB_UID, displayName: "Riya", role: "guest", joinedAtMs: 1700000005000 },
      ],
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Guest CANNOT hijack host playback fields (playing, positionMs, syncSeq, status, etc.)
  await assertFails(
    bobRooms.doc(roomCode).update({
      playing: false,
      lastAction: "pause",
      syncSeq: 2,
      updatedAt: new Date(Date.now() - 1500),
    })
  );
  await assertFails(bobRooms.doc(roomCode).delete());

  // Host pushes track/seek/play update
  await assertSucceeds(
    aliceRooms.doc(roomCode).update({
      playing: false,
      positionMs: 45000,
      syncEpochMs: 1700000020000,
      syncSeq: 2,
      lastAction: "pause",
      updatedAt: new Date(Date.now() - 1200),
    })
  );

  // Guest leaves room cleanly
  await assertSucceeds(
    bobRooms.doc(roomCode).update({
      participantUids: [ALICE_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Sudip", role: "admin", joinedAtMs: 1700000000000 },
      ],
      updatedAt: new Date(Date.now() - 900),
    })
  );

  // Host closes room -> terminal lock prevents further edits
  await assertSucceeds(
    aliceRooms.doc(roomCode).update({
      status: "closed",
      playing: false,
      lastAction: "close",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceRooms.doc(roomCode).update({
      status: "active",
      playing: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Host can delete room automatically on exit
  await assertSucceeds(aliceRooms.doc(roomCode).delete());

  // Sole remaining guest (promoted or last participant <= 1) can delete an empty room
  const soloRoomCode = "SOLO1234";
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("listen_together_rooms").doc(soloRoomCode).set({
      roomCode: soloRoomCode,
      hostUid: ALICE_UID,
      hostName: "Sudip",
      status: "active",
      playing: false,
      positionMs: 0,
      syncEpochMs: 1700000000000,
      playbackSpeed: 1.0,
      syncSeq: 1,
      lastAction: "create",
      participantUids: [BOB_UID],
      participants: [
        { uid: BOB_UID, displayName: "Riya", role: "guest", joinedAtMs: 1700000005000 },
      ],
      createdAt: created,
      updatedAt: created,
    });
  });
  await assertSucceeds(bobRooms.doc(soloRoomCode).delete());
});

test("Listen Together rooms: strictly enforces max 8 participants on server rules", async () => {
  const created = new Date(Date.now() - 5000);
  const roomCode = "CAP8ROOM";
  const hostUid = ALICE_UID;
  const sevenGuests = ["g1", "g2", "g3", "g4", "g5", "g6", "g7"];
  const fullUids = [hostUid, ...sevenGuests];
  const fullParticipants = fullUids.map((uid, idx) => ({
    uid,
    displayName: idx === 0 ? "Host" : `Guest ${idx}`,
    role: idx === 0 ? "admin" : "guest",
    joinedAtMs: 1700000000000 + idx,
    syncPaused: false,
  }));

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("listen_together_rooms").doc(roomCode).set({
      roomCode,
      hostUid,
      hostName: "Host",
      status: "active",
      playing: true,
      positionMs: 1000,
      syncEpochMs: 1700000000000,
      playbackSpeed: 1.0,
      syncSeq: 1,
      lastAction: "create",
      participantUids: fullUids,
      participants: fullParticipants,
      createdAt: created,
      updatedAt: created,
    });
  });

  // 9th user cannot join
  const ninthDb = testEnv.authenticatedContext("g8_overflow").firestore();
  await assertFails(
    ninthDb.collection("listen_together_rooms").doc(roomCode).update({
      participantUids: [...fullUids, "g8_overflow"],
      participants: [
        ...fullParticipants,
        { uid: "g8_overflow", displayName: "Overflow", role: "guest", joinedAtMs: 1700000009999, syncPaused: false },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // 9th user cannot kick an existing listener to sneak in at size 8
  await assertFails(
    ninthDb.collection("listen_together_rooms").doc(roomCode).update({
      participantUids: [...fullUids.slice(0, 7), "g8_overflow"],
      participants: [
        ...fullParticipants.slice(0, 7),
        { uid: "g8_overflow", displayName: "Overflow", role: "guest", joinedAtMs: 1700000009999, syncPaused: false },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Existing listener can still update their own syncPaused state when room is at 8/8
  const g1Db = testEnv.authenticatedContext("g1").firestore();
  const updatedParticipants = fullParticipants.map((p) =>
    p.uid === "g1" ? { ...p, syncPaused: true } : p
  );
  await assertSucceeds(
    g1Db.collection("listen_together_rooms").doc(roomCode).update({
      participantUids: fullUids,
      participants: updatedParticipants,
      updatedAt: new Date(Date.now() - 900),
    })
  );
});

test("Global track health: unauthenticated denied; single user cannot block or forge votes", async () => {
  const videoId = "deadTrack001";
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("global_track_health").doc(videoId).get());
  await assertFails(
    unauthDb.collection("global_track_health").where("globallyBlocked", "==", true).get()
  );
  await assertFails(
    unauthDb.collection("global_track_health").doc(videoId).set({
      videoId,
      reporterUids: [ALICE_UID],
      failureVoteCount: 1,
      globallyBlocked: false,
      blockedAtMs: 0,
      lastErrorCode: "UNAVAILABLE",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cannot create with globallyBlocked=true on 1 vote
  await assertFails(
    aliceDb.collection("global_track_health").doc(videoId).set({
      videoId,
      reporterUids: [ALICE_UID],
      failureVoteCount: 1,
      globallyBlocked: true,
      blockedAtMs: Date.now(),
      lastErrorCode: "UNAVAILABLE",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cannot forge extra UIDs on create
  await assertFails(
    aliceDb.collection("global_track_health").doc(videoId).set({
      videoId,
      reporterUids: [ALICE_UID, BOB_UID, "charlie_789"],
      failureVoteCount: 3,
      globallyBlocked: true,
      blockedAtMs: Date.now(),
      lastErrorCode: "UNAVAILABLE",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cannot report transient NETWORK/TIMEOUT error codes
  await assertFails(
    aliceDb.collection("global_track_health").doc(videoId).set({
      videoId,
      reporterUids: [ALICE_UID],
      failureVoteCount: 1,
      globallyBlocked: false,
      blockedAtMs: 0,
      lastErrorCode: "NETWORK",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid first vote: count=1, globallyBlocked=false
  await assertSucceeds(
    aliceDb.collection("global_track_health").doc(videoId).set({
      videoId,
      reporterUids: [ALICE_UID],
      failureVoteCount: 1,
      globallyBlocked: false,
      blockedAtMs: 0,
      title: "Broken Song",
      artist: "Some Artist",
      lastErrorCode: "UNAVAILABLE",
      lastReason: "All audio sources returned 404.",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cannot delete summary doc
  await assertFails(aliceDb.collection("global_track_health").doc(videoId).delete());

  // Same user cannot vote twice to inflate count
  await assertFails(
    aliceDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [ALICE_UID, ALICE_UID],
      failureVoteCount: 2,
      globallyBlocked: false,
      blockedAtMs: 0,
      updatedAt: new Date(Date.now() - 800),
    })
  );
  // Same user cannot sneak a fake second UID
  await assertFails(
    aliceDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [ALICE_UID, "fake_uid"],
      failureVoteCount: 2,
      globallyBlocked: false,
      blockedAtMs: 0,
      updatedAt: new Date(Date.now() - 800),
    })
  );
});

test("Global track health: blocks at exactly 3 distinct users, supports list filter & own vote retraction", async () => {
  const videoId = "sv_dead9999";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieUid = "charlie_789";
  const charlieDb = testEnv.authenticatedContext(charlieUid).firestore();
  const daveDb = testEnv.authenticatedContext("dave_000").firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("global_track_health").doc(videoId).set({
      videoId,
      reporterUids: [ALICE_UID],
      failureVoteCount: 1,
      globallyBlocked: false,
      blockedAtMs: 0,
      lastErrorCode: "UNAVAILABLE",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob adds 2nd vote -> still NOT blocked
  await assertFails(
    bobDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [ALICE_UID, BOB_UID],
      failureVoteCount: 2,
      globallyBlocked: true,
      blockedAtMs: Date.now(),
      updatedAt: new Date(Date.now() - 1500),
    })
  );
  await assertSucceeds(
    bobDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [ALICE_UID, BOB_UID],
      failureVoteCount: 2,
      globallyBlocked: false,
      blockedAtMs: 0,
      lastErrorCode: "INVALID_TRACK",
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Charlie adds 3rd vote -> must become globallyBlocked=true with blockedAtMs > 0
  await assertFails(
    charlieDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [ALICE_UID, BOB_UID, charlieUid],
      failureVoteCount: 3,
      globallyBlocked: false,
      blockedAtMs: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  const blockedAt = Date.now();
  await assertSucceeds(
    charlieDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [ALICE_UID, BOB_UID, charlieUid],
      failureVoteCount: 3,
      globallyBlocked: true,
      blockedAtMs: blockedAt,
      lastErrorCode: "UNAVAILABLE",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Unfiltered list is rejected; filtered query for globallyBlocked==true succeeds
  await assertFails(daveDb.collection("global_track_health").get());
  await assertSucceeds(
    daveDb.collection("global_track_health").where("globallyBlocked", "==", true).get()
  );

  // Bob cannot remove Alice's vote
  await assertFails(
    bobDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [BOB_UID, charlieUid],
      failureVoteCount: 2,
      globallyBlocked: false,
      blockedAtMs: 0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Alice CAN retract her own vote (drops 3 -> 2 and unblocks)
  await assertSucceeds(
    aliceDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [BOB_UID, charlieUid],
      failureVoteCount: 2,
      globallyBlocked: false,
      blockedAtMs: 0,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Per-user votes subcollection isolation & errorCode validation
  await assertSucceeds(
    aliceDb.collection("global_track_health").doc(videoId).collection("votes").doc(ALICE_UID).set({
      userId: ALICE_UID,
      videoId,
      errorCode: "UNAVAILABLE",
      reason: "All audio sources returned 404.",
      votedAtMs: Date.now(),
      createdAt: new Date(Date.now() - 300),
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertFails(
    bobDb.collection("global_track_health").doc(videoId).collection("votes").doc(ALICE_UID).get()
  );
  await assertFails(
    bobDb.collection("global_track_health").doc(videoId).collection("votes").get()
  );
  await assertFails(
    bobDb.collection("global_track_health").doc(videoId).collection("votes").doc(BOB_UID).set({
      userId: BOB_UID,
      videoId,
      errorCode: "TIMEOUT",
      reason: "Timed out",
      votedAtMs: Date.now(),
      createdAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertSucceeds(
    aliceDb.collection("global_track_health").doc(videoId).collection("votes").doc(ALICE_UID).delete()
  );
});

test("Security hardening: rejects non-HTTPS/javascript URLs in tracks, audio status, and Listen Together rooms", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 2000);
  const aliceRoot = aliceDb.collection("users").doc(ALICE_UID);

  await assertFails(
    aliceRoot.collection("liked_tracks").doc("badThumbHttp").set({
      userId: ALICE_UID,
      videoId: "badThumbHttp",
      title: "Bad Thumb",
      artist: "Artist",
      thumbnail: "http://example.com/thumb.jpg",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceRoot.collection("liked_tracks").doc("badThumbJs").set({
      userId: ALICE_UID,
      videoId: "badThumbJs",
      title: "Bad Thumb JS",
      artist: "Artist",
      thumbnail: "javascript:alert(1)",
      likedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceRoot.collection("track_audio_status").doc("badAudioHttp").set({
      userId: ALICE_UID,
      videoId: "badAudioHttp",
      status: "unplayable",
      audioUrl: "http://example.com/audio.m4a",
      checkedAtMs: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceDb.collection("listen_together_rooms").doc("SECURL01").set({
      roomCode: "SECURL01",
      hostUid: ALICE_UID,
      hostName: "Sudip",
      status: "active",
      playing: true,
      positionMs: 0,
      syncEpochMs: 1700000000000,
      playbackSpeed: 1.0,
      syncSeq: 1,
      lastAction: "create",
      trackThumbnail: "http://example.com/thumb.jpg",
      participantUids: [ALICE_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Sudip", role: "admin", joinedAtMs: 1700000000000 },
      ],
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Security hardening: rejects Listen Together guest tampering with host entry or malformed participants", async () => {
  const created = new Date(Date.now() - 3000);
  const roomCode = "SECHJ001";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("listen_together_rooms").doc(roomCode).set({
      roomCode,
      hostUid: ALICE_UID,
      hostName: "Sudip",
      status: "active",
      playing: true,
      positionMs: 0,
      syncEpochMs: 1700000000000,
      playbackSpeed: 1.0,
      syncSeq: 1,
      lastAction: "create",
      participantUids: [ALICE_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Sudip", role: "admin", joinedAtMs: 1700000000000 },
      ],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Guest cannot alter host's participant[0] entry when joining
  await assertFails(
    bobDb.collection("listen_together_rooms").doc(roomCode).update({
      participantUids: [ALICE_UID, BOB_UID],
      participants: [
        { uid: ALICE_UID, displayName: "HijackedHost", role: "admin", joinedAtMs: 1700000000000 },
        { uid: BOB_UID, displayName: "Riya", role: "guest", joinedAtMs: 1700000005000 },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Guest cannot inject an extra admin role or mismatched participant uid
  await assertFails(
    bobDb.collection("listen_together_rooms").doc(roomCode).update({
      participantUids: [ALICE_UID, BOB_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Sudip", role: "admin", joinedAtMs: 1700000000000 },
        { uid: BOB_UID, displayName: "Riya", role: "admin", joinedAtMs: 1700000005000 },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    bobDb.collection("listen_together_rooms").doc(roomCode).update({
      participantUids: [ALICE_UID, BOB_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Sudip", role: "admin", joinedAtMs: 1700000000000 },
        { uid: "someone_else", displayName: "Riya", role: "guest", joinedAtMs: 1700000005000 },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Security hardening: rejects title/artist tampering on global_track_health vote retraction", async () => {
  const videoId = "secRetract01";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("global_track_health").doc(videoId).set({
      videoId,
      reporterUids: [ALICE_UID],
      failureVoteCount: 1,
      globallyBlocked: false,
      blockedAtMs: 0,
      title: "Original Title",
      artist: "Original Artist",
      lastErrorCode: "UNAVAILABLE",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [ALICE_UID, BOB_UID],
      failureVoteCount: 2,
      globallyBlocked: false,
      blockedAtMs: 0,
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  await assertFails(
    aliceDb.collection("global_track_health").doc(videoId).update({
      reporterUids: [BOB_UID],
      failureVoteCount: 1,
      globallyBlocked: false,
      blockedAtMs: 0,
      title: "Defaced Title",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Listen Together rooms: atomic host transfer only by current host to existing participant", async () => {
  const created = new Date(Date.now() - 5000);
  const roomCode = "HOSTTR01";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieUid = "charlie_789";

  await assertSucceeds(
    aliceDb.collection("listen_together_rooms").doc(roomCode).set({
      roomCode,
      hostUid: ALICE_UID,
      hostName: "Alice",
      status: "active",
      playing: true,
      positionMs: 12000,
      syncEpochMs: 1700000000000,
      playbackSpeed: 1.0,
      syncSeq: 1,
      lastAction: "create",
      participantUids: [ALICE_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Alice", role: "admin", joinedAtMs: 1700000000000, syncPaused: false },
      ],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob joins
  await assertSucceeds(
    bobDb.collection("listen_together_rooms").doc(roomCode).update({
      participantUids: [ALICE_UID, BOB_UID],
      participants: [
        { uid: ALICE_UID, displayName: "Alice", role: "admin", joinedAtMs: 1700000000000, syncPaused: false },
        { uid: BOB_UID, displayName: "Bob", role: "guest", joinedAtMs: 1700000005000, syncPaused: false },
      ],
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Non-host (Bob) cannot promote himself
  await assertFails(
    bobDb.collection("listen_together_rooms").doc(roomCode).update({
      hostUid: BOB_UID,
      hostName: "Bob",
      participantUids: [BOB_UID, ALICE_UID],
      participants: [
        { uid: BOB_UID, displayName: "Bob", role: "admin", joinedAtMs: 1700000005000, syncPaused: false },
        { uid: ALICE_UID, displayName: "Alice", role: "guest", joinedAtMs: 1700000000000, syncPaused: false },
      ],
      updatedAt: new Date(Date.now() - 2500),
    })
  );

  // Host cannot transfer to non-participant
  await assertFails(
    aliceDb.collection("listen_together_rooms").doc(roomCode).update({
      hostUid: charlieUid,
      hostName: "Charlie",
      participantUids: [charlieUid, ALICE_UID],
      participants: [
        { uid: charlieUid, displayName: "Charlie", role: "admin", joinedAtMs: 1700000005000, syncPaused: false },
        { uid: ALICE_UID, displayName: "Alice", role: "guest", joinedAtMs: 1700000000000, syncPaused: false },
      ],
      updatedAt: new Date(Date.now() - 2400),
    })
  );

  // Host cannot simultaneously kick someone during host transfer
  await assertFails(
    aliceDb.collection("listen_together_rooms").doc(roomCode).update({
      hostUid: BOB_UID,
      hostName: "Bob",
      participantUids: [BOB_UID],
      participants: [
        { uid: BOB_UID, displayName: "Bob", role: "admin", joinedAtMs: 1700000005000, syncPaused: false },
      ],
      updatedAt: new Date(Date.now() - 2300),
    })
  );

  // Valid transfer: Alice -> Bob
  await assertSucceeds(
    aliceDb.collection("listen_together_rooms").doc(roomCode).update({
      hostUid: BOB_UID,
      hostName: "Bob",
      participantUids: [BOB_UID, ALICE_UID],
      participants: [
        { uid: BOB_UID, displayName: "Bob", role: "admin", joinedAtMs: 1700000005000, syncPaused: false },
        { uid: ALICE_UID, displayName: "Alice", role: "guest", joinedAtMs: 1700000000000, syncPaused: false },
      ],
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Newly promoted host (Bob) now has full playback control
  await assertSucceeds(
    bobDb.collection("listen_together_rooms").doc(roomCode).update({
      playing: false,
      positionMs: 42000,
      syncEpochMs: 1700000020000,
      syncSeq: 2,
      lastAction: "pause",
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Former host (Alice) can no longer control playback
  await assertFails(
    aliceDb.collection("listen_together_rooms").doc(roomCode).update({
      playing: true,
      syncSeq: 3,
      lastAction: "play",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Listening history: accepts optional totalPlayedMs and rejects negative values", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const histRef = aliceDb.collection("users").doc(ALICE_UID).collection("listening_history").doc("durTrack01");

  await assertFails(
    histRef.set({
      userId: ALICE_UID,
      videoId: "durTrack01",
      title: "Bad Duration",
      artist: "Artist",
      thumbnail: "https://example.com/a.jpg",
      playedAtMs: 1700000000000,
      playCount: 1,
      totalPlayedMs: -500,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    histRef.set({
      userId: ALICE_UID,
      videoId: "durTrack01",
      title: "Good Duration",
      artist: "Artist",
      thumbnail: "https://example.com/a.jpg",
      playedAtMs: 1700000000000,
      playCount: 2,
      totalPlayedMs: 185000,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Collaborative profiles: zero-PII owner-only writes and signed-in peer reads", async () => {
  const anonDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  const validProfile = {
    userId: ALICE_UID,
    topArtists: ["arijit singh"],
    topLanguages: ["hindi"],
    topStyles: ["romantic"],
    topVideoIds: ["vid_1"],
    likedVideoIds: ["vid_2"],
    updatedAtMs: 1700000000000,
    createdAt: now,
    updatedAt: now,
  };

  // Unauthenticated reads/writes rejected
  await assertFails(anonDb.collection("collaborative_profiles").get());
  await assertFails(anonDb.collection("collaborative_profiles").doc(ALICE_UID).set(validProfile));

  // Extra PII field (e.g. email) rejected
  await assertFails(
    aliceDb.collection("collaborative_profiles").doc(ALICE_UID).set({
      ...validProfile,
      email: "alice@example.com",
    })
  );

  // Alice can write her own profile
  await assertSucceeds(
    aliceDb.collection("collaborative_profiles").doc(ALICE_UID).set(validProfile)
  );

  // Bob can read/list collaborative profiles but cannot overwrite Alice's
  await assertSucceeds(bobDb.collection("collaborative_profiles").doc(ALICE_UID).get());
  await assertSucceeds(bobDb.collection("collaborative_profiles").get());
  await assertFails(
    bobDb.collection("collaborative_profiles").doc(ALICE_UID).update({
      topArtists: ["hacked"],
      updatedAtMs: 1700000005000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("collaborative_profiles").doc(ALICE_UID).delete()
  );

  // Alice can update and delete her own profile
  await assertSucceeds(
    aliceDb.collection("collaborative_profiles").doc(ALICE_UID).update({
      topArtists: ["arijit singh", "shreya ghoshal"],
      updatedAtMs: 1700000005000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("collaborative_profiles").doc(ALICE_UID).delete()
  );
});
