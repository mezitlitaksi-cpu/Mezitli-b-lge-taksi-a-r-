# MERSİGO Security Review (Draft)

Base: main @ 402498358003e20f19a896c6139536b2d950f380
Branch: security/mersigo-hardening-2026-12-08

This branch is isolated from main. No Firebase deployment is performed from this review.

## Verified findings

1. FCM targeting
   - functions/index.js exports notifyOnlineDriversOnNewRide.
   - The trigger currently queries every driver with isOnline == true, then filters approvalStatus == approved.
   - It does not filter by ride.targetDriverId.
   - Firestore read rules may prevent other drivers from reading the ride document, but this does not prevent them receiving the FCM notification.
   - Required correction: send only to the driver identified by targetDriverId; re-read that driver's current approval and online state before sending; validate token list; avoid broad fan-out. Confirm client call flow and stale/offline handling before finalizing.

2. Driver rejection compatibility
   - Driver app rejection writes status=cancelled, cancelledBy=driver, driverId, cancelledAt, rejectedAt.
   - The live rules supplied by the user do not allow this exact changed-key set for pending rejection.
   - Passenger app uses rejectedAt as part of its rejection/cancellation handling; preserve rejectedAt.
   - Required correction: remove unnecessary driverId write, preserve rejectedAt and cancelledAt, and add a narrowly scoped rule allowing only the approved targetDriverId driver to reject a pending ride. Verify passenger listener behavior after rejection.

3. Ride status transitions
   - Supplied live rules permit a broader status update branch than the intended sequence.
   - Required correction: constrain driver transitions to accepted -> arrived -> inProgress -> completed, with only the matching server timestamp field changed at each transition. Preserve separate driver-location, stop-index, route-change, and cancellation branches.

4. Passenger ride data validation
   - Passenger app creates rides with customerId, customerName, pickup, destination, destinationLocation, distanceKm, estimatedFare, status, driverId, targetDriverId, createdAt, passengerCount, optional stops, and optional phoneSharingConsent.
   - Add type/range validation consistent with actual app values and Turkey coordinate bounds. Do not invent new fare rules or alter existing fare calculations.
   - Keep phone contact creation conditional on explicit phoneSharingConsent.

## Required verification before merge or deployment

- Only target driver receives a new-ride FCM message.
- Unapproved/offline target driver receives no new-ride notification.
- A different driver cannot read or accept a targeted ride.
- Target driver can reject a pending ride; passenger sees the rejection; rejectedAt is retained.
- Invalid status jumps are denied; valid sequential transitions succeed.
- Driver and passenger cancellation continue to work.
- Phone number remains inaccessible without explicit consent.
- Online/offline presence and public location lifecycle remain compatible.
- Firebase Emulator Suite rules tests and Android build/tests pass.

## Deployment boundary

Do not merge this branch to main, deploy Firestore rules, deploy Cloud Functions, or distribute APKs as part of this draft review. Those steps require separate review and approval after tests.
