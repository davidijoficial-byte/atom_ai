plugins {
    id("com.android.application")
}

android {
    packaging {
        resources {
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }

    namespace = "com.roadguard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.roadguard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.4.0"
    }
}

dependencies {
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("org.java-websocket:Java-WebSocket:1.5.7")
    implementation("androidx.work:work-runtime:2.10.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("commons-net:commons-net:3.11.1")
    implementation("com.github.mwiede:jsch:0.2.21")
}
