// Shared configuration lives in build-logic (convention plugins `tessera.library` and `tessera.example`).
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    id("tessera.library")
}

kotlin {
    // POSIX terminal helpers (raw mode, window size, signals, poll/read/write) for every native target.
    // The bindings only use ints and byte pointers, so cinterop commonization makes them usable in nativeMain.
    targets.withType<KotlinNativeTarget>().configureEach {
        compilations.getByName("main").cinterops.create("tty") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/tty.def"))
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":tessera-core"))
        }
    }
}
