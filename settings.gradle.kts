pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "tessera"

include(":tessera-core", ":tessera-terminal", ":tessera-ui", ":tessera-widgets", ":tessera-snapshot", ":tessera-cli", ":tessera-test")

// Every directory under examples/ with a build file is an example app.
file("examples").listFiles()
    ?.filter { it.isDirectory && it.resolve("build.gradle.kts").exists() }
    ?.sortedBy { it.name }
    ?.forEach { include(":examples:${it.name}") }
