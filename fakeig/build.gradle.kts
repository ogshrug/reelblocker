// Test-only stand-in for Instagram: same package name and view ids, so the real service
// pipeline (detect -> policy -> enforce) can be exercised on an emulator without the real app.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.fake.ig"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "com.instagram.android"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "test"
    }
}
