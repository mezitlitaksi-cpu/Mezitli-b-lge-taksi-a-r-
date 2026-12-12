const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onValueDeleted } = require("firebase-functions/v2/database");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { Timestamp } = require("firebase-admin/firestore");
const { buildRidePaymentRecord, buildLedgerEntries } = require("./payment-ledger");
const { summarizeDriverLedger } = require("./payment-ledger");

initializeApp();

exports.notifyOnlineDriversOnNewRide = onDocumentCreated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const ride = event.data?.data();
    if (!ride || ride.status !== "pending") return;

    const db = getFirestore();
    const rideId = event.params.rideId;
    const targetDriverId = String(ride.targetDriverId || "");
    if (!targetDriverId) {
      console.warn("Ride request has no targetDriverId; push was not sent.", rideId);
      return;
    }

    // Yolcu çağrısı yalnızca kendisine atanmış çevrimiçi/onaylı sürücüye gider.
    const driverDoc = await db.collection("drivers").doc(targetDriverId).get();
    if (!driverDoc.exists) return;
    const driver = driverDoc.data();
    if (driver.isOnline !== true || driver.approvalStatus !== "approved") return;

    const tokens = Array.isArray(driver.fcmTokens)
      ? [...new Set(driver.fcmTokens.filter(Boolean))]
      : [];
    if (!tokens.length) {
      console.warn("No registered FCM token for target driver.", targetDriverId);
      return;
    }

    const destination = String(ride.destination || "Belirtilmedi");
    const fare = Number(ride.estimatedFare || 0);
    const distanceKm = Number(ride.distanceKm || 0);
    for (let i = 0; i < tokens.length; i += 500) {
      const batch = tokens.slice(i, i + 500);
      const response = await getMessaging().sendEachForMulticast({
        tokens: batch,
        data: {
          rideId: String(rideId),
          destination,
          estimatedFare: String(fare),
          distanceKm: String(distanceKm),
          title: "Yeni taksi çağrısı",
          body: "Yeni müşteri çağrısı: " + destination
        },
        // Kısa bağlantı kesintilerinde çağrı kaybolmasın; ekran açıldığında
        // uygulama Firestore'dan status=pending durumunu yeniden doğrular.
        android: { priority: "high", ttl: 5 * 60 * 1000 }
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
        await driverDoc.ref.update({
          fcmTokens: FieldValue.arrayRemove(...invalid)
        });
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


// Completed rides can create server-owned calculation records only when a
// trusted admin workflow has supplied paymentMethod and finalFare.
// No client payment record writes, provider calls, or money movement occur here.
exports.createRidePaymentLedgerOnCompletion = onDocumentUpdated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const before = event.data?.before?.data();
    const after = event.data?.after?.data();
    if (!before || !after) return;
    if (before.status === "completed" || after.status !== "completed") return;
    if (!["card", "cash"].includes(after.paymentMethod)) {
      console.warn("Payment ledger skipped: paymentMethod is not approved.", event.params.rideId);
      return;
    }

    const db = getFirestore();
    const rideId = String(event.params.rideId);
    const paymentRef = db.collection("ridePayments").doc(rideId);
    const now = new Date();
    let payment;
    let entries;
    try {
      payment = buildRidePaymentRecord(rideId, after, now);
      entries = buildLedgerEntries(payment, now);
    } catch (error) {
      console.error("Payment ledger skipped: invalid completed ride.", rideId, error.message);
      return;
    }

    await db.runTransaction(async (transaction) => {
      const existing = await transaction.get(paymentRef);
      if (existing.exists) return;
      const ledgerRefs = entries.map((entry) =>
        db.collection("paymentLedger").doc(entry.id)
      );
      const existingEntries = [];
      for (const ledgerRef of ledgerRefs) {
        existingEntries.push(await transaction.get(ledgerRef));
      }
      if (existingEntries.some((snapshot) => snapshot.exists)) {
        throw new Error("Partial payment ledger already exists; manual review required.");
      }
      transaction.create(paymentRef, {
        ...payment,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      });
      entries.forEach((entry, index) => {
        transaction.create(ledgerRefs[index], {
          ...entry,
          createdAt: FieldValue.serverTimestamp()
        });
      });
    });
  }
);


// Admin-only daily readout. Dates are interpreted as UTC calendar days.
// This reports ledger balances; it does not initiate collection or payout.
exports.getDailyDriverPaymentSummary = onCall(async (request) => {
  if (!request.auth || request.auth.token.admin !== true) {
    throw new HttpsError("permission-denied", "Only an administrator can view payment summaries.");
  }
  const driverId = request.data?.driverId;
  const date = request.data?.date;
  if (typeof driverId !== "string" || !driverId.trim() ||
      typeof date !== "string" || !/^\\d{4}-\\d{2}-\\d{2}$/.test(date)) {
    throw new HttpsError("invalid-argument", "driverId and date (YYYY-MM-DD) are required.");
  }
  const start = new Date(date + "T00:00:00.000Z");
  if (Number.isNaN(start.getTime()) || start.toISOString().slice(0, 10) !== date) {
    throw new HttpsError("invalid-argument", "date is not a valid calendar date.");
  }
  const end = new Date(start.getTime() + 24 * 60 * 60 * 1000);
  const snapshot = await getFirestore().collection("paymentLedger")
    .where("driverId", "==", driverId)
    .where("createdAt", ">=", Timestamp.fromDate(start))
    .where("createdAt", "<", Timestamp.fromDate(end))
    .get();
  const entries = snapshot.docs.map((doc) => doc.data());
  return {
    driverId,
    date,
    timezone: "UTC",
    ...summarizeDriverLedger(entries)
  };
});
