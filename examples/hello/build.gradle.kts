import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

plugins {
    id("tessera.example")
}

kotlin {
    sourceSets {
        commonTest.dependencies {
            implementation(project(":tessera-snapshot"))
        }
    }
}

// Run the tests again when only a snapshot changed.
tasks.withType<KotlinNativeTest>().configureEach {
    inputs.files(fileTree("src/commonTest/snapshots")).withPathSensitivity(PathSensitivity.RELATIVE)
}
