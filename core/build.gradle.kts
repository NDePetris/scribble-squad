import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Plain Kotlin with no Android code, shared by the tablet app and packtool.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_11
}

java {
    targetCompatibility = JavaVersion.VERSION_11
    sourceCompatibility = JavaVersion.VERSION_11
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}
