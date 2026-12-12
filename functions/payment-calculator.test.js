"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const { calculateRidePaymentPreview } = require("./payment-calculator");

test("300 TL card ride with 50 TL MERSİGO promotion", () => {
  const result = calculateRidePaymentPreview({
    rideAmount: 300,
    promotionAmount: 50,
    paymentMethod: "card"
  });
  assert.equal(result.passengerPayable, 250);
  assert.equal(result.cardCollectionAmount, 250);
  assert.equal(result.cardPromotionFunding, 50);
  assert.equal(result.driverPayoutAmount, 255);
  assert.equal(result.commissionAmount, 45);
  assert.equal(result.vatAmount, 9);
  assert.equal(result.platformFeeInvoiceTotal, 54);
  assert.equal(result.driverEarning, 255);
  assert.equal(result.moneyMovementEnabled, false);
});

test("300 TL cash ride with 50 TL promotion offsets driver commission receivable", () => {
  const result = calculateRidePaymentPreview({
    rideAmount: 300,
    promotionAmount: 50,
    paymentMethod: "cash"
  });
  assert.equal(result.cashCollectedByDriver, 250);
  assert.equal(result.promotionReimbursementDueToDriver, 50);
  assert.equal(result.commissionReceivableFromDriver, 45);
  assert.equal(result.cashNetDueFromDriver, -5);
  assert.equal(result.driverEarning, 255);
  assert.equal(result.moneyMovementEnabled, false);
});

test("300 TL cash ride without promotion leaves 45 TL commission due to MERSİGO", () => {
  const result = calculateRidePaymentPreview({
    rideAmount: 300,
    paymentMethod: "cash"
  });
  assert.equal(result.cashCollectedByDriver, 300);
  assert.equal(result.promotionReimbursementDueToDriver, 0);
  assert.equal(result.commissionReceivableFromDriver, 45);
  assert.equal(result.cashNetDueFromDriver, 45);
});

test("rejects a promotion larger than the ride fare", () => {
  assert.throws(
    () => calculateRidePaymentPreview({ rideAmount: 100, promotionAmount: 101 }),
    /cannot exceed/
  );
});

test("allows VAT rate to be changed without changing the commission", () => {
  const result = calculateRidePaymentPreview({
    rideAmount: 300,
    vatRate: 0.10
  });
  assert.equal(result.commissionAmount, 45);
  assert.equal(result.vatAmount, 4.5);
});

test("rejects unsupported payment methods", () => {
  assert.throws(
    () => calculateRidePaymentPreview({ rideAmount: 100, paymentMethod: "transfer" }),
    /paymentMethod/
  );
});
