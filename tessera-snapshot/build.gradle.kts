import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.Family

plugins {
    id("tessera.library")
}

kotlin {
    applyDefaultHierarchyTemplate()

    // File access for macOS and Linux; Windows has its own in mingwX64Main.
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
