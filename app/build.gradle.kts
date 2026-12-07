plugins { id("com.android.application") }

android {
    namespace = "com.atomai.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.matchlive.player"
        minSdk = 23
        targetSdk = 28
        versionCode = 2
        versionName = "1.1.0"
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("commons-net:commons-net:3.11.1")
}