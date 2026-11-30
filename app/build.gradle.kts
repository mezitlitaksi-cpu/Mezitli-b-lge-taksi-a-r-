plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mezitlibolgetaksi.cagri"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mezitlibolgetaksi.cagri"
        minSdk = 26
        targetSdk = 32
        versionCode = 1
        versionName = "1.0"
    }
}
