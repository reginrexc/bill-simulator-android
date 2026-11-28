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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated user: cannot read or write billings or settings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("billings").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("billings").doc("bill_1").set({
      userId: ALICE_UID,
      month: "May",
      year: 2026,
      readingDay: 18,
      prevKwh: 100.0,
      currentKwh: 200.0,
      totalAmount: 1500.0,
      clientTimestamp: 1700000000000,
      voided: false,
      reversal: false,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("settings").doc("preferences").get());
});

test("Authenticated owner: valid billing create, partial update, voiding, and reversal succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const billingsRef = aliceDb.collection("users").doc(ALICE_UID).collection("billings");

  await assertSucceeds(billingsRef.get());

  await assertSucceeds(
    billingsRef.doc("bill_1").set({
      userId: ALICE_UID,
      month: "May",
      year: 2026,
      readingDay: 18,
      prevKwh: 100.0,
      currentKwh: 220.0,
      totalAmount: 1800.0,
      clientTimestamp: 1700000000000,
      voided: false,
      reversal: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Edit active bill
  await assertSucceeds(
    billingsRef.doc("bill_1").update({
      currentKwh: 230.0,
      totalAmount: 1900.0,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Void original bill
  await assertSucceeds(
    billingsRef.doc("bill_1").update({
      voided: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Subsequent edits to voided bill must fail (terminal state)
  await assertFails(
    billingsRef.doc("bill_1").update({
      totalAmount: 100.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reversal adjustment record succeeds
  await assertSucceeds(
    billingsRef.doc("rev_1").set({
      userId: ALICE_UID,
      month: "May",
      year: 2026,
      readingDay: 18,
      prevKwh: 100.0,
      currentKwh: 230.0,
      totalAmount: -1900.0,
      clientTimestamp: 1700000001000,
      voided: false,
      reversal: true,
      reversedBillingId: "bill_1",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Delete is always rejected (Reverse, don't delete)
  await assertFails(billingsRef.doc("bill_1").delete());
});

test("Validation bounds & shadow-update guards reject malformed or cross-user payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const aliceBillings = aliceDb.collection("users").doc(ALICE_UID).collection("billings");
  const bobBillings = aliceDb.collection("users").doc(BOB_UID).collection("billings");

  // Cross-user access fails
  await assertFails(bobBillings.get());
  await assertFails(
    bobBillings.doc("bill_x").set({
      userId: BOB_UID,
      month: "May",
      year: 2026,
      readingDay: 18,
      prevKwh: 100.0,
      currentKwh: 200.0,
      totalAmount: 1000.0,
      clientTimestamp: 1700000000000,
      voided: false,
      reversal: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Non-increasing kWh on standard bill fails
  await assertFails(
    aliceBillings.doc("bad_kwh").set({
      userId: ALICE_UID,
      month: "May",
      year: 2026,
      readingDay: 18,
      prevKwh: 200.0,
      currentKwh: 150.0,
      totalAmount: 1000.0,
      clientTimestamp: 1700000000000,
      voided: false,
      reversal: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Unexpected @DocumentId 'id' or ghost field fails
  await assertFails(
    aliceBillings.doc("ghost_bill").set({
      id: "ghost_bill",
      userId: ALICE_UID,
      month: "May",
      year: 2026,
      readingDay: 18,
      prevKwh: 100.0,
      currentKwh: 200.0,
      totalAmount: 1000.0,
      clientTimestamp: 1700000000000,
      voided: false,
      reversal: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Tampered future timestamp fails
  await assertFails(
    aliceBillings.doc("future_bill").set({
      userId: ALICE_UID,
      month: "May",
      year: 2026,
      readingDay: 18,
      prevKwh: 100.0,
      currentKwh: 200.0,
      totalAmount: 1000.0,
      clientTimestamp: 1700000000000,
      voided: false,
      reversal: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: created,
    })
  );
});

test("User preferences: owner create and update succeed; cross-user and invalid values fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const prefsRef = aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("preferences");

  await assertSucceeds(
    prefsRef.set({
      userId: ALICE_UID,
      readingCycleDate: 15,
      themeProfile: "OCEAN",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    prefsRef.update({
      readingCycleDate: 20,
      themeProfile: "FOREST",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    prefsRef.update({
      readingCycleDate: 35,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("settings").doc("preferences").get());
});
