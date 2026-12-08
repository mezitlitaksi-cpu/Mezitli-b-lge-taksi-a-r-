const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const source = fs.readFileSync(path.join(__dirname, "..", "index.js"), "utf8");

test("new ride notification resolves only the explicitly targeted driver", () => {
  assert.match(source, /ride\.targetDriverId/);
  assert.match(source, /collection\(["']drivers["']\)\.doc\(targetDriverId\)/);
  assert.match(source, /await driverRef\\.get\\(\\)/);
  assert.match(source, /driver\.isOnline !== true/);
  assert.match(source, /driver\.approvalStatus !== ["']approved["']/);
});

test("new ride notification does not query and fan out to every online driver", () => {
  assert.doesNotMatch(
    source,
    /collection\(["']drivers["']\)\.where\(["']isOnline["']/
  );
});

test("customer cancellation is addressed to the ride's target driver", () => {
  const cancellationHandler = source.slice(
    source.indexOf("exports.notifyDriversOnCustomerRideCancellation"),
    source.indexOf("exports.markDriverOfflineAfterDisconnect")
  );
  assert.match(cancellationHandler, /after\.targetDriverId/);
  assert.match(cancellationHandler, /doc\(targetDriverId\)/);
  assert.match(cancellationHandler, /driver\.isOnline !== true/);
  assert.match(cancellationHandler, /driver\.approvalStatus !== ["']approved["']/);
});

test("FCM multicast requests are split into batches of at most 500", () => {
  assert.match(source, /i \+= 500/);
  assert.match(source, /tokens: batch/);
});
