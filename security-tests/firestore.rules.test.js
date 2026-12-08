import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import { initializeTestEnvironment, assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import {
  doc, getDoc, setDoc, updateDoc, serverTimestamp
} from "firebase/firestore";

const projectId = "demo-mersigo-security";
const rules = fs.readFileSync(new URL("../firestore.rules", import.meta.url), "utf8");
let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId,
    firestore: { rules }
  });
});

after(async () => {
  await env?.cleanup();
});

async function resetAndSeed(seed) {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await seed(db);
  });
}

test("online driver location can be read by a signed-in passenger", async () => {
  await resetAndSeed(async (db) => {
    await setDoc(doc(db, "publicDriverLocations/driver-1"), {
      isOnline: true, latitude: 36.8, longitude: 34.6, updatedAt: new Date()
    });
  });

  const passengerDb = env.authenticatedContext("passenger-1").firestore();
  await assertSucceeds(getDoc(doc(passengerDb, "publicDriverLocations/driver-1")));
});

test("offline driver location is hidden from a signed-in passenger", async () => {
  await resetAndSeed(async (db) => {
    await setDoc(doc(db, "publicDriverLocations/driver-1"), {
      isOnline: false, latitude: 36.8, longitude: 34.6, updatedAt: new Date()
    });
  });

  const passengerDb = env.authenticatedContext("passenger-1").firestore();
  await assertFails(getDoc(doc(passengerDb, "publicDriverLocations/driver-1")));
});

test("unapproved driver cannot publish a public location", async () => {
  await resetAndSeed(async (db) => {
    await setDoc(doc(db, "drivers/driver-1"), {
      approvalStatus: "pending", isOnline: false
    });
  });

  const driverDb = env.authenticatedContext("driver-1").firestore();
  await assertFails(setDoc(doc(driverDb, "publicDriverLocations/driver-1"), {
    isOnline: true, latitude: 36.8, longitude: 34.6, updatedAt: serverTimestamp()
  }));
});

test("driver cannot skip from accepted directly to completed", async () => {
  await resetAndSeed(async (db) => {
    await setDoc(doc(db, "drivers/driver-1"), { approvalStatus: "approved" });
    await setDoc(doc(db, "rideRequests/ride-1"), {
      customerId: "passenger-1", driverId: "driver-1",
      status: "accepted", targetDriverId: "driver-1"
    });
  });

  const driverDb = env.authenticatedContext("driver-1").firestore();
  await assertFails(updateDoc(doc(driverDb, "rideRequests/ride-1"), {
    status: "completed", completedAt: serverTimestamp()
  }));
});

test("passenger cannot read another passenger's ride", async () => {
  await resetAndSeed(async (db) => {
    await setDoc(doc(db, "rideRequests/ride-1"), {
      customerId: "passenger-owner", driverId: null, status: "pending"
    });
  });

  const otherPassengerDb = env.authenticatedContext("passenger-other").firestore();
  await assertFails(getDoc(doc(otherPassengerDb, "rideRequests/ride-1")));
});

test("passenger can submit a rating for their completed ride", async () => {
  await resetAndSeed(async (db) => {
    await setDoc(doc(db, "rideRequests/ride-1"), {
      customerId: "passenger-1", driverId: "driver-1", status: "completed"
    });
  });

  const passengerDb = env.authenticatedContext("passenger-1").firestore();
  await assertSucceeds(setDoc(doc(
    passengerDb, "rideRequests/ride-1/ratings/passenger-1"
  ), {
    raterId: "passenger-1",
    rateeId: "driver-1",
    raterRole: "passenger",
    rateeRole: "driver",
    stars: 5,
    tags: ["Dakik"],
    comment: "",
    createdAt: serverTimestamp()
  }));
});
