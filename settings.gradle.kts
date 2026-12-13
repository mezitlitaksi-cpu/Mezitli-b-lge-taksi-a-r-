pluginManagement {
    repositories {
        google()
        // Google-hosted Maven Central mirror reduces transient HTTP 429 failures.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Keep the mirror ahead of Maven Central for Android dependencies.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
}

rootProject.name = "MezitliBolgeTaksi"
include(":app", ":customer")
