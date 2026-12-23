---
title: Windows console modes
tags:
  - tessera
  - reference
---

# Windows console modes

The [[architecture#The Windows backend|Windows backend]] puts the console in raw virtual-terminal mode while an
app runs. This note covers the lowest layer of it, `win_console_modes` in
[nativeInterop/windows](../tessera-terminal/src/nativeInterop/windows): saving the modes, setting them and
putting them back.

It checks both console endpoints before it changes anything and refuses redirected handles, so a pipe is never
taken for a terminal. These bits change; all others keep their value:

| Endpoint | Set | Cleared |
|----------|-----|---------|
| Input | `ENABLE_VIRTUAL_TERMINAL_INPUT`, `ENABLE_WINDOW_INPUT` | `ENABLE_PROCESSED_INPUT`, `ENABLE_LINE_INPUT`, `ENABLE_ECHO_INPUT` |
| Output | `ENABLE_PROCESSED_OUTPUT`, `ENABLE_VIRTUAL_TERMINAL_PROCESSING`, `DISABLE_NEWLINE_AUTO_RETURN` | |

The exact original modes are restored in reverse order, output before input. When that fails, the guard stays
busy until its caller tries again, and an exit hook tries once more. The exit hook does not run when the
process is terminated from outside. While an app runs, the standard handles have to stay open and no other
program should change the modes of the same console.

## Tests

The logic of the guard and the conversion of key records to text need no Windows. From the repository root,
with any C17 compiler:

```sh
src=tessera-terminal/src
for test in win_console_mode_guard_test win_console_text_test; do
  cc -std=c17 -Wall -Wextra -Werror -pedantic -I"$src/nativeInterop/windows" \
    "$src/nativeTest/c/$test.c" -o "$test" && "./$test"
done
```

The probe checks the real modes and needs Windows. Build it with MinGW, or cross-compile it, for example with
Zig:

```sh
zig cc -target x86_64-windows-gnu -std=c17 -Wall -Wextra -Werror -pedantic \
  -I"$src/nativeInterop/windows" "$src/nativeInterop/windows/win_console_modes.c" \
  "$src/nativeTest/c/win_console_modes_probe.c" -o win-console-modes-probe.exe
```

Run `win-console-modes-probe.exe` from an interactive console with its usual modes; exit code 0 means that all
checks passed. It rejects pipes in place of either handle, checks the active mode bits, compares both saved
modes after an explicit restore, and then does so again after a child process that exits without restoring. It
fails when there is no console or when the console is in raw mode already. `--redirected-only` runs just the
first check, which needs no console.

CI runs the C tests on Linux and the probe in a console window on Windows. The layers above are covered by
`WindowsTerminalTest` and `tools/conpty_smoke.py`, see [[testing#End-to-end check of the terminal backend|Testing]].
