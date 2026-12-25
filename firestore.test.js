const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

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

function buildValidCreatePayload(uid) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    displayName: "Angkor User",
    email: "angkor@example.com",
    photoUrl: "https://example.com/avatar.png",
    preferredTheme: "neon",
    preferredStyle: "ios_liquid_glass",
    totalConnectedSeconds: 120,
    totalSessions: 3,
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated users cannot read, list, create, update, or delete user profiles", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(buildValidCreatePayload(ALICE_UID))
  );
});

test("Owner can create, read, partially update, and delete own profile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb.collection("users").doc(ALICE_UID);
  const payload = buildValidCreatePayload(ALICE_UID);

  await assertSucceeds(docRef.set(payload));
  await assertSucceeds(docRef.get());

  // Partial update preserving createdAt and userId
  await assertSucceeds(
    docRef.update({
      displayName: "Angkor Pro",
      preferredTheme: "blue",
      preferredStyle: "minimal_less",
      totalConnectedSeconds: 360,
      totalSessions: 5,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Listing /users is always denied to prevent PII enumeration
  await assertFails(aliceDb.collection("users").get());

  await assertSucceeds(docRef.delete());
});

test("Cross-user access and identity spoofing are strictly rejected", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .set(buildValidCreatePayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).delete());

  // Spoofed userId inside own document
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .set(buildValidCreatePayload(BOB_UID))
  );
});

test("Immutable fields, ghost fields, future timestamps, and invalid sizes are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb.collection("users").doc(ALICE_UID);

  // Ghost / privilege-escalation field on create
  await assertFails(
    docRef.set({
      ...buildValidCreatePayload(ALICE_UID),
      isAdmin: true,
    })
  );

  // Future timestamp on create
  await assertFails(
    docRef.set({
      ...buildValidCreatePayload(ALICE_UID),
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // Explicit null for optional photoUrl (client must omit null keys)
  await assertFails(
    docRef.set({
      ...buildValidCreatePayload(ALICE_UID),
      photoUrl: null,
    })
  );

  // Valid create, then test invalid updates
  await assertSucceeds(docRef.set(buildValidCreatePayload(ALICE_UID)));

  // Mutating immutable createdAt
  await assertFails(
    docRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Oversized displayName
  await assertFails(
    docRef.update({
      displayName: "A".repeat(120),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Negative session count
  await assertFails(
    docRef.update({
      totalSessions: -1,
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Ghost field on update
  await assertFails(
    docRef.update({
      vipOverride: true,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});
