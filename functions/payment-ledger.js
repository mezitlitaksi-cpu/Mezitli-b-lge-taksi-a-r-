"use strict";

// Server-only payment record builder. No provider calls or money movement.
const { calculateRidePaymentPreview } = require("./payment-calculator");

function buildRidePaymentRecord(rideId, ride, now = new Date()) {
  if (!ride || ride.status !== "completed") {
    throw new Error("Only completed rides can produce a payment record.");
  }
  if (typeof ride.driverId !== "string" || !ride.driverId) {
    throw new Error("A completed ride must have a driverId.");
  }
  if (!["card", "cash"].includes(ride.paymentMethod)) {
    throw new Error("Completed ride must have paymentMethod card or cash.");
  }
  // estimatedFare is deliberately not used: only a separately confirmed finalFare.
  if (typeof ride.finalFare !== "number" || !Number.isFinite(ride.finalFare) || ride.finalFare <= 0) {
    throw new Error("A positive, server-approved finalFare is required.");
  }
  const promotionAmount = ride.promotionAmount ?? 0;
  const preview = calculateRidePaymentPreview({
    rideAmount: ride.finalFare,
    promotionAmount,
    paymentMethod: ride.paymentMethod
  });

  return Object.freeze({
    rideId,
    customerId: String(ride.customerId || ""),
    driverId: ride.driverId,
    method: ride.paymentMethod,
    currency: "TRY",
    grossFare: preview.rideAmount,
    promotionAmount: preview.promotionAmount,
    passengerPayable: preview.passengerPayable,
    commissionRate: preview.commissionRate,
    commissionAmount: preview.commissionAmount,
    commissionVatRate: preview.vatRate,
    commissionVatAmount: preview.vatAmount,
    platformFeeInvoiceTotal: preview.platformFeeInvoiceTotal,
    driverEarning: preview.driverEarning,
    paymentStatus: ride.paymentMethod === "cash" ? "cash_collection_not_verified" : "awaiting_provider",
    recordStatus: "calculation_only",
    moneyMovementEnabled: false,
    createdAt: now
  });
}

function buildLedgerEntries(payment, now = new Date()) {
  const entries = [];
  if (payment.method === "cash") {
    if (payment.commissionAmount > 0) {
      entries.push({
        id: payment.rideId + "_cash_commission_due",
        rideId: payment.rideId,
        driverId: payment.driverId,
        type: "commission_due",
        driverBalanceDelta: payment.commissionAmount,
        amount: payment.commissionAmount,
        currency: payment.currency,
        createdAt: now,
        immutable: true
      });
    }
    if (payment.promotionAmount > 0) {
      entries.push({
        id: payment.rideId + "_cash_promotion_support",
        rideId: payment.rideId,
        driverId: payment.driverId,
        type: "promotion_reimbursement_due",
        driverBalanceDelta: -payment.promotionAmount,
        amount: payment.promotionAmount,
        currency: payment.currency,
        createdAt: now,
        immutable: true
      });
    }
  }
  if (payment.method === "card" && payment.commissionAmount > 0) {
    entries.push({
      id: payment.rideId + "_platform_commission_revenue",
      rideId: payment.rideId,
      driverId: payment.driverId,
      type: "platform_commission_revenue",
      driverBalanceDelta: 0,
      amount: payment.commissionAmount,
      currency: payment.currency,
      createdAt: now,
      immutable: true
    });
  }
  if (payment.commissionVatAmount > 0) {
    entries.push({
      id: payment.rideId + "_platform_commission_vat_payable",
      rideId: payment.rideId,
      driverId: payment.driverId,
      type: "platform_commission_vat_payable",
      driverBalanceDelta: payment.method === "cash" ? payment.commissionVatAmount : 0,
      amount: payment.commissionVatAmount,
      currency: payment.currency,
      createdAt: now,
      immutable: true
    });
  }
  if (payment.method === "card") {
    entries.push({
      id: payment.rideId + "_card_driver_earning_pending",
      rideId: payment.rideId,
      driverId: payment.driverId,
      type: "card_driver_earning_pending",
      driverBalanceDelta: -payment.driverEarning,
      amount: payment.driverEarning,
      currency: payment.currency,
      createdAt: now,
      immutable: true
    });
  }
  return entries;
}

function summarizeDriverLedger(entries) {
  const result = {
    currency: "TRY",
    entryCount: entries.length,
    cashCommissionDue: 0,
    promotionSupportDue: 0,
    cardDriverEarningPending: 0,
    platformCommissionRevenue: 0,
    platformCommissionVatPayable: 0,
    netDriverBalanceDueToPlatform: 0,
    moneyMovementEnabled: false
  };
  for (const entry of entries) {
    if (entry.type === "commission_due") result.cashCommissionDue += entry.amount;
    if (entry.type === "promotion_reimbursement_due") result.promotionSupportDue += entry.amount;
    if (entry.type === "card_driver_earning_pending") result.cardDriverEarningPending += entry.amount;
    if (entry.type === "platform_commission_revenue") result.platformCommissionRevenue += entry.amount;
    if (entry.type === "platform_commission_vat_payable") result.platformCommissionVatPayable += entry.amount;
    result.netDriverBalanceDueToPlatform += entry.driverBalanceDelta;
  }
  for (const key of ["cashCommissionDue", "promotionSupportDue", "cardDriverEarningPending", "platformCommissionRevenue", "platformCommissionVatPayable", "netDriverBalanceDueToPlatform"]) {
    result[key] = Number(result[key].toFixed(2));
  }
  return result;
}

module.exports = { buildRidePaymentRecord, buildLedgerEntries, summarizeDriverLedger };
