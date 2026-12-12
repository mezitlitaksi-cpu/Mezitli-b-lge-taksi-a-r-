"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const { calculateRideFinancials } = require("./finance");

test("500 TL örneği: %10 promosyon, %20 komisyon, 10 TL gider", () => {
  const result = calculateRideFinancials({
    grossFareKurus: 50000,
    promotionBps: 1000,
    commissionBps: 2000,
    paymentMethod: "card",
    cardFeeBps: 0,
    otherCostKurus: 1000,
    minimumPlatformProfitKurus: 0
  });

  assert.equal(result.passengerDueKurus, 45000);
  assert.equal(result.commissionKurus, 10000);
  assert.equal(result.driverEarningsKurus, 40000);
  assert.equal(result.platformGrossShareKurus, 5000);
  assert.equal(result.platformNetContributionKurus, 4000);
  assert.equal(result.cardCollectedByPlatformKurus, 45000);
  assert.equal(result.driverPayoutByPlatformKurus, 40000);
  assert.equal(result.promotionMeetsMinimumProfit, true);
});

test("nakit ve kartta sürücü hakedişi ile platformun brüt payı aynıdır", () => {
  const common = {
    grossFareKurus: 50000,
    promotionBps: 1000,
    commissionBps: 2000,
    minimumPlatformProfitKurus: 0
  };
  const cash = calculateRideFinancials({ ...common, paymentMethod: "cash" });
  const card = calculateRideFinancials({ ...common, paymentMethod: "card" });

  assert.equal(cash.driverEarningsKurus, card.driverEarningsKurus);
  assert.equal(cash.platformGrossShareKurus, card.platformGrossShareKurus);
  assert.equal(cash.cashCollectedByDriverKurus, 45000);
  assert.equal(cash.platformReceivableFromDriverKurus, 5000);
  assert.equal(card.cardCollectedByPlatformKurus, 45000);
  assert.equal(card.driverPayoutByPlatformKurus, 40000);
});

test("minimum kâr hedefi tutmazsa promosyon uygun sayılmaz", () => {
  const result = calculateRideFinancials({
    grossFareKurus: 50000,
    promotionBps: 1000,
    commissionBps: 2000,
    paymentMethod: "card",
    cardFeeBps: 0,
    otherCostKurus: 1000,
    minimumPlatformProfitKurus: 5000
  });

  assert.equal(result.platformNetContributionKurus, 4000);
  assert.equal(result.promotionMeetsMinimumProfit, false);
});

test("geçersiz oran veya ödeme yöntemi reddedilir", () => {
  assert.throws(() => calculateRideFinancials({
    grossFareKurus: 50000,
    promotionBps: 10001,
    commissionBps: 2000,
    paymentMethod: "cash",
    minimumPlatformProfitKurus: 0
  }), TypeError);

  assert.throws(() => calculateRideFinancials({
    grossFareKurus: 50000,
    promotionBps: 1000,
    commissionBps: 2000,
    paymentMethod: "unknown",
    minimumPlatformProfitKurus: 0
  }), TypeError);
});
