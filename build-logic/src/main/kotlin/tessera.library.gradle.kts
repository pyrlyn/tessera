// Convention for every tessera library module: Kotlin/Native targets, explicit API, kotlin.test,
// and Maven Central publishing. Coordinates and POM metadata come from gradle.properties
// (GROUP, VERSION_NAME, POM_*; each module sets POM_NAME and POM_DESCRIPTION in its own gradle.properties).
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.vanniktech.maven.publish")
}

group = providers.gradleProperty("GROUP").get()
version = providers.gradleProperty("VERSION_NAME").get()

kotlin {
    explicitApi()

    macosArm64()
    macosX64()
    linuxX64()
    linuxArm64()
    mingwX64()

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
