#ifndef TESSERA_WIN_CONSOLE_TERMINAL_H
#define TESSERA_WIN_CONSOLE_TERMINAL_H

/*
 * The Win32 side of WindowsTerminal: one console session per process on top of win_console_modes.
 * Only ints and untyped buffers cross into Kotlin. Text goes out as UTF-16 and comes in as UTF-8, so the
 * console code pages are neither used nor changed.
 */

enum tessera_win_wait_result {
    TESSERA_WIN_WAIT_ERROR = -2,
    TESSERA_WIN_WAIT_STOP = -1,
    TESSERA_WIN_WAIT_TIMEOUT = 0,
    TESSERA_WIN_WAIT_INPUT = 1
};

/*
 * Enters raw VT modes and installs the console control handler. reset holds reset_units UTF-16 units that
 * undo the screen modes; they are written if the process ends without tessera_win_stop(). Returns a
 * tessera_console_result.
 */
int tessera_win_start(const void *reset, int reset_units);

/* Drops unread input, restores the console modes and removes the control handler. */
int tessera_win_stop(void);

/* The visible window packed as (columns << 16) | rows; 80x24 when it cannot be determined. */
int tessera_win_size(void);

/* Writes UTF-16 text. Returns 0 on success, -1 when the console is gone. */
int tessera_win_write(const void *units, int count);

/* Waits for console input or a stop request; a negative timeout waits indefinitely. */
int tessera_win_wait(int timeout_ms);

/*
 * Reads at most one batch of waiting console records without blocking and stores their text as UTF-8.
 * Returns the byte count (0 when the records carried no text), or -2 on error. size must be at least 6.
 */
int tessera_win_read(void *buffer, int size);

/* 1 once Ctrl+Break arrived or the console is closing. */
int tessera_win_stop_requested(void);

#endif
