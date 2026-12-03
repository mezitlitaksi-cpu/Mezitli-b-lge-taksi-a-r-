rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    function signedIn() {
      return request.auth != null;
    }

    function isAdmin() {
      return signedIn() && request.auth.token.admin == true;
    }

    function driverApproved(uid) {
      return signedIn()
        && request.auth.uid == uid
        && exists(/databases/$(database)/documents/drivers/$(uid))
        && get(/databases/$(database)/documents/drivers/$(uid)).data.approvalStatus == "approved";
    }

    match /users/{uid} {
      allow create: if signedIn()
        && request.auth.uid == uid
        && request.resource.data.keys().hasOnly(["displayName", "email", "createdAt"])
        && request.resource.data.email == request.auth.token.email;
      allow read: if signedIn() && (request.auth.uid == uid || isAdmin());
      allow update: if signedIn() && request.auth.uid == uid
        && request.resource.data.diff(resource.data).affectedKeys()
          .hasOnly(["displayName"]);
      allow delete: if isAdmin();
    }

    match /drivers/{uid} {
      allow create: if signedIn()
        && request.auth.uid == uid
        && request.resource.data.keys().hasOnly([
          "displayName", "email", "approvalStatus", "isOnline", "createdAt"
        ])
        && request.resource.data.approvalStatus == "pending"
        && request.resource.data.isOnline == false
        && request.resource.data.email == request.auth.token.email;
      allow read: if signedIn() && (request.auth.uid == uid || isAdmin());
      allow update: if isAdmin()
        || (driverApproved(uid)
          && request.resource.data.diff(resource.data).affectedKeys()
            .hasOnly(["isOnline", "location", "locationUpdatedAt"])
          && request.resource.data.isOnline is bool);
      allow delete: if isAdmin();
    }

    match /rideRequests/{rideId} {
      allow create: if signedIn()
        && request.resource.data.customerId == request.auth.uid
        && request.resource.data.status == "pending"
        && request.resource.data.driverId == null
        && request.resource.data.keys().hasOnly([
          "customerId", "pickup", "destination", "destinationLocation",
          "customerPhone", "distanceKm", "estimatedFare", "status", "driverId", "createdAt"
        ]);
      allow read: if signedIn() && (
        resource.data.customerId == request.auth.uid
        || resource.data.driverId == request.auth.uid
        || isAdmin()
        || (resource.data.status == "pending"
          && driverApproved(request.auth.uid))
      );
      allow update: if isAdmin()
        || (signedIn()
          && resource.data.status == "pending"
          && resource.data.driverId == null
          && driverApproved(request.auth.uid)
          && request.resource.data.driverId == request.auth.uid
          && request.resource.data.status == "accepted"
          && request.resource.data.diff(resource.data).affectedKeys()
            .hasOnly(["driverId", "status", "acceptedAt"]))
        || (signedIn()
          && resource.data.driverId == request.auth.uid
          && (
            resource.data.status in ["accepted", "arrived", "inProgress"]
            && request.resource.data.diff(resource.data).affectedKeys()
              .hasOnly(["driverLocation", "driverLocationUpdatedAt"])
            || (
              request.resource.data.diff(resource.data).affectedKeys()
                .hasOnly(["status", "driverArrivedAt", "startedAt", "completedAt"])
              && request.resource.data.status in [
                "accepted", "arrived", "inProgress", "completed"
              ]
            )
          ))
        || (signedIn()
          && resource.data.customerId == request.auth.uid
          && resource.data.status == "pending"
          && request.resource.data.status == "cancelled"
          && request.resource.data.diff(resource.data).affectedKeys()
            .hasOnly(["status", "cancelledAt"]));
      allow delete: if isAdmin();
    }
  }
}