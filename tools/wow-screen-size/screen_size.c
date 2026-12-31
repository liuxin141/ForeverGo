/*
 * wow-screen-size.exe <width> <height> [seconds]
 *
 * Gives the running game another screen size, for a phone that is folded, unfolded or turned upright while playing. It runs on the
 * game's own Wine desktop and uses normal Windows calls only: it asks Wine for the new display mode and sizes the game's window to it.
 * The game itself is not touched. Exit code 0: both were accepted.
 *
 * With [seconds] it starts before the game and waits that long for its window. The client reads the monitor when it makes the
 * window and looks at the window again about two seconds later: a change in between is taken along with the start.
 *
 * What it did goes to <width>x<height>.txt beside it, which GameScreen logs: Wine's explorer passes on neither output nor exit code.
 * The last line is "exit <code>".
 */
#include <windows.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define GAME_WINDOW "waApplication Window"
#define DESKTOPS "Software\\Wine\\Explorer\\Desktops"
#define MACHINE "\\Registry\\Machine\\"
#define TRIES 5
#define SETTLE_MS 600

static FILE *report;

#define SAY(...) do { if (report) { fprintf(report, __VA_ARGS__); fputc('\n', report); fflush(report); } } while (0)

static int leave(int code) {
    SAY("exit %d", code);
    return code;
}

static void open_report(int width, int height) {
    char path[MAX_PATH + 32];
    DWORD length = GetModuleFileNameA(NULL, path, MAX_PATH);
    char *name = length && length < MAX_PATH ? strrchr(path, '\\') : NULL;
    if (!name) return;
    snprintf(name + 1, 32, "%dx%d.txt", width, height);
    report = fopen(path, "w");
}

static LONG ask(DWORD width, DWORD height) {
    DEVMODEA mode = {.dmSize = sizeof mode, .dmFields = DM_PELSWIDTH | DM_PELSHEIGHT, .dmPelsWidth = width, .dmPelsHeight = height};
    return ChangeDisplaySettingsExA(NULL, &mode, NULL, 0, NULL);
}

/*
 * Wine never lists an upright size: get_virtual_modes (win32u/sysparams.c, Wine 10 to Proton 11) swaps the asked width and height back,
 * so asking for one is DISP_CHANGE_BADMODE; and coming from one, the list is not read again. Going back to the stored mode, ChangeDisplaySettings without a mode, is not held against
 * the list. So the size is stored for that one call, in the display's own settings key, and the old one put back after it.
 */
static LONG ask_stored(DWORD width, DWORD height) {
    /* Wine stores a DEVMODEW from dmFields on; how much of its end differs between versions. */
    enum { FIRST = offsetof(DEVMODEW, dmFields), NEEDED = offsetof(DEVMODEW, dmDisplayFrequency) + sizeof(DWORD) - FIRST };
    /* The first display, the game's desktop. Its DeviceKey can't be used: Wine counts the keys and the displays in another order. */
    char path[MAX_PATH] = "";
    DWORD type, length = sizeof path;
    LONG error = RegGetValueA(HKEY_LOCAL_MACHINE, "Hardware\\DeviceMap\\Video", "\\Device\\Video0", RRF_RT_REG_SZ, NULL, path, &length);
    HKEY key;
    if (!error) error = _strnicmp(path, MACHINE, strlen(MACHINE)) ? ERROR_BAD_PATHNAME : 0;
    if (!error) error = RegOpenKeyExA(HKEY_CURRENT_CONFIG, path + strlen(MACHINE), 0, KEY_QUERY_VALUE | KEY_SET_VALUE, &key);
    if (error) {
        SAY("stored mode: open \"%s\", error %ld", path, error);
        return DISP_CHANGE_FAILED;
    }

    DEVMODEW old = {0};
    DWORD size = sizeof old - FIRST;
    LONG result = DISP_CHANGE_FAILED;
    error = RegQueryValueExA(key, "Registry", NULL, &type, (BYTE *)&old + FIRST, &size);
    if (error || type != REG_BINARY || size < NEEDED) SAY("stored mode: read, error %ld, %lu bytes", error, size);
    else {
        DEVMODEW mode = old;
        mode.dmFields |= DM_PELSWIDTH | DM_PELSHEIGHT;
        mode.dmPelsWidth = width;
        mode.dmPelsHeight = height;
        error = RegSetValueExA(key, "Registry", 0, REG_BINARY, (BYTE *)&mode + FIRST, size);
        if (error) SAY("stored mode: write, error %ld", error);
        else {
            result = ChangeDisplaySettingsExA(NULL, NULL, NULL, 0, NULL);
            RegSetValueExA(key, "Registry", 0, REG_BINARY, (BYTE *)&old + FIRST, size);
        }
    }
    RegCloseKey(key);

    return result;
}

