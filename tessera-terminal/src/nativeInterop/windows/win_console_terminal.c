#include <windows.h>
#include <stdlib.h>
#include <string.h>
#include "win_console_modes.h"
#include "win_console_terminal.h"
#include "win_console_text.h"

/* A second Ctrl+Break this long after an unhandled first one restores the console and ends the process. */
#define TESSERA_EMERGENCY_MS 1000
/* Windows ends the process about 5 s after the console starts closing; the app gets most of that to finish. */
#define TESSERA_CLOSE_GRACE_MS 4500
#define TESSERA_RESET_UNITS 256
#define TESSERA_RECORDS 128
/* WriteConsoleW is limited by the console's shared buffer on older systems. */
#define TESSERA_WRITE_UNITS 8192

static HANDLE win_input = INVALID_HANDLE_VALUE;
static HANDLE win_output = INVALID_HANDLE_VALUE;
static HANDLE win_stop_event;
/* 1 while the console is in raw VT modes: whoever clears it owns the restoration. */
static volatile LONG win_active;
/* When the first unhandled stop request arrived (tick count + 1), 0 when none is pending. */
static volatile LONGLONG win_stop_since;
static WCHAR win_reset[TESSERA_RESET_UNITS];
static int win_reset_units;
static int win_exit_registered;
static int win_handler_registered;

static INPUT_RECORD win_records[TESSERA_RECORDS];
static DWORD win_record_count;
static DWORD win_record_next;
/* How often the key of the next record has been stored already (wRepeatCount). */
static WORD win_repeats_done;
static struct tessera_console_text win_text;

static int win_write_units(const WCHAR *units, int count)
{
    while (count > 0) {
        DWORD chunk = count > TESSERA_WRITE_UNITS ? TESSERA_WRITE_UNITS : (DWORD)count;
        DWORD written = 0;
        /* A surrogate pair split over two writes would be drawn as two replacement characters. */
        if (chunk < (DWORD)count && IS_HIGH_SURROGATE(units[chunk - 1])) --chunk;
        if (!WriteConsoleW(win_output, units, chunk, &written, NULL) || written == 0) return -1;
        units += written;
        count -= (int)written;
    }
    return 0;
}

/* Puts the console back when nobody called tessera_win_stop(). */
static void win_emergency_restore(int cancel)
{
    if (!InterlockedExchange(&win_active, 0)) return;
    /* CAN aborts an escape sequence the interrupted program may have been in the middle of writing. */
    if (cancel) (void)win_write_units(L"\x18", 1);
    (void)win_write_units(win_reset, win_reset_units);
    (void)FlushConsoleInputBuffer(win_input);
    (void)tessera_win_console_restore();
}

static void win_restore_at_exit(void)
{
    win_emergency_restore(0);
}

/* Runs on a thread of its own that Windows starts for each control event. */
static BOOL WINAPI win_control_handler(DWORD type)
{
    if (!win_active) return FALSE;
    if (type == CTRL_CLOSE_EVENT || type == CTRL_LOGOFF_EVENT || type == CTRL_SHUTDOWN_EVENT) {
        (void)InterlockedCompareExchange64(&win_stop_since, (LONGLONG)GetTickCount64() + 1, 0);
        SetEvent(win_stop_event);
        /* Windows ends the process as soon as this returns. A normal exit meanwhile ends this thread too. */
        Sleep(TESSERA_CLOSE_GRACE_MS);
        win_emergency_restore(1);
        return FALSE;
    }
    const LONGLONG now = (LONGLONG)GetTickCount64() + 1;
    const LONGLONG since = InterlockedCompareExchange64(&win_stop_since, now, 0);
    SetEvent(win_stop_event);
    if (since == 0 || now - since < TESSERA_EMERGENCY_MS) return TRUE;
    /* The app does not react: let the default handler end the process, but leave a working console. */
    win_emergency_restore(1);
    return FALSE;
}

