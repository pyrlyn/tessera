---
title: Command-line interfaces
---

# Command-line interfaces

`tessera-cli` is the independent command-model library, planned at `io.github.pyrlyn:tessera-cli`. It does not depend on the terminal UI stack or a third-party parser. The common API retains the original `cli` package for source compatibility with the moved Pyrlyn Kit implementation.

```kotlin
import cli.*

val tree = command("tool") {
    version = "1.0"
    subcommandRequired = true
    option("config") { global = true }
    subcommand("run") {
        option("http") { optionalValue = "" }
        positional("args") { multiple = true }
    }
}
val result = parse(tree, listOf("run", "--http", "--", "-x"), Settings("tool"))
```

`Parsed.Run` contains owned `Matches` and canonical selected subcommands. `Parsed.Exit` carries text, stdout/stderr routing, exit code and command path. The host application owns action execution and error handling. `Matches.declares(id)` permits dynamic lookup; undeclared access still throws by default. Global options choose the deepest matching command. Repeated options preserve list order when `multiple` is true; explicit `allowRepeated` permits repeated flags and last-wins scalar options. `optionalValue` supplies a bare-option fallback without consuming a known subcommand or a literal `--` separator.

Default validation retains the existing clap-style contract. `helpOnMissingSubcommand` and `implicitHelpCommand` explicitly enable historical group-help routing and additive `help <command>` behavior for a consumer that needs it. The host can use `help`, `manPages` and `completions` to render from the same tree; completion targets include Bash, Elvish, Fish, PowerShell, Zsh and Clink. Actual native terminal and shell behavior remains subject to platform integration tests, not just generated text assertions.

The previous package module must be deleted only after the new artifact is available and all known public, private and unindexed consumers have migrated and passed tests. See [source provenance](../tessera-cli/readme.md).
