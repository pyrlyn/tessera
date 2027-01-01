# Tessera CLI

Independent command-line model, parser, help, shell completions and man pages. It does not depend on Tessera's TUI or any third-party runtime library. Kotlin/Native platform code owns terminal detection and output; no platform or third-party type is in the public API.

The implementation and existing tests were moved from [pyrlyn/packages/pyrlyn-kit/cli at 48049c43](https://github.com/pyrlyn/packages/tree/48049c43c7e1cc2ded05e8fdec4a718076058cf8/pyrlyn-kit/cli), with the owner's authorization. Existing source package `cli` and public parser defaults are preserved. During the consumer migration the old source remains temporarily available; do not depend on both modules in one build. Remove the legacy module only after all consumers are migrated and verified.

See [CLI documentation](../docs/cli.md) for the API and compatibility contract.
