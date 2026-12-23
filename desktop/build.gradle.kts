import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.util.TimeZone

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

fun v(name: String) = providers.gradleProperty("v.$name").get()

kotlin {
    jvmToolchain(21)
    // Built with JDK 21, runs on Java 17 or newer (Ubuntu / Raspberry Pi: openjdk-17-jre or -21-jre).
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17); freeCompilerArgs.add("-Xjdk-release=17") }
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:${v("coroutines")}")
    implementation("net.java.dev.jna:jna:${v("jna")}")
    implementation("net.java.dev.jna:jna-platform:${v("jna")}")
    runtimeOnly("org.slf4j:slf4j-nop:${v("slf4j")}")
    testImplementation(kotlin("test"))
}

// Low-RAM JVM flags, shared by `run`, the packaged app and the portable scripts.
val appJvmArgs = listOf("-Xms16m", "-Xmx256m", "-Xss512k", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1",
    "-XX:ReservedCodeCacheSize=48m", "-XX:MaxMetaspaceSize=128m", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30",
    "-Dfile.encoding=UTF-8")

// ---- Portable bundle: plain jars + start scripts (Linux x64 / arm64 = Raspberry Pi, Windows x64). Needs Java 17+.
val portableRuntime: Configuration = configurations.runtimeClasspath.get().copyRecursive()
portableRuntime.dependencies.add(project.dependencies.create("org.jetbrains.compose.desktop:desktop-jvm-linux-arm64:1.7.3"))
portableRuntime.dependencies.add(project.dependencies.create("org.jetbrains.compose.desktop:desktop-jvm-linux-x64:1.7.3"))
val portableDir = layout.buildDirectory.dir("portable/HomeDashboard")
val portableBundle by tasks.registering(Sync::class) {
    into(portableDir)
    from(tasks.jar) { into("lib") }
    from(portableRuntime) { into("lib") }
    from("packaging")
    from("icons/home-dashboard.png")
    // a package that is passed on must carry the licence and the notices of what it bundles
    from(rootProject.files("LICENSE", "THIRD_PARTY_NOTICES.md"))
}
val portableTar by tasks.registering(Tar::class) {
    dependsOn(portableBundle)
    compression = Compression.GZIP
    archiveFileName.set("HomeDashboard-portable-1.0.0.tar.gz")
    destinationDirectory.set(layout.buildDirectory.dir("portable"))
    from(portableDir) {
        into("HomeDashboard")
        eachFile { if (name.endsWith(".sh")) permissions { unix("rwxr-xr-x") } }
    }
}

compose.desktop {
    application {
        mainClass = "homedashboard.desktop.MainKt"
        jvmArgs += appJvmArgs
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "HomeDashboard"
            packageVersion = "1.0.0"
            description = "Home info dashboard: clock, weather, alerts, tropics, news"
            vendor = "Home Dashboard"
            modules("java.desktop", "java.logging", "java.naming", "java.management", "jdk.unsupported", "jdk.crypto.ec", "java.net.http", "java.xml")
            windows {
                iconFile.set(project.file("icons/home-dashboard.ico"))
                menuGroup = "Home Dashboard"
                shortcut = true
                upgradeUuid = "6f1d2c4e-8a3b-4e57-9c21-d0b7a5e3f912"
            }
            linux { iconFile.set(project.file("icons/home-dashboard.png")) }
        }
    }
}

// The packaging plugin writes one jar itself (Skiko without its native files) and stamps it with the clock time of this PC.
// Written in UTC it does not tell the time zone; all other archives have a fixed time (see ../build.gradle.kts).
tasks.withType<AbstractJPackageTask>().configureEach {
    doFirst { TimeZone.setDefault(TimeZone.getTimeZone("UTC")) }
    doLast { TimeZone.setDefault(null) }   // back to the time zone of the PC
}

// ---- Windows app image as a zip (after createDistributable)
val windowsZip by tasks.registering(Zip::class) {
    dependsOn("createDistributable")
    archiveFileName.set("HomeDashboard-windows-x64-1.0.0.zip")
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
    from(layout.buildDirectory.dir("compose/binaries/main/app")) { include("HomeDashboard/**") }
    from("packaging") { include("install_windows.ps1"); into("HomeDashboard") }
    from("icons/home-dashboard.ico") { into("HomeDashboard") }
    from(rootProject.files("LICENSE", "THIRD_PARTY_NOTICES.md")) { into("HomeDashboard") }
}

tasks.test {
    testLogging { events("passed", "failed", "skipped") }
    maxHeapSize = "1g"
}
