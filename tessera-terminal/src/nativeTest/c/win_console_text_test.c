#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "win_console_text.h"

static void expect(const uint16_t *units, int count, const char *bytes, int length)
{
    struct tessera_console_text text = {0};
    unsigned char out[64];
    int n = 0;
    for (int i = 0; i < count; ++i) n += tessera_text_feed(&text, units[i], out + n);
    assert(n == length && memcmp(out, bytes, (size_t)length) == 0);
    assert(!text.high);
}

static void encodes_every_utf8_length(void)
{
    expect((uint16_t[]){ 'a', 0x1B, 0x7F }, 3, "a\x1b\x7f", 3);
    expect((uint16_t[]){ 0x0436 }, 1, "\xD0\xB6", 2);
    expect((uint16_t[]){ 0x2500 }, 1, "\xE2\x94\x80", 3);
    expect((uint16_t[]){ 0xD83D, 0xDE00 }, 2, "\xF0\x9F\x98\x80", 4);
    expect((uint16_t[]){ 0 }, 1, "\0", 1);
}

static void replaces_unpaired_surrogates(void)
{
    expect((uint16_t[]){ 0xDE00, 'a' }, 2, "\xEF\xBF\xBD" "a", 4);
    expect((uint16_t[]){ 0xD83D, 'a' }, 2, "\xEF\xBF\xBD" "a", 4);
    expect((uint16_t[]){ 0xD83D, 0xD83D, 0xDE00 }, 3, "\xEF\xBF\xBD\xF0\x9F\x98\x80", 7);
}

static void only_records_with_text_count(void)
{
    assert(tessera_key_has_text(1, 'A', 0, 'a'));
    assert(!tessera_key_has_text(0, 'A', 0, 'a'));             /* key-up */
    assert(!tessera_key_has_text(1, 0x10, 0x0010, 0));         /* Shift alone */
    assert(!tessera_key_has_text(1, 0xDE, 0, 0));              /* a dead key */
    assert(tessera_key_has_text(0, TESSERA_VK_MENU, 0, 0xE9)); /* Alt+0233 */
    assert(!tessera_key_has_text(0, TESSERA_VK_MENU, 0, 0));
    assert(tessera_key_has_text(1, TESSERA_VK_SPACE, 0x0008, 0)); /* Ctrl+Space, untranslated */
    assert(tessera_key_has_text(1, 0, 0, 0));                  /* Ctrl+Space, translated by the console */
}

int main(void)
{
    encodes_every_utf8_length();
    replaces_unpaired_surrogates();
    only_records_with_text_count();
    puts("Tessera console text: 3/3");
}
