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
        versionCode = 12 // Raise for every upload, or Amazon won't deliver it.
        versionName = "0.0.12"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Real packs, made by the pack tool. Git ignores them, so GitHub builds with the generated pack alone.
    sourceSets["main"].assets.directories += "../private-packs"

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

dependencies {
    implementation(project(":core"))

    // Only for FileProvider, the standard way to let the camera app write a full-size photo.
    implementation("androidx.core:core:1.17.0")

    // Runs the paint tests on a device or emulator, because they need Android's own drawing code. Not in the app.
    androidTestImplementation("androidx.test:runner:1.7.0")
}
