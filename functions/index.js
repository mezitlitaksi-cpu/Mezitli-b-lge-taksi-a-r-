const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onValueDeleted } = require("firebase-functions/v2/database");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

// Sunucu tarafında eski bekleyen çağrıları otomatik temizle.
// Sürücü uygulaması kapalı olsa bile her dakika çalışır; iki dakikayı aşan
// çağrılar artık bildirim kuyruğunda tutulmaz ve başka sürücüye aktarılmaz.
exports.expireStalePendingRides = onSchedule("every 1 minutes", async () => {
  const db = getFirestore();
  const cutoff = Date.now() - 2 * 60 * 1000;
  const snapshot = await db.collection("rideRequests")
    .where("status", "==", "pending")
    .get();

  let expiredCount = 0;
  for (const doc of snapshot.docs) {
    const didExpire = await db.runTransaction(async (transaction) => {
      const latest = await transaction.get(doc.ref);
      if (!latest.exists) return false;
      const ride = latest.data() || {};
      const createdAt = ride.createdAt?.toMillis?.() || 0;
      // Çağrı sorgudan sonra kabul/iptal edildiyse ona dokunma.
      if (ride.status !== "pending" || !createdAt || createdAt > cutoff) return false;
      transaction.update(doc.ref, {
        status: "expired",
        expiredAt: FieldValue.serverTimestamp(),
        expirationReason: "stale_timeout"
      });
      return true;
    });
    if (didExpire) expiredCount++;
  }

  if (expiredCount > 0) {
    console.log("Expired stale pending rides", { count: expiredCount });
  }
});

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
      // Bildirim gönderimi onlineSince/createdAt zaman damgalarının
      // gecikmesine bağlı olmamalı; hedef UID ve sunucu online/onay durumu yeterlidir.
      if (driver.approvalStatus !== "approved" || driver.isOnline !== true) continue;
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
    const driverRejectedPendingRide =
      before.status === "pending" &&
      after.status === "cancelled" &&
      after.cancelledBy === "driver" &&
      after.rejectedAt != null;
    if (!customerCancelled && !expired && !driverRejectedPendingRide) return;

    const rideId = String(event.params.rideId);
    // İptal bildirimi yalnızca önceki hedef sürücüye gider; tüm filoya
    // yayın yapmak yeni atanmış sürücünün çağrı ekranını yanlışlıkla kapatabilir.
    const previousTarget = String(before.targetDriverId || "");
    if (!previousTarget) return;
    const driverRef = getFirestore().collection("drivers").doc(previousTarget);
    const driverSnap = await driverRef.get();
    if (!driverSnap.exists) return;
    const tokens = Array.isArray(driverSnap.data().fcmTokens)
      ? [...new Set(driverSnap.data().fcmTokens.filter((token) => typeof token === "string" && token.trim()))]
      : [];
    for (let i = 0; i < tokens.length; i += 500) {
      const batch = tokens.slice(i, i + 500);
      const response = await getMessaging().sendEachForMulticast({
        tokens: batch,
        data: { action: "cancelRide", rideId, targetDriverId: previousTarget },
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
      if (invalid.length) await driverRef.update({ fcmTokens: FieldValue.arrayRemove(...invalid) });
    }
  }
);



