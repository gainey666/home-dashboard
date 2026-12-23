// UI-free: models, parsers, HTTP client, controller (StateFlow). Plain Kotlin/JVM + java.time, so it also
// works unchanged on Android (minSdk 26).
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

fun v(name: String) = providers.gradleProperty("v.$name").get()

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17); freeCompilerArgs.add("-Xjdk-release=17") }
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:${v("coroutines")}")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:${v("serialization")}")
    api("io.ktor:ktor-client-core:${v("ktor")}")
    implementation("io.ktor:ktor-client-okhttp:${v("ktor")}")
    testImplementation(kotlin("test"))
}

tasks.test {
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
