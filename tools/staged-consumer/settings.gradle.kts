import org.gradle.api.initialization.resolve.RepositoriesMode

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

val proofMode = providers.gradleProperty("proofMode").orNull
    ?: error("Set proofMode=staged or central")
require(proofMode in setOf("staged", "central"))
val stageRepository = providers.gradleProperty("stageRepository").orNull

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (proofMode == "staged") {
            require(stageRepository != null) { "staged mode needs an explicit file repository" }
            val stage = java.io.File(stageRepository).canonicalFile
            require(stage.isDirectory) { "staged Maven repository does not exist" }
            exclusiveContent {
                forRepository {
                    maven {
                        name = "tesseraStagedOnly"
                        url = stage.toURI()
                        metadataSources { gradleMetadata(); mavenPom() }
                    }
                }
                filter { includeGroup("io.github.pyrlyn") }
            }
            mavenCentral {
                content { excludeGroup("io.github.pyrlyn") }
            }
        } else {
            require(stageRepository == null) { "central mode must not have a staging repository" }
            mavenCentral {
                metadataSources { gradleMetadata(); mavenPom() }
            }
        }
    }
}

rootProject.name = "tessera-maven-consumer-proof"
include(":cli-consumer", ":test-consumer")
