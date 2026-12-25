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

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function makePreferences(uid, overrides = {}) {
  const ts = pastDate();
  return {
    userId: uid,
    locationMode: "MANUAL",
    cityLabel: "London, UK",
    latitude: 51.5074,
    longitude: -0.1278,
    timezoneId: "Europe/London",
    countryCode: "GB",
    calculationMethod: "MWL",
    madhab: "SHAFI",
    highLatitudeRule: "MIDDLE_OF_THE_NIGHT",
    prayerAdjustments: { fajr: 0, dhuhr: 0, asr: 0, maghrib: 0, isha: 0 },
    hijriOffsetDays: 0,
    autoTrackQaza: true,
    remindersEnabled: true,
    perPrayerReminders: { fajr: true, dhuhr: true, asr: true, maghrib: true, isha: true },
    leadTimeMinutes: 10,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function makePrayerLog(uid, dateKey = "2026-12-24", overrides = {}) {
  const ts = pastDate();
  return {
    userId: uid,
    dateKey,
    statuses: {
      fajr: "ON_TIME",
      dhuhr: "LATE",
      asr: "UNLOGGED",
      maghrib: "UNLOGGED",
      isha: "MISSED",
    },
    jamaahFlags: {
      fajr: true,
      dhuhr: false,
      asr: false,
      maghrib: false,
      isha: false,
    },
    completedCount: 2,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function makeQazaLedger(uid, overrides = {}) {
  const ts = pastDate();
  return {
    userId: uid,
    remaining: { fajr: 12, dhuhr: 10, asr: 8, maghrib: 5, isha: 14 },
    totalMadeUp: 3,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function makeTasbihState(uid, overrides = {}) {
  const ts = pastDate();
  return {
    userId: uid,
    selectedPresetId: "subhanallah",
    currentCount: 15,
    targetCount: 33,
    roundsCompleted: 2,
    lifetimeTotal: 81,
    customPresets: [],
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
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

test("Unauthenticated users are denied all reads and writes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/settings/preferences`).get());
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/settings/preferences`).set(makePreferences(ALICE_UID)));
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/prayerLogs`).get());
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/qaza/ledger`).set(makeQazaLedger(ALICE_UID)));
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/tasbih/state`).get());
});

test("Cross-user access is strictly blocked", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`users/${BOB_UID}/settings/preferences`).set(makePreferences(BOB_UID));
    await db.doc(`users/${BOB_UID}/prayerLogs/2026-12-24`).set(makePrayerLog(BOB_UID));
    await db.doc(`users/${BOB_UID}/qaza/ledger`).set(makeQazaLedger(BOB_UID));
    await db.doc(`users/${BOB_UID}/tasbih/state`).set(makeTasbihState(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.doc(`users/${BOB_UID}/settings/preferences`).get());
  await assertFails(aliceDb.collection(`users/${BOB_UID}/prayerLogs`).get());
  await assertFails(aliceDb.doc(`users/${BOB_UID}/qaza/ledger`).update({ totalMadeUp: 99, updatedAt: pastDate(1000) }));
  await assertFails(aliceDb.doc(`users/${BOB_UID}/tasbih/state`).delete());
});

test("Owner can create and partially update preferences with valid bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const prefRef = aliceDb.doc(`users/${ALICE_UID}/settings/preferences`);
  await assertSucceeds(prefRef.set(makePreferences(ALICE_UID)));
  await assertSucceeds(
    prefRef.update({
      calculationMethod: "ISNA",
      hijriOffsetDays: -1,
      updatedAt: pastDate(500),
    })
  );

  // Negative cases: invalid offset, adjustment out of bounds, invalid enum, ghost field
  await assertFails(prefRef.update({ hijriOffsetDays: 4, updatedAt: pastDate(400) }));
  await assertFails(
    prefRef.update({
      prayerAdjustments: { fajr: 45, dhuhr: 0, asr: 0, maghrib: 0, isha: 0 },
      updatedAt: pastDate(300),
    })
  );
  await assertFails(prefRef.update({ calculationMethod: "INVALID", updatedAt: pastDate(200) }));
  await assertFails(prefRef.update({ ghostField: true, updatedAt: pastDate(200) }));
  // Immutable createdAt mutation blocked
  await assertFails(prefRef.update({ createdAt: pastDate(100), updatedAt: pastDate(100) }));
});

test("Prayer logs validate dateKey, status enums, completedCount, and empty list query", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  // Empty subcollection list succeeds for owner
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/prayerLogs`).get());

  const logRef = aliceDb.doc(`users/${ALICE_UID}/prayerLogs/2026-12-24`);
  await assertSucceeds(logRef.set(makePrayerLog(ALICE_UID, "2026-12-24")));
  await assertSucceeds(
    logRef.update({
      "statuses.asr": "ON_TIME",
      completedCount: 3,
      updatedAt: pastDate(500),
    })
  );

  // Negative: mismatched dateKey, bad status enum, out-of-range completedCount, future timestamp
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/prayerLogs/bad-date`).set(makePrayerLog(ALICE_UID, "bad-date"))
  );
  await assertFails(logRef.update({ "statuses.fajr": "SKIPPED", updatedAt: pastDate(400) }));
  await assertFails(logRef.update({ completedCount: 6, updatedAt: pastDate(400) }));
  await assertFails(logRef.update({ updatedAt: new Date(Date.now() + 60000) }));
  // Extra @DocumentId field rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/prayerLogs/2026-12-25`).set(
      makePrayerLog(ALICE_UID, "2026-12-25", { id: "2026-12-25" })
    )
  );
});

