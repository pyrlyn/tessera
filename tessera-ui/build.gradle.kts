plugins {
    id("tessera.library")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":tessera-terminal"))
        }
    }
}