int tessera_win_start(const void *reset, int reset_units)
{
    if (reset_units < 0 || reset_units > TESSERA_RESET_UNITS) return TESSERA_CONSOLE_ENTER_FAILED;
    if (win_active) return TESSERA_CONSOLE_BUSY;
    if (!win_stop_event) win_stop_event = CreateEventW(NULL, TRUE, FALSE, NULL);
    if (!win_stop_event) return TESSERA_CONSOLE_ENTER_FAILED;

    const int entered = tessera_win_console_enter();
    if (entered != TESSERA_CONSOLE_OK) return entered;
    /* Exit hooks run in reverse order: this one, registered after the mode guard's, still has VT output. */
    if (!win_exit_registered) {
        if (atexit(win_restore_at_exit) != 0) {
            return tessera_win_console_restore() == TESSERA_CONSOLE_OK
                ? TESSERA_CONSOLE_ENTER_FAILED : TESSERA_CONSOLE_RESTORE_FAILED;
        }
        win_exit_registered = 1;
    }
    win_input = GetStdHandle(STD_INPUT_HANDLE);
    win_output = GetStdHandle(STD_OUTPUT_HANDLE);
    memcpy(win_reset, reset, (size_t)reset_units * sizeof(WCHAR));
    win_reset_units = reset_units;
    win_record_count = win_record_next = 0;
    win_repeats_done = 0;
    win_text.high = 0;
    win_stop_since = 0;
    ResetEvent(win_stop_event);
    /* Never removed, because SetConsoleCtrlHandler() waits for a running handler: removing it while the console
       closes would hold the app until Windows kills it. Without win_active the handler does nothing. */
    if (!win_handler_registered) {
        if (!SetConsoleCtrlHandler(win_control_handler, TRUE)) {
            return tessera_win_console_restore() == TESSERA_CONSOLE_OK
                ? TESSERA_CONSOLE_ENTER_FAILED : TESSERA_CONSOLE_RESTORE_FAILED;
        }
        win_handler_registered = 1;
    }
    InterlockedExchange(&win_active, 1);
    return TESSERA_CONSOLE_OK;
}

int tessera_win_stop(void)
{
    if (!InterlockedExchange(&win_active, 0)) return TESSERA_CONSOLE_OK;
    /* Mouse reports sent before tracking was turned off must not reach the shell. */
    (void)FlushConsoleInputBuffer(win_input);
    return tessera_win_console_restore();
}

int tessera_win_size(void)
{
    CONSOLE_SCREEN_BUFFER_INFO info;
    if (GetConsoleScreenBufferInfo(GetStdHandle(STD_OUTPUT_HANDLE), &info)) {
        const int columns = info.srWindow.Right - info.srWindow.Left + 1;
        const int rows = info.srWindow.Bottom - info.srWindow.Top + 1;
        if (columns > 0 && rows > 0) return (columns << 16) | rows;
    }
    return (80 << 16) | 24;
}

int tessera_win_write(const void *units, int count)
{
    return win_write_units(units, count);
}

int tessera_win_wait(int timeout_ms)
{
    if (win_record_next < win_record_count) return TESSERA_WIN_WAIT_INPUT;
    const HANDLE handles[2] = { win_stop_event, win_input };
    switch (WaitForMultipleObjects(2, handles, FALSE, timeout_ms < 0 ? INFINITE : (DWORD)timeout_ms)) {
        case WAIT_OBJECT_0: return TESSERA_WIN_WAIT_STOP;
        case WAIT_OBJECT_0 + 1: return TESSERA_WIN_WAIT_INPUT;
        case WAIT_TIMEOUT: return TESSERA_WIN_WAIT_TIMEOUT;
        default: return TESSERA_WIN_WAIT_ERROR;
    }
}

int tessera_win_read(void *buffer, int size)
{
    unsigned char *out = buffer;
    int length = 0;
    if (win_record_next == win_record_count) {
        DWORD waiting = 0;
        win_record_next = win_record_count = 0;
        win_repeats_done = 0;
        /* ReadConsoleInputW blocks on an empty queue, so ask first. */
        if (!GetNumberOfConsoleInputEvents(win_input, &waiting)) return TESSERA_WIN_WAIT_ERROR;
        if (waiting == 0) return 0;
        if (!ReadConsoleInputW(win_input, win_records, TESSERA_RECORDS, &win_record_count)) {
            win_record_count = 0;
            return TESSERA_WIN_WAIT_ERROR;
        }
    }
    for (; win_record_next < win_record_count; ++win_record_next, win_repeats_done = 0) {
        const INPUT_RECORD *record = &win_records[win_record_next];
        if (record->EventType != KEY_EVENT) continue; /* a resize only has to wake the caller up */
        const KEY_EVENT_RECORD *key = &record->Event.KeyEvent;
        const WORD unit = (WORD)key->uChar.UnicodeChar;
        if (!tessera_key_has_text(key->bKeyDown, key->wVirtualKeyCode, key->dwControlKeyState, unit)) continue;
        const WORD repeats = key->wRepeatCount ? key->wRepeatCount : 1;
        for (; win_repeats_done < repeats; ++win_repeats_done) {
            if (size - length < TESSERA_TEXT_MAX) return length;
            length += tessera_text_feed(&win_text, unit, out + length);
        }
    }
    return length;
}

int tessera_win_stop_requested(void)
{
    return win_stop_since != 0;
}
