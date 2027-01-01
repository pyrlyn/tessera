---
title: Build and test
tags:
  - tessera
  - guide
---

# Build and test

[[getting-started|Getting started]] covers building and running an app. This note covers the toolchain,
the build layout, the test commands, CI and publishing.

## Toolchain

| Tool | Version | Where it is set |
|------|---------|-----------------|
| JDK | 21 (Temurin) | [mise.toml](../mise.toml), also used by CI |
| Gradle (wrapper) | 9.9.4 | [gradle/wrapper/gradle-wrapper.properties](../gradle/wrapper/gradle-wrapper.properties) |
| Gradle (mise) | 9.9.4 | [mise.toml](../mise.toml) |
| Kotlin | 2.4.21 | [gradle/libs.versions.toml](../gradle/libs.versions.toml) |
| Maven publish plugin (`com.vanniktech.maven.publish`) | 0.37.0 | [gradle/libs.versions.toml](../gradle/libs.versions.toml) |

`./gradlew` uses the wrapper version; the Gradle version in `mise.toml` is what `mise install` puts on the
`PATH`. The Kotlin plugin downloads the Kotlin/Native compiler on first use.

Native binaries can be built and run on macOS, Linux and Windows. `kotlin.native.ignoreDisabledTargets=true` in
[gradle.properties](../gradle.properties) lets a Linux or Windows host skip the macOS targets instead of failing.

## Build layout

- [settings.gradle.kts](../settings.gradle.kts) includes the seven library modules and every directory
  under `examples/` that has a `build.gradle.kts`.
- [build-logic](../build-logic) holds two convention plugins. `tessera.library` sets up the five native
  targets, explicit API mode, `kotlin.test` and Maven Central publishing. `tessera.example` sets up a
  native executable per target with `main` as the entry point and a dependency on `tessera-widgets`.
- Coordinates and POM metadata come from `gradle.properties` (`GROUP`, `VERSION_NAME`, `POM_*`); each
  library module sets `POM_NAME` and `POM_DESCRIPTION` in its own `gradle.properties`.

## Build and run

```sh
./gradlew :examples:hello:linkDebugExecutableMacosArm64
./examples/hello/build/bin/macosArm64/debugExecutable/hello.kexe
```

Replace `MacosArm64` with `MacosX64`, `LinuxX64` or `LinuxArm64` (and the `bin/` directory accordingly) on
other machines; on Windows it is `MingwX64`, and the binary ends in `.exe`. Run the binary directly in a terminal: an app needs stdin and stdout to be a TTY.

## Test

```sh
./gradlew check                            # all tests that can run on this machine
./gradlew :tessera-widgets:macosArm64Test  # one module, one target
./gradlew :examples:uikit:macosArm64Test   # the UI kit tests
./gradlew :examples:hello:macosArm64Test   # the snapshot tests of hello
```

Tests are `kotlin.test` tests in each module's `commonTest` source set. The widget and UI tests drive the
UI headlessly with `UiTester`, see [[testing|Testing]].

Two checks run outside Gradle; both need the example binaries built first:

```sh
./gradlew :examples:hello:linkDebugExecutableMacosArm64
python3 tools/pty_smoke.py     # runs hello in a pseudo-terminal, see Testing (conpty_smoke.py on Windows)

./gradlew linkDebugExecutableMacosArm64
tools/snapshots.sh             # regenerates docs/images
```

They are described in [[testing#End-to-end check of the terminal backend|Testing]] and
[[testing#Exporting a Buffer|Testing]].

The repository has no separate lint or format task; `kotlin.code.style=official` is set in
`gradle.properties` and the library modules compile in explicit API mode.

## CI

[.github/workflows/ci.yml](../.github/workflows/ci.yml) runs on pull requests to `main` and on pushes to
`main` with Temurin JDK 21. A pull request starts it once, when it is opened, reopened or marked ready for
review; drafts and later pushes start nothing. To run it for the last commit, comment `/ci` or `run ci` on
the pull request ([ci-command.yml](../.github/workflows/ci-command.yml)).

It has three test jobs. The first runs on `ubuntu-latest`: one Gradle invocation compiles the common metadata of the
seven library modules and runs the `linuxX64` tests:

```sh
./gradlew --no-daemon \
  :tessera-core:compileCommonMainKotlinMetadata \
  :tessera-terminal:compileCommonMainKotlinMetadata \
  :tessera-ui:compileCommonMainKotlinMetadata \
  :tessera-widgets:compileCommonMainKotlinMetadata \
  :tessera-snapshot:compileCommonMainKotlinMetadata \
  :tessera-cli:compileCommonMainKotlinMetadata \
  :tessera-test:compileCommonMainKotlinMetadata \
  :tessera-core:linuxX64Test \
  :tessera-terminal:linuxX64Test \
  :tessera-ui:linuxX64Test \
  :tessera-widgets:linuxX64Test \
  :tessera-snapshot:linuxX64Test \
  :tessera-cli:linuxX64Test \
  :tessera-test:linuxX64Test \
  :examples:hello:linuxX64Test \
  :examples:uikit:linuxX64Test \
  :examples:test-harness:linkDebugExecutableLinuxX64 \
  :examples:hello:linkDebugExecutableLinuxX64
python3 -B -m unittest discover -s tessera-test/host/tests -v
python3 -B tessera-test/host/native_e2e.py examples/test-harness/build/bin/linuxX64/debugExecutable/test-harness.kexe examples/hello/build/bin/linuxX64/debugExecutable/hello.kexe
```

It then compiles and runs the C tests of the Windows console layer that need no Windows.

The Windows job starts only if the Linux job passed and runs on `windows-latest`: the console mode probe in a console window of its own (see
[[windows-console-modes|Windows console modes]]), the `mingwX64` tests of the same modules, and
the test-module host suite and native harness, which retains the `tools/conpty_smoke.py` smoke test on the `hello` example.

The independent macOS job starts after the Linux job and runs on the standard GitHub-hosted `macos-15` Apple Silicon runner. It verifies the actual host architecture, runs all seven modules' `macosArm64Test` suites and the existing example tests, links both native fixtures and runs the same real POSIX PTY harness with reviewed golden snapshots. To fit the standard runner, the Gradle invocation disables parallel project builds, uses at most two workers and caps its JVM heap at 3 GiB. All succeeded jobs are required by the manual result check. The Windows host uses real ConPTY smoke; its styled native live-frame comparison still requires renderer proof.

`linuxArm64` and `macosX64` are supported publication targets, not claimed as runtime-tested by this CI. Release builds must still compile all published target artifacts, and no test success is inferred from cross-compilation. Dependency updates are proposed by Renovate
([renovate.json](../renovate.json)).

## Publishing

[.github/workflows/publish-central.yml](../.github/workflows/publish-central.yml) runs when a tag matching
`v*` is pushed, on `macos-latest`, which also cross-compiles the Linux and Windows targets. It first checks that the tag
equals `v` plus `VERSION_NAME` from `gradle.properties` and refuses to publish otherwise, then runs:

```sh
./gradlew --no-daemon publishToMavenCentral
```

This uploads a signed deployment with all modules to the Central Portal, where it waits for a manual
Publish. Signing is not enabled in `gradle.properties`, so local builds work without keys; the workflow
turns it on and takes the credentials and the signing key from repository secrets.
