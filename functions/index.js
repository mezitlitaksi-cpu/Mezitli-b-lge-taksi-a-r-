const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onValueDeleted } = require("firebase-functions/v2/database");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

exports.notifyOnlineDriversOnNewRide = onDocumentCreated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const ride = event.data?.data();
    if (!ride || ride.status !== "pending") return;

    const targetDriverId = String(ride.targetDriverId || "");
    if (!targetDriverId) return;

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
      if (driverDoc.id !== targetDriverId) continue;
      const driver = driverDoc.data();
      if (driver.approvalStatus !== "approved") continue;
      const tokens = Array.isArray(driver.fcmTokens) ? driver.fcmTokens.filter(Boolean) : [];
      for (let i = 0; i < tokens.length; i += 500) {
        const batch = tokens.slice(i, i + 500);
        sends.push(getMessaging().sendEachForMulticast({
          tokens: batch,
          data: {
            rideId: String(rideId),
            targetDriverId,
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


// Yeni sohbet mesajını yalnızca yolculuğun diğer katılımcısına data-only FCM ile bildir.
exports.notifyRideParticipantOnNewMessage = onDocumentCreated(
  { document: "rideRequests/{rideId}/messages/{messageId}" },
  async (event) => {
    const message = event.data?.data();
    if (!message || typeof message.text !== "string" || !message.text.trim()) return;

    const rideId = String(event.params.rideId);
    const messageId = String(event.params.messageId);
    const senderId = String(message.senderId || "");
    if (!senderId) return;

    const rideRef = getFirestore().collection("rideRequests").doc(rideId);
    const rideSnap = await rideRef.get();
    if (!rideSnap.exists) return;
    const ride = rideSnap.data() || {};
    if (!["accepted", "arrived", "inProgress"].includes(String(ride.status || ""))) return;

    const customerId = String(ride.customerId || "");
    const driverId = String(ride.driverId || "");
    let recipientId = "";
    let recipientCollection = "";
    if (senderId === customerId && driverId) {
      recipientId = driverId;
      recipientCollection = "drivers";
    } else if (senderId === driverId && customerId) {
      recipientId = customerId;
      recipientCollection = "users";
    } else {
      return;
    }

    const recipientRef = getFirestore().collection(recipientCollection).doc(recipientId);
    const recipientSnap = await recipientRef.get();
    if (!recipientSnap.exists) return;
    const tokens = Array.isArray(recipientSnap.data().fcmTokens)
      ? [...new Set(recipientSnap.data().fcmTokens.filter((token) => typeof token === "string" && token.trim()))]
      : [];

    for (let i = 0; i < tokens.length; i += 500) {
      const batch = tokens.slice(i, i + 500);
      const response = await getMessaging().sendEachForMulticast({
        tokens: batch,
        data: { action: "chatMessage", rideId, messageId },
        android: { priority: "high", ttl: 24 * 60 * 60 * 1000 }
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
        await recipientRef.update({ fcmTokens: FieldValue.arrayRemove(...invalid) });
      }
    }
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
    const customerCancelled =
      before.status !== "cancelled" &&
      after.status === "cancelled" &&
      after.cancelledBy === "customer";
    const expired = before.status !== "expired" && after.status === "expired";
    if (!customerCancelled && !expired) return;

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


// Bekleyen taksi çağrılarını sunucu tarafında iki dakika sonra kapat.
// Kabul edilmiş veya başlamış yolculuklara kesinlikle dokunulmaz.
exports.expireStalePendingRides = onSchedule("every 1 minutes", async () => {
  const db = getFirestore();
  const cutoff = new Date(Date.now() - 2 * 60 * 1000);
  const snapshot = await db.collection("rideRequests")
    .where("status", "==", "pending")
    .where("createdAt", "<=", cutoff)
    .orderBy("createdAt", "asc")
    .limit(500)
    .get();

  if (snapshot.empty) return null;

  // Transactional recheck prevents a driver accepting the ride at the
  // same moment as this scheduled expiry job from being overwritten.
  const results = await Promise.all(snapshot.docs.map((rideDoc) =>
    db.runTransaction(async (transaction) => {
      const current = await transaction.get(rideDoc.ref);
      if (!current.exists) return false;
      const ride = current.data();
      if (ride.status !== "pending" || !ride.createdAt) return false;
      if (ride.createdAt.toDate().getTime() > cutoff.getTime()) return false;

      transaction.update(rideDoc.ref, {
        status: "expired",
        expiredAt: FieldValue.serverTimestamp(),
        expirationReason: "pending_timeout_2_minutes"
      });
      return true;
    })
  ));
  const expiredCount = results.filter(Boolean).length;
  return { expiredCount };
});
