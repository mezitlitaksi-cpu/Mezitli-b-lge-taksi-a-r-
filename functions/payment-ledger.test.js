"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const {
  buildRidePaymentRecord,
  buildLedgerEntries,
  summarizeDriverLedger
} = require("./payment-ledger");

const fixedNow = new Date("2026-12-12T08:00:00.000Z");

function ride(overrides = {}) {
  return {
    status: "completed",
    customerId: "customer-1",
    driverId: "driver-1",
    paymentMethod: "cash",
    finalFare: 300,
    promotionAmount: 50,
    estimatedFare: 330,
    ...overrides
  };
}

test("creates cash payment record from confirmed final fare, not estimate", () => {
  const record = buildRidePaymentRecord("ride-1", ride(), fixedNow);
  assert.equal(record.grossFare, 300);
  assert.equal(record.passengerPayable, 250);
  assert.equal(record.commissionAmount, 45);
  assert.equal(record.commissionVatRate, 0.20);
  assert.equal(record.commissionVatAmount, 9);
  assert.equal(record.platformFeeInvoiceTotal, 54);
  assert.equal(record.driverEarning, 246);
  assert.equal(record.paymentStatus, "cash_collection_not_verified");
  assert.equal(record.moneyMovementEnabled, false);
});

test("cash ledger records commission and promotion separately", () => {
  const record = buildRidePaymentRecord("ride-2", ride(), fixedNow);
  const entries = buildLedgerEntries(record, fixedNow);
  assert.deepEqual(entries.map((entry) => entry.type), [
    "commission_due",
    "promotion_reimbursement_due",
    "platform_commission_vat_payable"
  ]);
  assert.equal(entries[0].driverBalanceDelta, 45);
  assert.equal(entries[1].driverBalanceDelta, -50);
  assert.equal(entries[2].amount, 9);
  assert.equal(entries[2].driverBalanceDelta, 9);
  const summary = summarizeDriverLedger(entries);
  assert.equal(summary.platformCommissionVatPayable, 9);
  assert.equal(summary.netDriverBalanceDueToPlatform, 4);
});

test("cash without promotion leaves commission receivable", () => {
  const record = buildRidePaymentRecord("ride-3", ride({ promotionAmount: 0 }), fixedNow);
  const summary = summarizeDriverLedger(buildLedgerEntries(record, fixedNow));
  assert.equal(summary.cashCommissionDue, 45);
  assert.equal(summary.promotionSupportDue, 0);
  assert.equal(summary.platformCommissionVatPayable, 9);
  assert.equal(summary.netDriverBalanceDueToPlatform, 54);
});

test("card ledger tracks driver earning as pending and does not mark it paid", () => {
  const record = buildRidePaymentRecord("ride-4", ride({
    paymentMethod: "card",
    promotionAmount: 50
  }), fixedNow);
  const entries = buildLedgerEntries(record, fixedNow);
  assert.equal(record.paymentStatus, "awaiting_provider");
  assert.deepEqual(entries.map((entry) => entry.type), [
    "platform_commission_revenue",
    "platform_commission_vat_payable",
    "card_driver_earning_pending"
  ]);
  assert.equal(entries[0].amount, 45);
  assert.equal(entries[1].amount, 9);
  assert.equal(entries[1].driverBalanceDelta, 0);
  assert.equal(entries[2].amount, 246);
  assert.equal(record.moneyMovementEnabled, false);
});

test("rejects estimated fare when final fare is absent", () => {
  assert.throws(
    () => buildRidePaymentRecord("ride-5", ride({ finalFare: undefined }), fixedNow),
    /finalFare/
  );
});

test("rejects non-completed rides and invalid payment methods", () => {
  assert.throws(
    () => buildRidePaymentRecord("ride-6", ride({ status: "inProgress" }), fixedNow),
    /completed/
  );
  assert.throws(
    () => buildRidePaymentRecord("ride-7", ride({ paymentMethod: "unknown" }), fixedNow),
    /paymentMethod/
  );
});
