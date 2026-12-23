import java.util.Properties

plugins {
    id("com.android.application")
}

// Upload key, kept out of git. Without it, assembleRelease makes an unsigned APK.
val signing = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.ndepetris.coloring"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ndepetris.coloring" // Never change: a new ID loses saved pictures.
        minSdk = 28 // Fire OS 7
        targetSdk = 30 // Fire OS 8
        versionCode = 1 // Raise for every upload, or Amazon won't deliver it.
        versionName = "0.0.1"
    }

    signingConfigs {
        if (!signing.isEmpty) {
            create("upload") {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("password")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("password")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("upload")
        }
    }

    lint {
        disable += "ExpiredTargetSdkVersion" // A Google Play rule; this app ships through Amazon.
    }
}
