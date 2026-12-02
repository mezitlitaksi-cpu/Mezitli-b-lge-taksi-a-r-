plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mezitlibolgetaksi.cagri"
    compileSdk = 35

    defaultConfig {
        // Keep the previous driver app installed; this build gets its own package identity.
        applicationId = "com.mezitlibolgetaksi.surucu.yeni"
        minSdk = 26
        targetSdk = 33
        versionCode = 3
        versionName = "1.2"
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
}
