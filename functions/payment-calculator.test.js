"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const { calculateRidePaymentPreview } = require("./payment-calculator");

test("300 TL ride with 50 TL MERSİGO promotion", () => {
  const result = calculateRidePaymentPreview({
    rideAmount: 300,
    promotionAmount: 50
  });
  assert.equal(result.passengerPayable, 250);
  assert.equal(result.commissionAmount, 45);
  assert.equal(result.vatAmount, 9);
  assert.equal(result.platformFeeInvoiceTotal, 54);
  assert.equal(result.driverEarning, 255);
  assert.equal(result.moneyMovementEnabled, false);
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
