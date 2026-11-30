plugins {
    id("com.android.application")
}

android {
    namespace = "com.musia.musicplayer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.musia.musicplayer"
        minSdk = 19
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
