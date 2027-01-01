plugins {
    id("tessera.library")
}

kotlin {
    applyDefaultHierarchyTemplate()

    // File access for macOS and Linux; Windows has its own in mingwX64Main.
    val posixMain = sourceSets.create("posixMain") {
        dependsOn(sourceSets.getByName("commonMain"))
    }

    // Use the existing default family source sets for the platform-specific
    // mkdir ABI; both share the portable POSIX file implementation.
    sourceSets.getByName("macosMain").dependsOn(posixMain)
    sourceSets.getByName("linuxMain").dependsOn(posixMain)

    sourceSets {
        commonMain.dependencies {
            api(project(":tessera-ui"))
        }
    }
}
