#include <windows.h>
#include <stdlib.h>
#include "win_console_mode_guard.h"

static SRWLOCK console_guard_lock = SRWLOCK_INIT;
static struct tessera_mode_guard console_guard;
static int exit_registered;

static int capture_mode(void *context, enum tessera_console_endpoint endpoint, uintptr_t value, uint32_t *mode)
{
    (void)context;
    HANDLE handle = (HANDLE)value;
    DWORD original;
    if (handle == NULL || handle == INVALID_HANDLE_VALUE) return 0;

    // GetConsoleMode accepts either kind of console handle; verify its role too.
    if (endpoint == TESSERA_CONSOLE_INPUT) {
        DWORD events;
        if (!GetNumberOfConsoleInputEvents(handle, &events)) return 0;
    } else {
        CONSOLE_SCREEN_BUFFER_INFO buffer;
        if (!GetConsoleScreenBufferInfo(handle, &buffer)) return 0;
    }
    if (!GetConsoleMode(handle, &original)) return 0;
    *mode = original;
    return 1;
}

static int set_mode(void *context, uintptr_t value, uint32_t mode)
{
    (void)context;
    return SetConsoleMode((HANDLE)value, (DWORD)mode) != 0;
}

static const struct tessera_mode_ops win_ops = { NULL, capture_mode, set_mode };
/* Older MinGW headers lack this one. A line feed only moves down, and the last column does not scroll. */
#ifndef DISABLE_NEWLINE_AUTO_RETURN
#define DISABLE_NEWLINE_AUTO_RETURN 0x0008
#endif
static const struct tessera_mode_policy vt_policy = {
    .set_bits = { ENABLE_VIRTUAL_TERMINAL_INPUT | ENABLE_WINDOW_INPUT,
                  ENABLE_PROCESSED_OUTPUT | ENABLE_VIRTUAL_TERMINAL_PROCESSING | DISABLE_NEWLINE_AUTO_RETURN },
    .clear_bits = { ENABLE_PROCESSED_INPUT | ENABLE_LINE_INPUT | ENABLE_ECHO_INPUT, 0 }
};

static void restore_at_exit(void)
{
    (void)tessera_win_console_restore();
}

int tessera_win_console_enter(void)
{
    int result;
    AcquireSRWLockExclusive(&console_guard_lock);
    if (!exit_registered && atexit(restore_at_exit) != 0) {
        result = TESSERA_CONSOLE_ENTER_FAILED;
    } else {
        exit_registered = 1;
        result = tessera_mode_enter(&console_guard, &win_ops, &vt_policy,
                                    (uintptr_t)GetStdHandle(STD_INPUT_HANDLE),
                                    (uintptr_t)GetStdHandle(STD_OUTPUT_HANDLE));
    }
    ReleaseSRWLockExclusive(&console_guard_lock);
    return result;
}

int tessera_win_console_restore(void)
{
    AcquireSRWLockExclusive(&console_guard_lock);
    const int result = tessera_mode_restore(&console_guard, &win_ops);
    ReleaseSRWLockExclusive(&console_guard_lock);
    return result;
}
