// Kotlin 2.0.21 pins Compose Multiplatform to 1.7.x.
plugins {
    kotlin("jvm") version "2.0.21" apply false
    kotlin("plugin.serialization") version "2.0.21" apply false
    kotlin("plugin.compose") version "2.0.21" apply false
    id("org.jetbrains.compose") version "1.7.3" apply false
}

// Every jar, zip and tar gets one fixed time for all its entries and a fixed order. A zip normally stores the local
// clock time of the PC it is built on, so a published package would tell everybody which time zone that PC is in.
subprojects {
    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
}
