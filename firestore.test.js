const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE = "alice_uid_001";
const BOB = "bob_uid_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function ts(offsetMs = -1000) {
  return new Date(Date.now() + offsetMs);
}

function validProfile(uid) {
  const t = ts(-2000);
  return {
    userId: uid,
    displayName: "Shuvo User",
    email: "user@example.com",
    assistantMode: "AUTO",
    languageMode: "BN_EN",
    wakeWord: "হে শুভ",
    voicePinHash: "",
    voicePinSalt: "",
    sosContactName: "Family",
    sosContactPhone: "+8801700000000",
    darkTheme: true,
    drivingModeEnabled: false,
    focusModeEnabled: false,
    voiceRepliesEnabled: true,
    batterySaverThreshold: 20,
    createdAt: t,
    updatedAt: t,
  };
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any user profile or subcollection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE).get());
  await assertFails(db.collection("users").get());
  await assertFails(db.collection("users").doc(ALICE).set(validProfile(ALICE)));
  await assertFails(db.collection("users").doc(ALICE).collection("command_logs").get());
  await assertFails(db.collection("users").doc(ALICE).collection("reminders").get());
  await assertFails(db.collection("users").doc(ALICE).collection("expenses").get());
  await assertFails(db.collection("users").doc(ALICE).collection("security_alerts").get());
});

test("User enumeration via list on /users is strictly blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).set(validProfile(ALICE)));
  await assertFails(aliceDb.collection("users").get());
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's data", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const t = ts(-2000);

  await assertSucceeds(aliceDb.collection("users").doc(ALICE).set(validProfile(ALICE)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("expenses").doc("exp_1").set({
      userId: ALICE,
      title: "Groceries",
      amount: 450,
      currency: "BDT",
      category: "Food",
      entryType: "EXPENSE",
      merchant: "Shwapno",
      note: "Weekly",
      createdAt: t,
      updatedAt: t,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE).get());
  await assertFails(bobDb.collection("users").doc(ALICE).update({ assistantMode: "MANUAL", updatedAt: ts(-500) }));
  await assertFails(bobDb.collection("users").doc(ALICE).delete());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("expenses").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("expenses").doc("exp_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("expenses").doc("exp_1").delete());
  await assertFails(
    bobDb.collection("users").doc(ALICE).collection("reminders").doc("rem_1").set({
      userId: ALICE,
      title: "Injected",
      category: "GENERAL",
      scheduledTimeText: "9 AM",
      locationTag: "",
      completed: false,
      source: "MANUAL",
      createdAt: t,
      updatedAt: t,
    })
  );
});

test("Profile validation rejects ghost fields, invalid modes, future timestamps, and immutable createdAt tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();

  // Valid create + valid partial update
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).set(validProfile(ALICE)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).update({
      assistantMode: "MANUAL",
      updatedAt: ts(-500),
    })
  );

  // Reject ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE).update({
      isAdmin: true,
      updatedAt: ts(-500),
    })
  );

  // Reject invalid mode enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE).update({
      assistantMode: "GOD_MODE",
      updatedAt: ts(-500),
    })
  );

  // Reject createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE).update({
      createdAt: ts(-100),
      updatedAt: ts(-100),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE).update({
      assistantMode: "AUTO",
      updatedAt: ts(60000),
    })
  );

  // Reject invalid battery threshold
  await assertFails(
    aliceDb.collection("users").doc(ALICE).update({
      batterySaverThreshold: 99,
      updatedAt: ts(-500),
    })
  );
});

