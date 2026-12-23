#ifndef TESSERA_WIN_CONSOLE_TEXT_H
#define TESSERA_WIN_CONSOLE_TEXT_H

/* Which console key records carry text, and that text as UTF-8. No Win32 types: any C17 compiler can test it. */

#include <stdint.h>

#define TESSERA_VK_MENU 0x12
#define TESSERA_VK_SPACE 0x20
#define TESSERA_VK_2 0x32
#define TESSERA_CTRL_PRESSED 0x000C /* LEFT_CTRL_PRESSED | RIGHT_CTRL_PRESSED */

/* The most bytes one UTF-16 unit can produce: U+FFFD for an unpaired surrogate, then the unit itself. */
#define TESSERA_TEXT_MAX 6

/* The high surrogate still waiting for its other half, or 0. */
struct tessera_console_text {
    uint16_t high;
};

/*
 * With ENABLE_VIRTUAL_TERMINAL_INPUT the console sends text and escape sequences as key-down records, one
 * UTF-16 unit each. Everything else (key-up, bare modifiers, dead keys) carries nothing, with two exceptions:
 * a character typed as Alt+numpad digits comes with the key-up of Alt, and Ctrl+Space is the character 0.
 */
static inline int tessera_key_has_text(int down, uint16_t virtual_key, uint32_t control_state, uint16_t unit)
{
    if (!down) return virtual_key == TESSERA_VK_MENU && unit != 0;
    if (unit != 0 || virtual_key == 0) return 1;
    return (control_state & TESSERA_CTRL_PRESSED) &&
           (virtual_key == TESSERA_VK_SPACE || virtual_key == TESSERA_VK_2);
}

static inline int tessera_utf8_put(uint32_t code, unsigned char *out)
{
    if (code < 0x80) {
        out[0] = (unsigned char)code;
        return 1;
    }
    if (code < 0x800) {
        out[0] = (unsigned char)(0xC0 | (code >> 6));
        out[1] = (unsigned char)(0x80 | (code & 0x3F));
        return 2;
    }
    if (code < 0x10000) {
        out[0] = (unsigned char)(0xE0 | (code >> 12));
        out[1] = (unsigned char)(0x80 | ((code >> 6) & 0x3F));
        out[2] = (unsigned char)(0x80 | (code & 0x3F));
        return 3;
    }
    out[0] = (unsigned char)(0xF0 | (code >> 18));
    out[1] = (unsigned char)(0x80 | ((code >> 12) & 0x3F));
    out[2] = (unsigned char)(0x80 | ((code >> 6) & 0x3F));
    out[3] = (unsigned char)(0x80 | (code & 0x3F));
    return 4;
}

/* Adds one UTF-16 unit; writes up to TESSERA_TEXT_MAX bytes to out and returns how many. */
static inline int tessera_text_feed(struct tessera_console_text *text, uint16_t unit, unsigned char *out)
{
    const int is_high = unit >= 0xD800 && unit <= 0xDBFF;
    const int is_low = unit >= 0xDC00 && unit <= 0xDFFF;
    int length = 0;
    if (text->high) {
        const uint32_t high = text->high;
        text->high = 0;
        if (is_low) return tessera_utf8_put(0x10000 + ((high - 0xD800) << 10) + (unit - 0xDC00u), out);
        length = tessera_utf8_put(0xFFFD, out);
    }
    if (is_high) {
        text->high = unit;
        return length;
    }
    return length + tessera_utf8_put(is_low ? 0xFFFD : unit, out + length);
}

#endif
