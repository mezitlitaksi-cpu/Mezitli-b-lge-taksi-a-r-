# MERSİGO Security Review (Draft)

Base: main @ 402498358003e20f19a896c6139536b2d950f380
Branch: security/mersigo-hardening-2026-12-08

This branch is isolated from main. No Firebase deployment is performed from this review.

## Verified findings and branch-only changes

1. FCM targeting — patched in this branch, not deployed
   - The original Cloud Function queried all online drivers and broadcast each new ride notification.
   - functions/index.js now reads only the driver document named by ride.targetDriverId and sends only to that driver's registered FCM tokens, after checking current isOnline == true and approvalStatus == approved.
   - Customer-cancellation notifications are also limited to that same target driver.
   - Invalid registration tokens are removed only from that driver's token array.
   - DriverMessagingService.kt now reads the ride document and verifies targetDriverId == the signed-in driver UID before showing either a new-ride or cancellation notification.
   - Static read-back checks confirmed the broad driver query is absent and the target-driver checks are present. Runtime FCM tests are still required.

2. Driver rejection compatibility — client patch prepared; live-rule proposal isolated
   - Driver app rejectRide() now writes only status=cancelled, cancelledBy=driver, cancelledAt, rejectedAt; the unnecessary driverId write was removed.
   - Passenger app checks rejectedAt to distinguish a declined request from an active-trip cancellation; rejectedAt remains.
   - Added security/live-firestore-pending-rejection-rule-proposal.txt with a narrowly scoped additional update branch for the currently targeted, approved driver to reject only a pending, unassigned ride.
   - The proposal is not the repository firestore.rules file and is not deployed. It assumes the live helper names signedIn() and approvedDriver(uid); confirm the exact deployed helper before applying.
   - Passenger listener source was read back and its rejectedAt flow is unchanged. Emulator and end-to-end tests remain required.

3. Ride status transitions — not yet patched
   - Supplied live rules permit a broader status update branch than the intended sequence.
   - Proposed correction: constrain driver transitions to accepted -> arrived -> inProgress -> completed, with only the matching server timestamp field changed at each transition. Preserve separate driver-location, stop-index, route-change, and cancellation branches.

4. Passenger ride data validation — not yet patched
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
- Run Cloud Functions lint/syntax checks and FCM integration tests against a non-production test project.

## Deployment boundary

Do not merge this branch to main, deploy Firestore rules, deploy Cloud Functions, or distribute APKs as part of this draft review. Those steps require separate review and approval after tests.
