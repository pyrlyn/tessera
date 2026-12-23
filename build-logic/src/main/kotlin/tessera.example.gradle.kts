// Convention for example apps: a native executable per target with `main` as entry point, and kotlin.test.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    listOf(macosArm64(), macosX64(), linuxX64(), linuxArm64(), mingwX64()).forEach { target ->
        target.binaries.executable {
            entryPoint = "main"
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":tessera-widgets"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
