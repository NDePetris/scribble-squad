import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The command-line tool that turns sheets into pages on a computer.
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_11
}

java {
    targetCompatibility = JavaVersion.VERSION_11
    sourceCompatibility = JavaVersion.VERSION_11
}

application {
    mainClass = "com.ndepetris.coloring.packtool.MainKt"
    applicationDefaultJvmArgs = listOf("-Djava.awt.headless=true", "-Xmx1g")
}

dependencies {
    implementation(project(":core"))
    // Java can't read these two formats by itself. Neither library goes into the tablet app.
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    runtimeOnly("com.twelvemonkeys.imageio:imageio-webp:3.15.3")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

// Folders on the command line are relative to the top of the repo.
tasks.named<JavaExec>("run") {
    workingDir = rootDir
}
