#ifndef TESSERA_WIN_CONSOLE_MODES_H
#define TESSERA_WIN_CONSOLE_MODES_H

enum tessera_console_result {
    TESSERA_CONSOLE_OK,
    TESSERA_CONSOLE_UNAVAILABLE,
    TESSERA_CONSOLE_BUSY,
    TESSERA_CONSOLE_ENTER_FAILED,
    TESSERA_CONSOLE_RESTORE_FAILED
};

#ifdef _WIN32
/* Single active console session per process. Standard handles are borrowed:
 * keep them open and keep their console modes exclusive while this session
 * is active. Both actual console endpoints must be available; redirected
 * stdin/stdout are not eligible.
 *
 * A failed enter rolls back attempted changes. On RESTORE_FAILED explicitly
 * retry restore. Normal CRT exit also retries pending restoration. Like any
 * user-space restoration hook, it is not a guarantee after forced termination.
 */
int tessera_win_console_enter(void);
int tessera_win_console_restore(void);
#endif

#endif
