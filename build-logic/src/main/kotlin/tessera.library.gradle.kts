// Convention for every tessera library module: Kotlin/Native targets, explicit API, kotlin.test.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    explicitApi()

    macosArm64()
    macosX64()
    linuxX64()
    linuxArm64()

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
