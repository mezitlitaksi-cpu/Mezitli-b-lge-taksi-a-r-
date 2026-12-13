"use strict";

// MERSİGO payment calculation foundation.
// Preview/accounting only: no card charge, bank transfer, invoice, or live ride write.

const DEFAULTS = Object.freeze({
  commissionRate: 0.15,
  vatRate: 0.20, // Example only; confirm the applicable rate with a tax adviser.
  currency: "TRY"
});

function toKurus(value, fieldName) {
  if (typeof value !== "number" || !Number.isFinite(value) || value < 0) {
    throw new TypeError(fieldName + " must be a finite, non-negative number.");
  }
  return Math.round((value + Number.EPSILON) * 100);
}

function fromKurus(value) {
  return Number((value / 100).toFixed(2));
}

function calculateRidePaymentPreview(input) {
  if (!input || typeof input !== "object") {
    throw new TypeError("A calculation input object is required.");
  }

  const fareKurus = toKurus(input.rideAmount, "rideAmount");
  const promotionKurus = toKurus(input.promotionAmount ?? 0, "promotionAmount");
  const commissionRate = input.commissionRate ?? DEFAULTS.commissionRate;
  const vatRate = input.vatRate ?? DEFAULTS.vatRate;
  const paymentMethod = input.paymentMethod ?? "card";

  if (fareKurus <= 0) throw new RangeError("rideAmount must be greater than zero.");
  if (promotionKurus > fareKurus) {
    throw new RangeError("promotionAmount cannot exceed rideAmount.");
  }
  if (typeof commissionRate !== "number" || !Number.isFinite(commissionRate) ||
      commissionRate < 0 || commissionRate > 1) {
    throw new RangeError("commissionRate must be between 0 and 1.");
  }
  if (typeof vatRate !== "number" || !Number.isFinite(vatRate) ||
      vatRate < 0 || vatRate > 1) {
    throw new RangeError("vatRate must be between 0 and 1.");
  }
  if (!["card", "cash"].includes(paymentMethod)) {
    throw new RangeError('paymentMethod must be "card" or "cash".');
  }

  const commissionKurus = Math.round(fareKurus * commissionRate);
  const vatKurus = Math.round(commissionKurus * vatRate);
  const driverEarningKurus = fareKurus - commissionKurus - vatKurus;
  const passengerPayableKurus = fareKurus - promotionKurus;

  // Positive cashNetDueFromDriver means the driver owes MERSİGO.
  // Negative means MERSİGO owes the driver the remaining promotion support.
  const totalServiceFeeKurus = commissionKurus + vatKurus;
  const cashNetDueFromDriverKurus = totalServiceFeeKurus - promotionKurus;

  return Object.freeze({
    currency: DEFAULTS.currency,
    calculationOnly: true,
    moneyMovementEnabled: false,
    paymentMethod,
    rideAmount: fromKurus(fareKurus),
    passengerPayable: fromKurus(passengerPayableKurus),
    promotionAmount: fromKurus(promotionKurus),
    promotionFundedBy: "MERSIGO",
    commissionRate,
    commissionAmount: fromKurus(commissionKurus),
    vatRate,
    vatAmount: fromKurus(vatKurus),
    platformFeeInvoiceTotal: fromKurus(commissionKurus + vatKurus),
    driverEarning: fromKurus(driverEarningKurus),
    // Card: provider collection and driver payout are separate settlement legs.
    cardCollectionAmount: paymentMethod === "card" ? fromKurus(passengerPayableKurus) : 0,
    cardPromotionFunding: paymentMethod === "card" ? fromKurus(promotionKurus) : 0,
    driverPayoutAmount: paymentMethod === "card" ? fromKurus(driverEarningKurus) : 0,
    // Cash: the driver collects the passenger amount; promotion support and
    // commission receivable are offset only in this preview, not transferred.
    cashCollectedByDriver: paymentMethod === "cash" ? fromKurus(passengerPayableKurus) : 0,
    promotionReimbursementDueToDriver: paymentMethod === "cash" ? fromKurus(promotionKurus) : 0,
    commissionReceivableFromDriver: paymentMethod === "cash" ? fromKurus(commissionKurus + vatKurus) : 0,
    cashNetDueFromDriver: paymentMethod === "cash" ? fromKurus(cashNetDueFromDriverKurus) : 0,
    cashNetSettlementMeaning: "positive_driver_owes_mersigo_negative_mersigo_owes_driver",
    vatTreatment: "separate_platform_service_invoice_pending_tax_review"
  });
}

module.exports = {
  DEFAULTS,
  calculateRidePaymentPreview
};
