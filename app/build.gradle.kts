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
        versionCode = 14
        versionName = "3.0"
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
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // MapLibre geçişi: eski harita kodu taşınırken geçici birlikte bulunma.
    implementation("org.maplibre.gl:android-sdk-opengl:13.6.1")
    implementation("org.maplibre.gl:android-plugin-annotation:4.0.0")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-functions")
}
