"use strict";

const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require("@firebase/rules-unit-testing");
const {
  doc,
  setDoc,
  Timestamp
} = require("firebase/firestore");

let testEnv;

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: "demo-mersigo-payment-rules",
    firestore: {
      rules: fs.readFileSync(path.join(__dirname, "../firestore.rules"), "utf8")
    }
  });
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

test.after(async () => {
  await testEnv.cleanup();
});

async function seedTargetDriver({ approvalStatus = "approved", isOnline = true, updatedAt = Timestamp.now() } = {}) {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await setDoc(doc(db, "drivers", "driver-1"), {
      approvalStatus,
      isOnline
    });
    await setDoc(doc(db, "publicDriverLocations", "driver-1"), {
      isOnline,
      latitude: 36.8,
      longitude: 34.6,
      updatedAt
    });
  });
}

function passengerRideWrite() {
  const db = testEnv.authenticatedContext("passenger-1").firestore();
  return setDoc(doc(db, "rideRequests", "ride-test-1"), {
    customerId: "passenger-1",
    customerName: "Test Passenger",
    pickup: "Test pickup",
    destination: "Test destination",
    distanceKm: 2,
    estimatedFare: 200,
    destinationLocation: { latitude: 36.81, longitude: 34.61 },
    status: "pending",
    driverId: null,
    createdAt: Timestamp.now(),
    targetDriverId: "driver-1",
    paymentMethod: "cash"
  });
}

test("allows a passenger to target a different approved and online driver", async () => {
  await seedTargetDriver();
  await assertSucceeds(passengerRideWrite());
});

test("rejects a target driver who is offline", async () => {
  await seedTargetDriver({ isOnline: false });
  await assertFails(passengerRideWrite());
});

test("rejects a target driver who is not approved", async () => {
  await seedTargetDriver({ approvalStatus: "pending" });
  await assertFails(passengerRideWrite());
});

test("rejects a target driver with stale location", async () => {
  await seedTargetDriver({
    updatedAt: Timestamp.fromMillis(Date.now() - 120000)
  });
  await assertFails(passengerRideWrite());
});
