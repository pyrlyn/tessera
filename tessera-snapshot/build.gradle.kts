import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.Family

plugins {
    id("tessera.library")
}

kotlin {
    applyDefaultHierarchyTemplate()

    // File access is POSIX only, like the terminal backend in tessera-terminal.
    val posixMain = sourceSets.create("posixMain") {
        dependsOn(sourceSets.getByName("commonMain"))
    }

    targets.withType<KotlinNativeTarget>().configureEach {
        if (konanTarget.family == Family.OSX || konanTarget.family == Family.LINUX) {
            compilations.getByName("main").defaultSourceSet.dependsOn(posixMain)
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":tessera-ui"))
        }
    }
}
