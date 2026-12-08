const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onValueDeleted } = require("firebase-functions/v2/database");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

function usableTokens(driver) {
  return Array.isArray(driver.fcmTokens)
    ? [...new Set(driver.fcmTokens.filter((token) =>
        typeof token === "string" && token.trim().length > 0
      ))]
    : [];
}

async function sendToDriver(driverRef, driver, data) {
  const tokens = usableTokens(driver);
  if (tokens.length === 0) return;

  // FCM multicast accepts at most 500 registration tokens per request.
  for (let i = 0; i < tokens.length; i += 500) {
    const batch = tokens.slice(i, i + 500);
    const response = await getMessaging().sendEachForMulticast({
      tokens: batch,
      data,
      android: { priority: "high", ttl: 60 * 1000 }
    });

    const invalid = [];
    response.responses.forEach((result, index) => {
      const code = result.error?.code || "";
      if (!result.success && (
        code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token"
      )) invalid.push(batch[index]);
    });

    if (invalid.length) {
      await driverRef.update({
        fcmTokens: FieldValue.arrayRemove(...invalid)
      });
    }
  }
}

exports.notifyOnlineDriversOnNewRide = onDocumentCreated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const ride = event.data?.data();
    if (!ride || ride.status !== "pending") return;

    // A ride is addressed to exactly one selected driver. Never broadcast it.
    const targetDriverId = typeof ride.targetDriverId === "string"
      ? ride.targetDriverId.trim()
      : "";
    if (!targetDriverId) return;

    const db = getFirestore();
    const driverRef = db.collection("drivers").doc(targetDriverId);
    const driverSnapshot = await driverRef.get();
    if (!driverSnapshot.exists) return;

    const driver = driverSnapshot.data();
    if (driver.isOnline !== true || driver.approvalStatus !== "approved") return;

    await sendToDriver(driverRef, driver, {
      rideId: String(event.params.rideId),
      destination: String(ride.destination || "Belirtilmedi"),
      estimatedFare: String(Number(ride.estimatedFare || 0)),
      distanceKm: String(Number(ride.distanceKm || 0)),
      title: "Yeni taksi çağrısı",
      body: "Yeni müşteri çağrısı: " + String(ride.destination || "Belirtilmedi")
    });
  }
);


// Yolcu iptalinde yalnızca çağrının hedef sürücüsüne iptal bildirimi gönder.
exports.notifyDriversOnCustomerRideCancellation = onDocumentUpdated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const before = event.data?.before?.data();
    const after = event.data?.after?.data();
    if (!before || !after) return;
    if (before.status === "cancelled" ||
        after.status !== "cancelled" ||
        after.cancelledBy !== "customer") return;

    const targetDriverId = typeof after.targetDriverId === "string"
      ? after.targetDriverId.trim()
      : "";
    if (!targetDriverId) return;

    const driverRef = getFirestore().collection("drivers").doc(targetDriverId);
    const driverSnapshot = await driverRef.get();
    if (!driverSnapshot.exists) return;

    const driver = driverSnapshot.data();
    if (driver.isOnline !== true || driver.approvalStatus !== "approved") return;

    await sendToDriver(driverRef, driver, {
      action: "cancelRide",
      rideId: String(event.params.rideId)
    });
  }
);


// Realtime Database onDisconnect removes this driver's presence record.
// This server-side trigger then marks the Firestore driver profile offline.
exports.markDriverOfflineAfterDisconnect = onValueDeleted(
  {
    ref: "/presence/{uid}",
    instance: "mersin-bc8c1-default-rtdb",
    region: "us-central1"
  },
  async (event) => {
    const uid = event.params.uid;
    if (!uid) return;

    // A driver may reconnect and publish a fresh presence record shortly
    // after a transient network drop. Do not let this older delete event
    // overwrite that newer online state.
    // Allow Android Firebase clients time to reconnect and republish presence
    // after short network handoffs before declaring an active driver offline.
    await new Promise((resolve) => setTimeout(resolve, 20000));
    const currentPresence = await event.data.ref.once("value");
    if (currentPresence.exists()) return;

    const db = getFirestore();
    await db.collection("drivers").doc(uid).update({ isOnline: false });
    await db.collection("publicDriverLocations").doc(uid).delete();
  }
);
