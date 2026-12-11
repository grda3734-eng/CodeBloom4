const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_studio_uid";
const BOB_UID = "bob_studio_uid";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTime(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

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

test("Unauthenticated users are denied across all collections", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection(`users/${ALICE_UID}/settings`).get());
  await assertFails(unauth.collection(`users/${ALICE_UID}/projects`).get());
  await assertFails(unauth.collection(`users/${ALICE_UID}/generations`).get());
  await assertFails(
    unauth.doc(`users/${ALICE_UID}/projects/proj_1`).set({
      userId: ALICE_UID,
      title: "Unauth Project",
      projectType: "LONG_VIDEO",
      model: "agnes-video-2.5-flash",
      aspectRatio: "16:9",
      resolution: "720P",
      targetDurationSec: 30,
      sceneCount: 3,
      completedScenes: 0,
      status: "DRAFT",
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );
});

test("Settings: owner create, partial update, cross-user denial & schema bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ref = aliceDb.doc(`users/${ALICE_UID}/settings/agnes_connection`);
  const t = pastTime(5000);

  await assertSucceeds(
    ref.set({
      userId: ALICE_UID,
      connected: true,
      keyHint: "••••ab12",
      preferredModel: "agnes-video-2.5-flash",
      validationStatus: "VALIDATED",
      lastValidatedAt: t,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Partial update mirroring StudioFirestoreRepository.saveConnectionStatus
  await assertSucceeds(
    ref.update({
      connected: false,
      keyHint: "",
      preferredModel: "agnes-video-2.5",
      validationStatus: "DISCONNECTED",
      updatedAt: pastTime(1000),
    })
  );

  // Cross-user read/write must fail
  await assertFails(bobDb.doc(`users/${ALICE_UID}/settings/agnes_connection`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/settings/agnes_connection`).update({
      connected: true,
      updatedAt: pastTime(500),
    })
  );

  // Reject invalid model ID
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/settings/other_setting`).set({
      userId: ALICE_UID,
      connected: true,
      keyHint: "••••1234",
      preferredModel: "invented-model-v9",
      validationStatus: "VALIDATED",
      createdAt: t,
      updatedAt: t,
    })
  );

  // Reject future timestamp
  await assertFails(
    ref.update({
      connected: true,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Projects & Scenes: Kotlin create, update, queries, parent check & duration bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastTime(10000);

  const projRef = aliceDb.doc(`users/${ALICE_UID}/projects/proj_alpha`);
  const sceneRef = aliceDb.doc(`users/${ALICE_UID}/projects/proj_alpha/scenes/scene_0`);

  // Scene creation before parent project exists must fail
  await assertFails(
    sceneRef.set({
      userId: ALICE_UID,
      projectId: "proj_alpha",
      orderIndex: 0,
      durationSec: 6,
      mode: "text",
      prompt: "Opening shot",
      status: "PENDING",
      progress: 0,
      trimStartMs: 0,
      trimEndMs: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Create project mirroring StudioFirestoreRepository.createProjectWithScenes
  await assertSucceeds(
    projRef.set({
      userId: ALICE_UID,
      title: "Midnight Tokyo Noir",
      projectType: "LONG_VIDEO",
      model: "agnes-video-2.5",
      aspectRatio: "21:9",
      resolution: "1080P",
      targetDurationSec: 30,
      sceneCount: 3,
      completedScenes: 0,
      status: "RUNNING",
      continuityCharacters: "Detective Kenji",
      continuityLighting: "Neon rain reflections",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Create scene under existing parent project
  await assertSucceeds(
    sceneRef.set({
      userId: ALICE_UID,
      projectId: "proj_alpha",
      orderIndex: 0,
      durationSec: 10,
      mode: "text",
      prompt: "Wide crane shot over neon alley in rain",
      cameraInstruction: "Crane down",
      lightingInstruction: "Cyan and magenta neon",
      status: "PENDING",
      progress: 0,
      trimStartMs: 0,
      trimEndMs: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Out-of-bounds scene duration (Agnes supports 4..12s only) must fail
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_alpha/scenes/scene_bad`).set({
      userId: ALICE_UID,
      projectId: "proj_alpha",
      orderIndex: 1,
      durationSec: 20,
      mode: "text",
      prompt: "Too long scene",
      status: "PENDING",
      progress: 0,
      trimStartMs: 0,
      trimEndMs: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Extra @DocumentId `id` field rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_with_id`).set({
      id: "proj_with_id",
      userId: ALICE_UID,
      title: "Invalid ID Field",
      projectType: "LONG_VIDEO",
      model: "agnes-video-2.5-flash",
      aspectRatio: "16:9",
      resolution: "720P",
      targetDurationSec: 15,
      sceneCount: 3,
      completedScenes: 0,
      status: "DRAFT",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update mirroring LongVideoOrchestratorWorker
  await assertSucceeds(
    sceneRef.update({
      status: "COMPLETED",
      agnesVideoId: "vid_12345",
      localVideoPath: "/data/user/0/app/files/scene_0.mp4",
      lastFramePath: "/data/user/0/app/files/scene_0_last.jpg",
      trimEndMs: 10000,
      progress: 100,
      updatedAt: pastTime(500),
    })
  );

  // Immutable createdAt tamper must fail
  await assertFails(
    projRef.update({
      createdAt: pastTime(200),
      updatedAt: pastTime(200),
    })
  );

  // Exact repository queries
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/projects`).orderBy("updatedAt", "desc").get()
  );
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/projects/proj_alpha/scenes`).orderBy("orderIndex", "asc").get()
  );

  // Cross-user isolation
  await assertFails(bobDb.collection(`users/${ALICE_UID}/projects`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/projects/proj_alpha/scenes/scene_0`).get());
});

test("Generations: create, worker/client status update, immutable prompt guard & query", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastTime(8000);
  const genRef = aliceDb.doc(`users/${ALICE_UID}/generations/gen_001`);

  await assertSucceeds(
    genRef.set({
      userId: ALICE_UID,
      model: "agnes-video-2.5-flash",
      mode: "text",
      prompt: "Slow drone flyover across misty fjord at dawn",
      seconds: 5,
      size: "720P",
      aspectRatio: "16:9",
      status: "queued",
      progress: 5,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    genRef.update({
      agnesVideoId: "vid_998877",
      status: "completed",
      progress: 100,
      resultUrl: "https://cdn.agnes-ai.com/out/vid_998877.mp4",
      updatedAt: pastTime(500),
    })
  );

  // Reject mutating non-updateable field (prompt)
  await assertFails(
    genRef.update({
      prompt: "Tampered prompt",
      updatedAt: pastTime(200),
    })
  );

  // Reject invalid status value
  await assertFails(
    genRef.update({
      status: "FINISHED_UNKNOWN",
      updatedAt: pastTime(200),
    })
  );

  // Repository query
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/generations`).orderBy("createdAt", "desc").get()
  );
});