// Bekleyen çağrıya sürücü yanıt vermezse veya sürücü reddederse,
// çağrı en yakın uygun sürücüye sırayla devredilir. Admin SDK işlemi,
// istemcinin hedef sürücüyü değiştirmesine izin vermeyen güvenlik kurallarını aşmadan
// yalnızca sunucu tarafında yapar.
exports.dispatchNextDriverOnRideUnassigned = onDocumentUpdated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const before = event.data?.before?.data();
    const after = event.data?.after?.data();
    if (!before || !after) return;

    const expired = before.status !== "expired" && after.status === "expired";
    const rejected =
      before.status === "pending" &&
      after.status === "cancelled" &&
      after.cancelledBy === "driver" &&
      after.rejectedAt != null;
    if (!expired && !rejected) return;
    // Zaman aşımı nedeniyle otomatik kapatılan eski çağrılar yeniden dağıtılmaz.
    if (expired && after.expirationReason === "stale_timeout") return;

    const rideRef = event.data.after.ref;
    const rideId = String(event.params.rideId);
    const pickup = after.pickup || {};
    const pickupLat = Number(pickup.latitude);
    const pickupLon = Number(pickup.longitude);
    if (!Number.isFinite(pickupLat) || !Number.isFinite(pickupLon)) return;

    const attempted = new Set(
      (Array.isArray(after.attemptedDriverIds) ? after.attemptedDriverIds : [])
        .map((id) => String(id))
        .filter(Boolean)
    );
    const previousTarget = String(after.targetDriverId || before.targetDriverId || "");
    if (previousTarget) attempted.add(previousTarget);

    const db = getFirestore();
    const finishWithoutDriver = async () => {
      await db.runTransaction(async (transaction) => {
        const latest = await transaction.get(rideRef);
        if (!latest.exists) return;
        const current = latest.data() || {};
        const stillEligible =
          current.status === "expired" ||
          (current.status === "cancelled" && current.cancelledBy === "driver" && current.rejectedAt != null);
        if (!stillEligible || String(current.targetDriverId || "") !== previousTarget) return;
        transaction.update(rideRef, {
          status: "noDriversAvailable",
          attemptedDriverIds: [...attempted],
          dispatchFinishedAt: FieldValue.serverTimestamp()
        });
      });
    };
    if (attempted.size >= 6) {
      await finishWithoutDriver();
      return;
    }
    const drivers = await db.collection("drivers")
      .where("approvalStatus", "==", "approved")
      .get();
    const now = Date.now();
    const candidates = [];

    const distanceKm = (lat1, lon1, lat2, lon2) => {
      const rad = (value) => value * Math.PI / 180;
      const dLat = rad(lat2 - lat1);
      const dLon = rad(lon2 - lon1);
      const a = Math.sin(dLat / 2) ** 2 +
        Math.cos(rad(lat1)) * Math.cos(rad(lat2)) * Math.sin(dLon / 2) ** 2;
      return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    };

    for (const driverDoc of drivers.docs) {
      if (attempted.has(driverDoc.id)) continue;
      const driver = driverDoc.data();
      if (driver.isOnline !== true) continue;
      const locationSnap = await db.collection("publicDriverLocations").doc(driverDoc.id).get();
      if (!locationSnap.exists) continue;
      const location = locationSnap.data() || {};
      const updatedAt = location.updatedAt?.toMillis?.() || 0;
      const lat = Number(location.latitude);
      const lon = Number(location.longitude);
      if (location.isOnline !== true || now - updatedAt > 90000 ||
          !Number.isFinite(lat) || !Number.isFinite(lon)) continue;
      const distance = distanceKm(pickupLat, pickupLon, lat, lon);
      if (distance <= 15) candidates.push({ id: driverDoc.id, distance });
    }
    candidates.sort((a, b) => a.distance - b.distance);
    const next = candidates[0];
    if (!next) {
      await finishWithoutDriver();
      return;
    }

    let assigned = false;
    await db.runTransaction(async (transaction) => {
      const latest = await transaction.get(rideRef);
      if (!latest.exists) return;
      const current = latest.data() || {};
      const stillEligible =
        (current.status === "expired" && after.status === "expired") ||
        (current.status === "cancelled" && current.cancelledBy === "driver" && current.rejectedAt != null);
      if (!stillEligible || String(current.targetDriverId || "") !== previousTarget) return;

      transaction.update(rideRef, {
        status: "pending",
        driverId: null,
        targetDriverId: next.id,
        attemptedDriverIds: [...attempted],
        createdAt: FieldValue.serverTimestamp(),
        dispatchUpdatedAt: FieldValue.serverTimestamp(),
        cancelledBy: FieldValue.delete(),
        cancelledAt: FieldValue.delete(),
        rejectedAt: FieldValue.delete(),
        expiredAt: FieldValue.delete()
      });
      assigned = true;
    });
    if (assigned) {
      console.log("Ride reassigned to next nearby approved driver", {
        rideId,
        previousTarget,
        nextDriverId: next.id,
        distanceKm: Number(next.distance.toFixed(2))
      });
    }
  }
);

// Sunucu yeni hedef sürücüyü atadıktan sonra yalnızca o sürücüye çağrı bildirimi gönder.
exports.notifyDriverOnRideReassignment = onDocumentUpdated(
  { document: "rideRequests/{rideId}" },
  async (event) => {
    const before = event.data?.before?.data();
    const after = event.data?.after?.data();
    if (!before || !after || after.status !== "pending") return;
    const previousTarget = String(before.targetDriverId || "");
    const targetDriverId = String(after.targetDriverId || "");
    if (!targetDriverId || targetDriverId === previousTarget) return;

    const driverRef = getFirestore().collection("drivers").doc(targetDriverId);
    const driverSnap = await driverRef.get();
    if (!driverSnap.exists) return;
    const driver = driverSnap.data() || {};
    const onlineSince = driver.onlineSince?.toMillis?.();
    const createdAt = after.createdAt?.toMillis?.();
    if (driver.approvalStatus !== "approved" || driver.isOnline !== true ||
        !onlineSince || !createdAt || createdAt < onlineSince) return;
    const tokens = Array.isArray(driver.fcmTokens)
      ? [...new Set(driver.fcmTokens.filter((token) => typeof token === "string" && token.trim()))]
      : [];
    for (let i = 0; i < tokens.length; i += 500) {
      const batch = tokens.slice(i, i + 500);
      const response = await getMessaging().sendEachForMulticast({
        tokens: batch,
        data: {
          rideId: String(event.params.rideId),
          targetDriverId,
          destination: String(after.destination || "Belirtilmedi"),
          estimatedFare: String(Number(after.estimatedFare || 0)),
          distanceKm: String(Number(after.distanceKm || 0)),
          title: "Yeni taksi çağrısı",
          body: "Yakınınızdaki yeni müşteri çağrısı"
        },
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
      if (invalid.length) await driverRef.update({ fcmTokens: FieldValue.arrayRemove(...invalid) });
    }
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
    await db.collection("drivers").doc(uid).update({
      isOnline: false,
      onlineSince: FieldValue.delete()
    });
    await db.collection("publicDriverLocations").doc(uid).delete();
  }
);
