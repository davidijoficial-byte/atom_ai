plugins {
    id("com.android.application")
}

android {
    namespace = "com.roadguard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.roadguard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
}
dependencies {
    implementation("org.nanohttpd:nanohttpd:2.3.1")
}
