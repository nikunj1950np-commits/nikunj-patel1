const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_trader_01";
const BOB_UID = "bob_trader_02";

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

test("Unauthenticated user cannot read or write watchlist, saved_reports, or preferences", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("RELIANCE_NS")
      .set({
        userId: ALICE_UID,
        symbol: "RELIANCE.NS",
        displayName: "Reliance Industries",
        sector: "Nifty Energy",
        alertsEnabled: true,
        createdAt: now,
        updatedAt: now,
      })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("saved_reports").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("preferences").get()
  );
});

test("Watchlist: owner create, list, partial update, delete succeed; invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const stockRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("watchlist")
    .doc("RELIANCE_NS");

  // Valid Kotlin-mirrored create payload (no @DocumentId `id` field)
  await assertSucceeds(
    stockRef.set({
      userId: ALICE_UID,
      symbol: "RELIANCE.NS",
      displayName: "Reliance Industries",
      sector: "Nifty Energy",
      notes: "Watch breakout above VWAP",
      targetPrice: 3100.0,
      stopLoss: 2850.0,
      alertsEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // List subcollection succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("watchlist").get()
  );

  // Partial update preserving createdAt, userId, symbol succeeds
  await assertSucceeds(
    stockRef.update({
      notes: "Updated swing target",
      targetPrice: 3200.0,
      alertsEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    stockRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / @DocumentId 'id' on create
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("TCS_NS")
      .set({
        id: "TCS_NS",
        userId: ALICE_UID,
        symbol: "TCS.NS",
        displayName: "Tata Consultancy Services",
        sector: "Nifty IT",
        alertsEnabled: true,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("INFY_NS")
      .set({
        userId: ALICE_UID,
        symbol: "INFY.NS",
        displayName: "Infosys",
        sector: "Nifty IT",
        alertsEnabled: true,
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
  );

  // Delete succeeds
  await assertSucceeds(stockRef.delete());
});

test("Cross-user isolation: Bob cannot read, list, update, or delete Alice's watchlist or reports", async () => {
  const created = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("HDFCBANK_NS")
      .set({
        userId: ALICE_UID,
        symbol: "HDFCBANK.NS",
        displayName: "HDFC Bank",
        sector: "Nifty Bank",
        alertsEnabled: true,
        createdAt: created,
        updatedAt: created,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("watchlist").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("HDFCBANK_NS")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("HDFCBANK_NS")
      .update({ notes: "Hijacked", updatedAt: new Date(Date.now() - 1000) })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("HDFCBANK_NS")
      .delete()
  );
});

test("Saved AI Reports & Preferences: owner CRUD succeeds; invalid enum fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 3000);

  const reportRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("saved_reports")
    .doc("rep_2026_11_27_01");

  await assertSucceeds(
    reportRef.set({
      userId: ALICE_UID,
      reportType: "NEWS_IMPACT",
      title: "US Fed signals steady rates; USD/INR stabilizes",
      sourceName: "Federal Reserve Press Release",
      sourceUrl: "https://www.federalreserve.gov/newsevents/pressreleases.htm",
      dimension: "US Federal Reserve / FOMC",
      sentiment: "POSITIVE",
      confidenceScore: 84,
      summary: "Supportive for Nifty IT and rate-sensitive Indian financials.",
      affectedSectors: ["Nifty IT", "Nifty Bank"],
      affectedStocks: ["TCS.NS", "INFY.NS", "HDFCBANK.NS"],
      intradayGuidance: "Watch Nifty IT breakout above VWAP on opening dip.",
      swingGuidance: "Accumulate large-cap private banks if DXY stays soft.",
      language: "EN",
      eventDate: "2026-11-27",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Invalid sentiment enum must fail
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("saved_reports")
      .doc("rep_bad_enum")
      .set({
        userId: ALICE_UID,
        reportType: "NEWS_IMPACT",
        title: "Bad sentiment test",
        sourceName: "RBI",
        dimension: "RBI Monetary Policy",
        sentiment: "SUPER_BULLISH",
        confidenceScore: 90,
        summary: "Test",
        affectedSectors: [],
        affectedStocks: [],
        intradayGuidance: "Wait",
        swingGuidance: "Wait",
        language: "EN",
        eventDate: "2026-11-27",
        createdAt: created,
        updatedAt: created,
      })
  );

  const prefRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("preferences")
    .doc("default");

  await assertSucceeds(
    prefRef.set({
      userId: ALICE_UID,
      language: "HI",
      breakingAlertsEnabled: true,
      divergenceAlertsEnabled: true,
      trackedDimensions: ["RBI_POLICY", "US_FOMC", "INDIA_US_TRADE"],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    prefRef.update({
      language: "EN",
      breakingAlertsEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
