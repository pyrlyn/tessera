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

Native binaries can be built and run on macOS and Linux. `kotlin.native.ignoreDisabledTargets=true` in
[gradle.properties](../gradle.properties) lets a Linux host skip the macOS targets instead of failing.

## Build layout

- [settings.gradle.kts](../settings.gradle.kts) includes the five library modules and every directory
  under `examples/` that has a `build.gradle.kts`.
- [build-logic](../build-logic) holds two convention plugins. `tessera.library` sets up the four native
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
other machines. Run the binary directly in a terminal: an app needs stdin and stdout to be a TTY.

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
python3 tools/pty_smoke.py     # runs hello in a pseudo-terminal, see Testing

./gradlew linkDebugExecutableMacosArm64
tools/snapshots.sh             # regenerates docs/images
```

They are described in [[testing#End-to-end check of the terminal backend|Testing]] and
[[testing#Exporting a Buffer|Testing]].

The repository has no separate lint or format task; `kotlin.code.style=official` is set in
`gradle.properties` and the library modules compile in explicit API mode.

## CI

[.github/workflows/ci.yml](../.github/workflows/ci.yml) runs on pull requests to `main` and on pushes to
`main`, on `ubuntu-latest` with Temurin JDK 21. One Gradle invocation compiles the common metadata of the
five library modules and runs the `linuxX64` tests:

```sh
./gradlew --no-daemon \
  :tessera-core:compileCommonMainKotlinMetadata \
  :tessera-terminal:compileCommonMainKotlinMetadata \
  :tessera-ui:compileCommonMainKotlinMetadata \
  :tessera-widgets:compileCommonMainKotlinMetadata \
  :tessera-snapshot:compileCommonMainKotlinMetadata \
  :tessera-core:linuxX64Test \
  :tessera-terminal:linuxX64Test \
  :tessera-ui:linuxX64Test \
  :tessera-widgets:linuxX64Test \
  :tessera-snapshot:linuxX64Test \
  :examples:hello:linuxX64Test \
  :examples:uikit:linuxX64Test
```

The macOS targets are not built in CI. Dependency updates are proposed by Renovate
([renovate.json](../renovate.json)).

## Publishing

[.github/workflows/publish-central.yml](../.github/workflows/publish-central.yml) runs when a tag matching
`v*` is pushed, on `macos-latest`, which also cross-compiles the Linux targets. It first checks that the tag
equals `v` plus `VERSION_NAME` from `gradle.properties` and refuses to publish otherwise, then runs:

```sh
./gradlew --no-daemon publishToMavenCentral
```

This uploads a signed deployment with all modules to the Central Portal, where it waits for a manual
Publish. Signing is not enabled in `gradle.properties`, so local builds work without keys; the workflow
turns it on and takes the credentials and the signing key from repository secrets.