test("Qaza ledger allows non-negative counts and rejects negative debt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ledgerRef = aliceDb.doc(`users/${ALICE_UID}/qaza/ledger`);
  await assertSucceeds(ledgerRef.set(makeQazaLedger(ALICE_UID)));
  await assertSucceeds(
    ledgerRef.update({
      "remaining.fajr": 11,
      totalMadeUp: 4,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    ledgerRef.update({
      "remaining.fajr": -1,
      updatedAt: pastDate(400),
    })
  );
  await assertFails(
    ledgerRef.update({
      userId: BOB_UID,
      updatedAt: pastDate(400),
    })
  );
});

test("Tasbih state validates counters and bounded customPresets", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tasbihRef = aliceDb.doc(`users/${ALICE_UID}/tasbih/state`);
  await assertSucceeds(
    tasbihRef.set(
      makeTasbihState(ALICE_UID, {
        customPresets: [{ id: "custom_1", label: "Salawat", arabic: "ﷺ", target: 100 }],
      })
    )
  );
  await assertSucceeds(
    tasbihRef.update({
      currentCount: 16,
      lifetimeTotal: 82,
      updatedAt: pastDate(500),
    })
  );
  // Negative: targetCount 0 or oversized preset list
  await assertFails(tasbihRef.update({ targetCount: 0, updatedAt: pastDate(400) }));
  const tooMany = Array.from({ length: 16 }, (_, i) => ({
    id: `p_${i}`,
    label: `Dhikr ${i}`,
    arabic: "",
    target: 33,
  }));
  await assertFails(tasbihRef.update({ customPresets: tooMany, updatedAt: pastDate(400) }));

  const validPreset = { id: "custom_1", label: "Salawat", arabic: "ﷺ", target: 100 };
  const secondValidPreset = { id: "custom_2", label: "Istighfar", arabic: "", target: 33 };
  await assertSucceeds(
    tasbihRef.update({ customPresets: [validPreset, secondValidPreset], updatedAt: pastDate(450) })
  );
  // Every entry, not just the first, must satisfy the schema.
  await assertFails(
    tasbihRef.update({
      customPresets: [validPreset, { ...secondValidPreset, target: 0 }],
      updatedAt: pastDate(400),
    })
  );
  await assertFails(
    tasbihRef.update({
      customPresets: [validPreset, { id: "custom_3", label: "Missing target", arabic: "" }],
      updatedAt: pastDate(400),
    })
  );
});

