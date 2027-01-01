plugins {
    id("tessera.library")
}

kotlin {
    // The CLI has no TUI or third-party runtime dependencies. Shared terminal
    // detection stays in native adapters; parser and generators are common code.
    applyDefaultHierarchyTemplate {
        common {
            group("native") {
                group("unix") {
                    group("apple")
                    group("linux")
                }
            }
        }
    }
}
