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
        // Other native targets must supply their own platform actuals and terminal I/O.
        if (konanTarget.family == Family.OSX || konanTarget.family == Family.LINUX) {
            compilations.getByName("main").apply {
                defaultSourceSet.dependsOn(posixMain)
                cinterops.create("tty") {
                    definitionFile.set(project.file("src/nativeInterop/cinterop/tty.def"))
                }
            }
            compilations.getByName("test").defaultSourceSet.dependsOn(posixTest)
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":tessera-core"))
        }
    }
}