test("Merge-set create/update parity mirrors MihrabRepository and rejects partial creates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts1 = pastDate(5000);
  const ts2 = pastDate(1000);

  // Regression: partial merge on a new prayerLogs doc MUST fail rules
  const badLogRef = aliceDb.doc(`users/${ALICE_UID}/prayerLogs/2026-12-22`);
  await assertFails(
    badLogRef.set(
      {
        userId: ALICE_UID,
        dateKey: "2026-12-22",
        statuses: { fajr: "ON_TIME" },
        updatedAt: ts1,
      },
      { merge: true }
    )
  );

  // Full merge-create on new prayerLogs/2026-12-21 succeeds
  const logRef = aliceDb.doc(`users/${ALICE_UID}/prayerLogs/2026-12-21`);
  await assertSucceeds(
    logRef.set(
      makePrayerLog(ALICE_UID, "2026-12-21", {
        statuses: {
          fajr: "ON_TIME",
          dhuhr: "UNLOGGED",
          asr: "UNLOGGED",
          maghrib: "UNLOGGED",
          isha: "UNLOGGED",
        },
        jamaahFlags: {
          fajr: false,
          dhuhr: false,
          asr: false,
          maghrib: false,
          isha: false,
        },
        completedCount: 1,
        createdAt: ts1,
        updatedAt: ts1,
      }),
      { merge: true }
    )
  );

  // Subsequent merge-update WITHOUT createdAt and with nested single-prayer status succeeds
  await assertSucceeds(
    logRef.set(
      {
        userId: ALICE_UID,
        dateKey: "2026-12-21",
        statuses: { dhuhr: "ON_TIME" },
        completedCount: 2,
        updatedAt: ts2,
      },
      { merge: true }
    )
  );

  // Toggle jamaah merge-update WITHOUT createdAt succeeds
  await assertSucceeds(
    logRef.set(
      {
        userId: ALICE_UID,
        dateKey: "2026-12-21",
        jamaahFlags: { dhuhr: true },
        completedCount: 2,
        updatedAt: ts2,
      },
      { merge: true }
    )
  );

  // Full merge-create + merge-update on qaza/ledger succeeds
  const ledgerRef = aliceDb.doc(`users/${ALICE_UID}/qaza/ledger`);
  await assertSucceeds(
    ledgerRef.set(
      makeQazaLedger(ALICE_UID, {
        remaining: { fajr: 1, dhuhr: 0, asr: 0, maghrib: 0, isha: 0 },
        totalMadeUp: 0,
        createdAt: ts1,
        updatedAt: ts1,
      }),
      { merge: true }
    )
  );
  await assertSucceeds(
    ledgerRef.set(
      {
        userId: ALICE_UID,
        remaining: { fajr: 0 },
        totalMadeUp: 1,
        updatedAt: ts2,
      },
      { merge: true }
    )
  );

  // Full merge-create + merge-update on tasbih/state succeeds
  const tasbihRef = aliceDb.doc(`users/${ALICE_UID}/tasbih/state`);
  await assertSucceeds(
    tasbihRef.set(
      makeTasbihState(ALICE_UID, {
        currentCount: 1,
        roundsCompleted: 0,
        lifetimeTotal: 1,
        createdAt: ts1,
        updatedAt: ts1,
      }),
      { merge: true }
    )
  );
  await assertSucceeds(
    tasbihRef.set(
      {
        userId: ALICE_UID,
        currentCount: 2,
        targetCount: 33,
        lifetimeTotal: 2,
        updatedAt: ts2,
      },
      { merge: true }
    )
  );
});

test("Prayer logs validate optional excused flag and bounded reflection notes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts1 = pastDate(5000);
  const ts2 = pastDate(1000);
  const emptyNotes = { fajr: "", dhuhr: "", asr: "", maghrib: "", isha: "" };

  const logRef = aliceDb.doc(`users/${ALICE_UID}/prayerLogs/2026-12-20`);
  await assertSucceeds(
    logRef.set(
      makePrayerLog(ALICE_UID, "2026-12-20", {
        excused: true,
        notes: { ...emptyNotes, fajr: "Prayed peacefully while traveling." },
        createdAt: ts1,
        updatedAt: ts1,
      }),
      { merge: true }
    )
  );

  // Merge update for single note and toggling excused off succeeds
  await assertSucceeds(
    logRef.set(
      {
        userId: ALICE_UID,
        dateKey: "2026-12-20",
        excused: false,
        notes: { dhuhr: "Calm focus during Dhuhr." },
        updatedAt: ts2,
      },
      { merge: true }
    )
  );

  // Invalid note length (> 240 chars) is rejected
  await assertFails(
    logRef.update({
      "notes.fajr": "a".repeat(241),
      updatedAt: pastDate(500),
    })
  );

  // Non-boolean excused value is rejected
  await assertFails(
    logRef.update({
      excused: "yes",
      updatedAt: pastDate(500),
    })
  );
});
