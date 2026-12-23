---
title: Windows console mode proof
tags:
  - tessera
  - research
---

# Windows console mode proof

This is an isolated prerequisite for a Windows terminal, not a Kotlin/Native target or
an interactive Windows backend. macOS and Linux source sets and tests are unchanged.
The low-level layer validates both console endpoints before enabling VT input and output,
keeps unmodified bits, and restores the exact original modes in reverse order. It refuses
redirected handles rather than silently treating pipes as a terminal. On restore failure
the guard remains busy until its caller retries; the CRT exit hook is best effort and does
not run on forced termination. The terminal integration must keep the borrowed handles open
and own their modes while active; the guard cannot arbitrate mode changes in other processes.

From the checkout root, run the injected tests on any C17 compiler:

```sh
src=tessera-terminal/src
cc -std=c17 -Wall -Wextra -Werror -pedantic -I"$src/nativeInterop/windows" \
  "$src/nativeTest/c/win_console_mode_guard_test.c" -o win-mode-test
./win-mode-test
```

Cross-link the native acceptance probe, for example with Zig + MinGW:

```sh
zig cc -target x86_64-windows-gnu -std=c17 -Wall -Wextra -Werror -pedantic \
  -I"$src/nativeInterop/windows" "$src/nativeInterop/windows/win_console_modes.c" \
  "$src/nativeTest/c/win_console_modes_probe.c" -o win-console-modes-probe.exe
```

On Windows, from an **isolated interactive test console** with its usual cooked modes,
run `win-console-modes-probe.exe` and check its exit code is zero. The probe rejects
pipe replacements for both handles, checks the active Win32 mode bits, compares both saved
modes after explicit restoration, then waits for a synthetic child to exit normally in the
same console and compares the mode bits again. It fails rather than passing if the console is
unavailable or the original modes already match the requested raw VT modes. There is also a
`--redirected-only` check suitable for a noninteractive Windows runner; that does not prove
the interactive or exit cases. PE cross-compilation alone is not a runtime test.

A later change must connect this layer to Kotlin/Native and test actual keyboard input,
resize, terminal repaint and exit in a real Windows terminal. It must not quietly ship
without those checks.
