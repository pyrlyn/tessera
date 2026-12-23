#include <windows.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <wchar.h>
#include "win_console_modes.h"

static int redirected_endpoint(DWORD endpoint, int replace_input)
{
    HANDLE read_pipe, write_pipe;
    if (!CreatePipe(&read_pipe, &write_pipe, NULL, 0)) return 0;
    HANDLE original = GetStdHandle(endpoint);
    int ok = SetStdHandle(endpoint, replace_input ? read_pipe : write_pipe) &&
             tessera_win_console_enter() == TESSERA_CONSOLE_UNAVAILABLE;
    if (tessera_win_console_restore() != TESSERA_CONSOLE_OK) ok = 0;
    if (!SetStdHandle(endpoint, original)) ok = 0;
    CloseHandle(read_pipe);
    CloseHandle(write_pipe);
    return ok;
}

static int child_restores_on_normal_exit(HANDLE input, HANDLE output, DWORD before_in, DWORD before_out)
{
    wchar_t command[32768] = { L'"' };
    const wchar_t suffix[] = L"\" --exit-child";
    const DWORD available = (DWORD)(sizeof command / sizeof *command - sizeof suffix / sizeof *suffix - 1);
    DWORD name_len = GetModuleFileNameW(NULL, command + 1, available);
    if (!name_len || name_len >= available) return 0;
    memcpy(command + name_len + 1, suffix, sizeof suffix);
    STARTUPINFOW start = { .cb = sizeof start };
    PROCESS_INFORMATION child = {0};
    if (!CreateProcessW(NULL, command, NULL, NULL, FALSE, 0, NULL, NULL, &start, &child)) return 0;
    const DWORD status = WaitForSingleObject(child.hProcess, 10000);
    if (status != WAIT_OBJECT_0) {
        // This test owns the synthetic child. Stop a hung probe before recovering this test console.
        (void)TerminateProcess(child.hProcess, 99);
        (void)WaitForSingleObject(child.hProcess, 1000);
    }
    DWORD code, after_in, after_out;
    const int ok = status == WAIT_OBJECT_0 && GetExitCodeProcess(child.hProcess, &code) && code == 0 &&
                   GetConsoleMode(input, &after_in) && GetConsoleMode(output, &after_out) &&
                   after_in == before_in && after_out == before_out;
    CloseHandle(child.hThread);
    CloseHandle(child.hProcess);
    if (!ok) {
        (void)SetConsoleMode(input, before_in);
        (void)SetConsoleMode(output, before_out);
    }
    return ok;
}

int main(int argc, char **argv)
{
    if (argc == 2 && strcmp(argv[1], "--exit-child") == 0) {
        // Return normally on purpose: the parent's check covers our CRT hook, not explicit restore.
        return tessera_win_console_enter() == TESSERA_CONSOLE_OK ? 0 : 8;
    }
    if (!redirected_endpoint(STD_INPUT_HANDLE, 1) || !redirected_endpoint(STD_OUTPUT_HANDLE, 0)) {
        fputs("redirected console endpoint was not rejected\n", stderr);
        return 1;
    }
    if (argc == 2 && strcmp(argv[1], "--redirected-only") == 0) {
        puts("redirected stdin and stdout rejected");
        return 0;
    }
    if (argc != 1) return 2;

    HANDLE input = GetStdHandle(STD_INPUT_HANDLE), output = GetStdHandle(STD_OUTPUT_HANDLE);
    DWORD before_in, before_out, active_in, active_out, after_in, after_out;
    if (!GetConsoleMode(input, &before_in) || !GetConsoleMode(output, &before_out)) {
        fputs("native interactive console required; no runtime proof\n", stderr);
        return 3;
    }
    if (tessera_win_console_enter() != TESSERA_CONSOLE_OK) return 4;
    int active = GetConsoleMode(input, &active_in) && GetConsoleMode(output, &active_out) &&
                 (active_in & ENABLE_VIRTUAL_TERMINAL_INPUT) &&
                 !(active_in & (ENABLE_LINE_INPUT | ENABLE_ECHO_INPUT | ENABLE_PROCESSED_INPUT)) &&
                 (active_out & ENABLE_PROCESSED_OUTPUT) && (active_out & ENABLE_VIRTUAL_TERMINAL_PROCESSING);
    if (tessera_win_console_restore() != TESSERA_CONSOLE_OK || !active) return 5;
    if (before_in == active_in && before_out == active_out) {
        fputs("raw VT modes were already active; interactive case would be vacuous\n", stderr);
        return 8;
    }
    if (!GetConsoleMode(input, &after_in) || !GetConsoleMode(output, &after_out) ||
        before_in != after_in || before_out != after_out) return 6;
    if (tessera_win_console_restore() != TESSERA_CONSOLE_OK) return 7;
    if (!child_restores_on_normal_exit(input, output, before_in, before_out)) return 9;
    puts("redirected handles rejected; exact explicit and process-exit restoration verified");
    return 0;
}
