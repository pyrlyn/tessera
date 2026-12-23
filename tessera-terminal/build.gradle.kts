// Shared configuration lives in build-logic (convention plugins `tessera.library` and `tessera.example`).
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.Family

plugins {
    id("tessera.library")
}

kotlin {
    applyDefaultHierarchyTemplate()

    val posixMain = sourceSets.create("posixMain") {
        dependsOn(sourceSets.getByName("commonMain"))
    }
    val posixTest = sourceSets.create("posixTest") {
        dependsOn(sourceSets.getByName("commonTest"))
    }

    targets.withType<KotlinNativeTarget>().configureEach {
        // Windows has its own actuals in mingwX64Main; any other native target must supply them too.
        if (konanTarget.family == Family.OSX || konanTarget.family == Family.LINUX) {
            compilations.getByName("main").apply {
                defaultSourceSet.dependsOn(posixMain)
                cinterops.create("tty") {
                    definitionFile.set(project.file("src/nativeInterop/cinterop/tty.def"))
                }
            }
            compilations.getByName("test").defaultSourceSet.dependsOn(posixTest)
        }
        if (konanTarget.family == Family.MINGW) {
            compilations.getByName("main").cinterops.create("winConsole") {
                definitionFile.set(project.file("src/nativeInterop/cinterop/win_console.def"))
                includeDirs(project.file("src/nativeInterop/windows"))
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":tessera-core"))
        }
    }
}