test("Owner can CRUD all 7 subcollections with Kotlin-mirrored payloads (no id field)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const base = aliceDb.collection("users").doc(ALICE);
  const t = ts(-2000);

  // 1. command_logs
  await assertSucceeds(
    base.collection("command_logs").doc("log_1").set({
      userId: ALICE,
      rawCommand: "রফিককে কল করো",
      normalizedIntent: "CALL_CONTACT",
      actionType: "CALL",
      riskLevel: "MEDIUM",
      executionMode: "MANUAL",
      status: "AWAITING_CONFIRM",
      aiSummary: "Prepared dialer for Rafiq.",
      targetValue: "Rafiq",
      steps: ["Hear voice", "Detect intent", "Confirm call"],
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertSucceeds(base.collection("command_logs").get());
  await assertSucceeds(
    base.collection("command_logs").doc("log_1").update({
      status: "UNDONE",
      updatedAt: ts(-500),
    })
  );
  // Reject @DocumentId `id` leakage
  await assertFails(
    base.collection("command_logs").doc("log_2").set({
      id: "log_2",
      userId: ALICE,
      rawCommand: "test",
      normalizedIntent: "CHAT",
      actionType: "CHAT_REPLY",
      riskLevel: "LOW",
      executionMode: "AUTO",
      status: "COMPLETED",
      aiSummary: "ok",
      steps: [],
      createdAt: t,
      updatedAt: t,
    })
  );

  // 2. reminders
  await assertSucceeds(
    base.collection("reminders").doc("rem_1").set({
      userId: ALICE,
      title: "ওষুধ খাওয়ার সময়",
      category: "MEDICINE",
      scheduledTimeText: "09:00 PM",
      locationTag: "Home",
      completed: false,
      source: "VOICE",
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertSucceeds(base.collection("reminders").get());
  await assertSucceeds(
    base.collection("reminders").doc("rem_1").update({ completed: true, updatedAt: ts(-500) })
  );

  // 3. shortcuts
  await assertSucceeds(
    base.collection("shortcuts").doc("sc_1").set({
      userId: ALICE,
      triggerPhrase: "অফিস মোড",
      title: "Office Mode",
      actions: ["Focus mode on", "Check meetings"],
      autoRun: true,
      usageCount: 0,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertSucceeds(
    base.collection("shortcuts").doc("sc_1").update({ usageCount: 1, updatedAt: ts(-500) })
  );

  // 4. expenses
  await assertSucceeds(
    base.collection("expenses").doc("exp_1").set({
      userId: ALICE,
      title: "Electricity Bill",
      amount: 1250.5,
      currency: "BDT",
      category: "Bills",
      entryType: "EXPENSE",
      merchant: "DESCO",
      note: "bKash",
      createdAt: t,
      updatedAt: t,
    })
  );
  // Reject negative/zero expense
  await assertFails(
    base.collection("expenses").doc("exp_bad").set({
      userId: ALICE,
      title: "Bad",
      amount: -10,
      currency: "BDT",
      category: "Bills",
      entryType: "EXPENSE",
      merchant: "",
      note: "",
      createdAt: t,
      updatedAt: t,
    })
  );

  // 5. contact_rules
  await assertSucceeds(
    base.collection("contact_rules").doc("cr_1").set({
      userId: ALICE,
      contactName: "Boss",
      phoneOrEmail: "boss@company.com",
      relationship: "OFFICE",
      replyLanguage: "EN",
      tone: "FORMAL",
      createdAt: t,
      updatedAt: t,
    })
  );

  // 6. memories
  await assertSucceeds(
    base.collection("memories").doc("mem_1").set({
      userId: ALICE,
      topic: "Morning routine",
      content: "Prefers Bangla weather briefing at 8 AM",
      category: "HABIT",
      createdAt: t,
      updatedAt: t,
    })
  );

  // 7. security_alerts
  await assertSucceeds(
    base.collection("security_alerts").doc("sa_1").set({
      userId: ALICE,
      alertType: "SCAM_LINK",
      severity: "HIGH",
      summary: "Suspicious OTP phishing link detected",
      sourceText: "http://fake-bank-verify.xyz",
      resolved: false,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertSucceeds(
    base.collection("security_alerts").doc("sa_1").update({ resolved: true, updatedAt: ts(-500) })
  );
});
