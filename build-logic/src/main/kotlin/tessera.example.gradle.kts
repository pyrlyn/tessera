// Convention for example apps: a native executable per target with `main` as entry point.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    listOf(macosArm64(), macosX64(), linuxX64(), linuxArm64()).forEach { target ->
        target.binaries.executable {
            entryPoint = "main"
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":tessera-widgets"))
        }
    }
}
