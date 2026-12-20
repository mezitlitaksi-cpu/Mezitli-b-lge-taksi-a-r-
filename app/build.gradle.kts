plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.mezitlibolgetaksi.cagri"
    compileSdk = 35

    defaultConfig {
        // Keep the previous driver app installed; this build gets its own package identity.
        applicationId = "com.mezitlibolgetaksi.surucu.yeni"
        minSdk = 26
        targetSdk = 33
        versionCode = 16
        versionName = "2.11.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    // MapLibre Native is introduced alongside osmdroid while the map interaction
    // layer is migrated; osmdroid remains the fallback until parity is verified.
    implementation("org.maplibre.gl:android-sdk:13.6.1")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-database")
}