/* The game's window, once it fills the desktop (or has been there for five seconds): by then the client has read the monitor. */
static int wait_for_game(int seconds) {
    int there = 0;
    for (int left = seconds * 20; left > 0; left--, Sleep(50)) {
        RECT r;
        HWND game = FindWindowA(GAME_WINDOW, NULL);
        if (!game) continue;
        if (++there > 100) return 1;
        if (IsWindowVisible(game) && GetWindowRect(game, &r) && r.right - r.left >= GetSystemMetrics(SM_CXSCREEN) &&
            r.bottom - r.top >= GetSystemMetrics(SM_CYSCREEN)) {
            Sleep(SETTLE_MS);
            return 1;
        }
    }
    return 0;
}

static void say_modes(void) {
    if (!report) return;
    DEVMODEA mode = {.dmSize = sizeof mode};
    DWORD width = 0, height = 0;
    fprintf(report, "Wine offers");
    for (DWORD i = 0; EnumDisplaySettingsA(NULL, i, &mode); i++) {
        if (mode.dmBitsPerPel != 32 || (mode.dmPelsWidth == width && mode.dmPelsHeight == height)) continue;
        width = mode.dmPelsWidth;
        height = mode.dmPelsHeight;
        fprintf(report, " %lux%lu", width, height);
    }
    SAY("%s", "");
}

static void say_window(const char *when, HWND game) {
    RECT r = {0};
    if (!GetWindowRect(game, &r)) SAY("window %s: error %lu", when, GetLastError());
    else SAY("window %s: %ldx%ld at %ld,%ld", when, r.right - r.left, r.bottom - r.top, r.left, r.top);
}

/* The mode Wine has now. A change can be answered with success and not be there. */
static int is_now(DWORD width, DWORD height, const char *when) {
    DEVMODEA now = {.dmSize = sizeof now};
    if (!EnumDisplaySettingsA(NULL, ENUM_CURRENT_SETTINGS, &now)) {
        SAY("mode %s: error %lu", when, GetLastError());
        return 0;
    }
    SAY("mode %s: %lux%lu, monitor %dx%d", when, now.dmPelsWidth, now.dmPelsHeight, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN));
    return now.dmPelsWidth == width && now.dmPelsHeight == height;
}

int main(int argc, char **argv) {
    int width = argc > 2 ? atoi(argv[1]) : 0, height = argc > 2 ? atoi(argv[2]) : 0;
    if (width < 320 || height < 240 || width > 16384 || height > 16384) return 2;
    open_report(width, height);
    if (argc > 3 && !wait_for_game(atoi(argv[3]))) return leave(7);

    is_now(width, height, "before");
    /* Wine offers this size as a mode of its virtual desktop besides the standard ones. */
    char size[32];
    int length = snprintf(size, sizeof size, "%dx%d", width, height) + 1;
    LONG error = RegSetKeyValueA(HKEY_CURRENT_USER, DESKTOPS, "Default", REG_SZ, size, length);
    if (error) {
        SAY("desktop size in the registry: error %ld", error);
        return leave(3);
    }

    LONG result = DISP_CHANGE_BADMODE;
    for (int i = 0; i < TRIES && result != DISP_CHANGE_SUCCESSFUL; i++) {
        if (i) Sleep(150);
        /* Asking for the size it already has makes Wine read the list of modes again. */
        DEVMODEA now = {.dmSize = sizeof now};
        if (EnumDisplaySettingsA(NULL, ENUM_CURRENT_SETTINGS, &now)) ask(now.dmPelsWidth, now.dmPelsHeight);
        result = ask(width, height);
        SAY("ask for %dx%d: %ld", width, height, result);
        if (result == DISP_CHANGE_SUCCESSFUL) break;

        result = ask_stored(width, height);
        SAY("by the stored mode: %ld", result);
    }
    int there = is_now(width, height, "after");
    if (result != DISP_CHANGE_SUCCESSFUL || !there) {
        say_modes();
        return leave(4);
    }

    Sleep(300);
    HWND game = FindWindowA(GAME_WINDOW, NULL);
    if (!game) {
        SAY("no game window, error %lu", GetLastError());
        return leave(5);
    }
    say_window("before", game);
    if (!SetWindowPos(game, NULL, 0, 0, width, height, SWP_NOZORDER | SWP_NOACTIVATE | SWP_ASYNCWINDOWPOS)) {
        SAY("size the window: error %lu", GetLastError());
        return leave(6);
    }
    /* The game sizes it when it gets to it. */
    Sleep(500);
    say_window("after", game);

    return leave(0);
}
