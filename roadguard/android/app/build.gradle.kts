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
        versionCode = 3
        versionName = "0.3.1"
    }
}

dependencies {
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("androidx.work:work-runtime:2.10.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("commons-net:commons-net:3.11.1")
    implementation("com.github.mwiede:jsch:0.2.21")
}
