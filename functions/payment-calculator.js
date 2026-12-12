"use strict";

// MERSİGO payment calculation foundation.
// Preview/accounting only: this module does not charge cards, transfer funds,
// issue invoices, or determine the legally applicable VAT rate.

const DEFAULTS = Object.freeze({
  commissionRate: 0.15,
  vatRate: 0.20, // Configurable example only; confirm with the tax adviser.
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

  if (fareKurus <= 0) throw new RangeError("rideAmount must be greater than zero.");
  if (promotionKurus > fareKurus) {
    throw new RangeError("promotionAmount cannot exceed rideAmount.");
  }
  if (typeof commissionRate !== "number" || commissionRate < 0 || commissionRate > 1) {
    throw new RangeError("commissionRate must be between 0 and 1.");
  }
  if (typeof vatRate !== "number" || vatRate < 0 || vatRate > 1) {
    throw new RangeError("vatRate must be between 0 and 1.");
  }

  const commissionKurus = Math.round(fareKurus * commissionRate);
  const vatKurus = Math.round(commissionKurus * vatRate);
  const driverEarningKurus = fareKurus - commissionKurus;
  const passengerPayableKurus = fareKurus - promotionKurus;

  return Object.freeze({
    currency: DEFAULTS.currency,
    calculationOnly: true,
    moneyMovementEnabled: false,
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
    // VAT is shown separately and is not silently deducted from driverEarning.
    vatTreatment: "separate_platform_service_invoice_pending_tax_review"
  });
}

module.exports = {
  DEFAULTS,
  calculateRidePaymentPreview
};
