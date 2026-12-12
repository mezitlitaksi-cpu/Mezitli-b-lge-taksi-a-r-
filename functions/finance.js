"use strict";

/**
 * Mersigo ride settlement calculator.
 *
 * All monetary inputs/outputs are integer kuruş. This module calculates
 * accounting amounts only; it does not collect money, initiate transfers,
 * or decide whether a payment provider has settled a transaction.
 *
 * commissionBps and promotionBps use basis points:
 *   1000 = 10%, 2000 = 20%.
 */
function assertInteger(name, value, min = 0, max = Number.MAX_SAFE_INTEGER) {
  if (!Number.isSafeInteger(value) || value < min || value > max) {
    throw new TypeError(name + " must be a safe integer between " + min + " and " + max);
  }
}

function percentageOf(amountKurus, basisPoints) {
  return Math.round((amountKurus * basisPoints) / 10000);
}

function calculateRideFinancials(input) {
  if (!input || typeof input !== "object") {
    throw new TypeError("input is required");
  }

  const {
    grossFareKurus,
    promotionBps,
    commissionBps,
    paymentMethod,
    cardFeeBps = 0,
    cardFixedFeeKurus = 0,
    otherCostKurus = 0,
    minimumPlatformProfitKurus
  } = input;

  assertInteger("grossFareKurus", grossFareKurus, 1);
  assertInteger("promotionBps", promotionBps, 0, 10000);
  assertInteger("commissionBps", commissionBps, 0, 10000);
  assertInteger("cardFeeBps", cardFeeBps, 0, 10000);
  assertInteger("cardFixedFeeKurus", cardFixedFeeKurus);
  assertInteger("otherCostKurus", otherCostKurus);
  assertInteger("minimumPlatformProfitKurus", minimumPlatformProfitKurus);

  if (paymentMethod !== "cash" && paymentMethod !== "card") {
    throw new TypeError('paymentMethod must be "cash" or "card"');
  }

  const promotionKurus = percentageOf(grossFareKurus, promotionBps);
  const passengerDueKurus = grossFareKurus - promotionKurus;
  const commissionKurus = percentageOf(grossFareKurus, commissionBps);
  const driverEarningsKurus = grossFareKurus - commissionKurus;

  // A card provider fee is estimated on the amount charged to the passenger.
  // Replace this estimate with the provider's confirmed fee at settlement.
  const cardProcessingFeeKurus = paymentMethod === "card"
    ? percentageOf(passengerDueKurus, cardFeeBps) + cardFixedFeeKurus
    : 0;

  // The platform's gross share is the commission less the promotion subsidy.
  // Cash and card produce the same economic result, but settle through
  // different collection/payout paths.
  const platformGrossShareKurus = commissionKurus - promotionKurus;
  const platformNetContributionKurus =
    platformGrossShareKurus - cardProcessingFeeKurus - otherCostKurus;

  const platformReceivableFromDriverKurus = paymentMethod === "cash"
    ? platformGrossShareKurus
    : 0;
  const cardCollectedByPlatformKurus = paymentMethod === "card"
    ? passengerDueKurus
    : 0;
  const cashCollectedByDriverKurus = paymentMethod === "cash"
    ? passengerDueKurus
    : 0;
  const driverPayoutByPlatformKurus = paymentMethod === "card"
    ? driverEarningsKurus
    : 0;

  return Object.freeze({
    currency: "TRY",
    grossFareKurus,
    promotionBps,
    promotionKurus,
    passengerDueKurus,
    commissionBps,
    commissionKurus,
    driverEarningsKurus,
    paymentMethod,
    cardProcessingFeeKurus,
    otherCostKurus,
    platformGrossShareKurus,
    platformNetContributionKurus,
    minimumPlatformProfitKurus,
    promotionMeetsMinimumProfit:
      platformNetContributionKurus >= minimumPlatformProfitKurus,
    cashCollectedByDriverKurus,
    platformReceivableFromDriverKurus,
    cardCollectedByPlatformKurus,
    driverPayoutByPlatformKurus
  });
}

module.exports = { calculateRideFinancials };
