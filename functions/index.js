const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onValueDeleted } = require("firebase-functions/v2/database");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { getDatabase } = require("firebase-admin/database");

initializeApp();

exports.notifyOnlineDriversOnNewRide = onDocumentCreated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const ride = event.data?.data();
    if (!ride || ride.status !== "pending") return;

    const db = getFirestore();
    const driversSnapshot = await db.collection("drivers")
      .where("isOnline", "==", true)
      .get();

    const rideId = event.params.rideId;
    const destination = String(ride.destination || "Belirtilmedi");
    const fare = Number(ride.estimatedFare || 0);
    const distanceKm = Number(ride.distanceKm || 0);
    const sends = [];

    for (const driverDoc of driversSnapshot.docs) {
      const driver = driverDoc.data();
      if (driver.approvalStatus !== "approved") continue;
      const tokens = Array.isArray(driver.fcmTokens) ? driver.fcmTokens.filter(Boolean) : [];
      for (let i = 0; i < tokens.length; i += 500) {
        const batch = tokens.slice(i, i + 500);
        sends.push(getMessaging().sendEachForMulticast({
          tokens: batch,
          data: {
            rideId: String(rideId),
            destination,
            estimatedFare: String(fare),
            distanceKm: String(distanceKm),
            title: "Yeni taksi çağrısı",
            body: "Yeni müşteri çağrısı: " + destination
          },
          android: { priority: "high", ttl: 60 * 1000 }
        }).then(async (response) => {
          const invalid = [];
          response.responses.forEach((result, index) => {
            const code = result.error?.code || "";
            if (!result.success && (
              code === "messaging/registration-token-not-registered" ||
              code === "messaging/invalid-registration-token"
            )) invalid.push(batch[index]);
          });
          if (invalid.length) {
            await driverDoc.ref.update({
              fcmTokens: FieldValue.arrayRemove(...invalid)
            });
          }
        }));
      }
    }
    await Promise.all(sends);
  }
);


// Müşteri bekleyen çağrıyı iptal ettiğinde, daha önce bildirim gönderilmiş
// sürücü cihazlarına data-only iptal mesajı ile bildirimi kaldırt.
exports.notifyDriversOnCustomerRideCancellation = onDocumentUpdated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const before = event.data?.before?.data();
    const after = event.data?.after?.data();
    if (!before || !after) return;
    if (before.status === "cancelled" ||
        after.status !== "cancelled" ||
        after.cancelledBy !== "customer") return;

    const rideId = String(event.params.rideId);
    const driversSnapshot = await getFirestore().collection("drivers")
      .where("approvalStatus", "==", "approved")
      .get();

    const sends = [];
    for (const driverDoc of driversSnapshot.docs) {
      const driver = driverDoc.data();
      if (driver.isOnline !== true) continue;
      const tokens = Array.isArray(driver.fcmTokens)
        ? driver.fcmTokens.filter(Boolean)
        : [];
      for (let i = 0; i < tokens.length; i += 500) {
        const batch = tokens.slice(i, i + 500);
        sends.push(getMessaging().sendEachForMulticast({
          tokens: batch,
          data: {
            action: "cancelRide",
            rideId
          },
          android: { priority: "high", ttl: 60 * 1000 }
        }).then(async (response) => {
          const invalid = [];
          response.responses.forEach((result, index) => {
            const code = result.error?.code || "";
            if (!result.success && (
              code === "messaging/registration-token-not-registered" ||
              code === "messaging/invalid-registration-token"
            )) invalid.push(batch[index]);
          });
          if (invalid.length) {
            await driverDoc.ref.update({
              fcmTokens: FieldValue.arrayRemove(...invalid)
            });
          }
        }));
      }
    }
    await Promise.all(sends);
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

    // A brief RTDB reconnect can trigger onDisconnect removal even though
    // the driver comes back online immediately. Wait, then verify presence
    // before changing Firestore so a stale delete event cannot force offline.
    await new Promise((resolve) => setTimeout(resolve, 20000));

    const presenceSnapshot = await getDatabase(
      undefined,
      "https://mersin-bc8c1-default-rtdb.firebaseio.com"
    ).ref("presence/" + uid).get();

    if (presenceSnapshot.exists()) {
      console.log("Driver presence recovered; keeping driver online:", uid);
      return;
    }

    await getFirestore().collection("drivers").doc(uid).set({
      isOnline: false
    }, { merge: true });
    console.log("Driver marked offline after confirmed disconnect:", uid);
  }
);
