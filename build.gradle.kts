plugins {
    // AGP 9 compiles the app's Kotlin itself. The Kotlin plugin is only for core and packtool,
    // and must match the version that AGP brings.
    id("com.android.application") version "9.2.1" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.10" apply false
}
