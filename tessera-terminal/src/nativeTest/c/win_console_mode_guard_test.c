#include <assert.h>
#include <stdio.h>
#include "win_console_mode_guard.h"

enum { INPUT = 1, OUTPUT = 2 };

struct fake_console {
    uint32_t current[3];
    unsigned unavailable;
    unsigned writes;
    unsigned fail_calls;
    unsigned mutate_on_failed_calls;
    uintptr_t order[12];
    uint32_t values[12];
};

static int capture(void *ctx, enum tessera_console_endpoint endpoint, uintptr_t handle, uint32_t *mode)
{
    struct fake_console *c = ctx;
    assert((endpoint == TESSERA_CONSOLE_INPUT && handle == INPUT) ||
           (endpoint == TESSERA_CONSOLE_OUTPUT && handle == OUTPUT));
    if (c->unavailable == handle) return 0;
    *mode = c->current[handle];
    return 1;
}

static int set(void *ctx, uintptr_t handle, uint32_t mode)
{
    struct fake_console *c = ctx;
    assert(c->writes < sizeof c->order / sizeof c->order[0]);
    c->order[c->writes] = handle;
    c->values[c->writes] = mode;
    const unsigned bit = 1u << c->writes++;
    if (!(c->fail_calls & bit) || (c->mutate_on_failed_calls & bit)) c->current[handle] = mode;
    return !(c->fail_calls & bit);
}

static const struct tessera_mode_policy policy = { { 0x0008, 0x0400 }, { 0x0070, 0 } };

static struct fake_console fixture(void)
{
    return (struct fake_console){ .current = { 0, 0x8070, 0x0020 } };
}

static struct tessera_mode_ops ops(struct fake_console *c)
{
    return (struct tessera_mode_ops){ c, capture, set };
}

static void assert_original(const struct fake_console *c)
{
    assert(c->current[INPUT] == 0x8070);
    assert(c->current[OUTPUT] == 0x0020);
}

static void unavailable_never_writes(void)
{
    struct tessera_mode_guard guard = {0};
    struct fake_console c = fixture();
    struct tessera_mode_ops io = ops(&c);
    for (unsigned unavailable = INPUT; unavailable <= OUTPUT; ++unavailable) {
        c.unavailable = unavailable;
        assert(tessera_mode_enter(&guard, &io, &policy, INPUT, OUTPUT) == TESSERA_CONSOLE_UNAVAILABLE);
        assert(!guard.active && !guard.pending && !c.writes);
        assert_original(&c);
    }
    assert(tessera_mode_enter(&guard, &io, &policy, INPUT, INPUT) == TESSERA_CONSOLE_UNAVAILABLE);
    assert(!c.writes);
}

static void mode_lifecycle_is_exclusive_and_exact(void)
{
    struct tessera_mode_guard guard = {0};
    struct fake_console c = fixture();
    struct tessera_mode_ops io = ops(&c);

    assert(tessera_mode_enter(&guard, &io, &policy, INPUT, OUTPUT) == TESSERA_CONSOLE_OK);
    assert(c.current[INPUT] == 0x8008 && c.current[OUTPUT] == 0x0420);
    assert(tessera_mode_enter(&guard, &io, &policy, INPUT, OUTPUT) == TESSERA_CONSOLE_BUSY);
    assert(c.writes == 2);
    assert(tessera_mode_restore(&guard, &io) == TESSERA_CONSOLE_OK);
    assert(c.writes == 4 && c.order[2] == OUTPUT && c.order[3] == INPUT);
    assert_original(&c);
    assert(tessera_mode_restore(&guard, &io) == TESSERA_CONSOLE_OK);
    assert(c.writes == 4);
}

static void failed_first_write_is_treated_as_uncertain(void)
{
    struct tessera_mode_guard guard = {0};
    struct fake_console c = fixture();
    struct tessera_mode_ops io = ops(&c);
    c.fail_calls = c.mutate_on_failed_calls = 1u << 0;
    assert(tessera_mode_enter(&guard, &io, &policy, INPUT, OUTPUT) == TESSERA_CONSOLE_ENTER_FAILED);
    assert(c.writes == 2 && c.order[0] == INPUT && c.order[1] == INPUT);
    assert(!guard.active && !guard.pending);
    assert_original(&c);
}

static void second_write_failure_rolls_back_both_endpoints(void)
{
    struct tessera_mode_guard guard = {0};
    struct fake_console c = fixture();
    struct tessera_mode_ops io = ops(&c);
    c.fail_calls = c.mutate_on_failed_calls = 1u << 1;
    assert(tessera_mode_enter(&guard, &io, &policy, INPUT, OUTPUT) == TESSERA_CONSOLE_ENTER_FAILED);
    assert(c.writes == 4 && c.order[2] == OUTPUT && c.order[3] == INPUT);
    assert(!guard.active && !guard.pending);
    assert_original(&c);
}

static void partial_restore_failure_is_retryable_and_blocks_enter(void)
{
    struct tessera_mode_guard guard = {0};
    struct fake_console c = fixture();
    struct tessera_mode_ops io = ops(&c);
    c.fail_calls = (1u << 1) | (1u << 2);
    c.mutate_on_failed_calls = 1u << 1;
    assert(tessera_mode_enter(&guard, &io, &policy, INPUT, OUTPUT) == TESSERA_CONSOLE_RESTORE_FAILED);
    assert(c.writes == 4 && c.current[INPUT] == 0x8070 && c.current[OUTPUT] == 0x0420);
    assert(tessera_mode_enter(&guard, &io, &policy, INPUT, OUTPUT) == TESSERA_CONSOLE_BUSY);
    assert(tessera_mode_restore(&guard, &io) == TESSERA_CONSOLE_OK);
    assert(c.writes == 5 && c.order[4] == OUTPUT && c.values[4] == 0x0020);
    assert_original(&c);
}

static void unchanged_modes_never_write(void)
{
    struct tessera_mode_guard guard = {0};
    struct fake_console c = fixture();
    struct tessera_mode_ops io = ops(&c);
    const struct tessera_mode_policy unchanged = { { 0, 0 }, { 0, 0 } };
    assert(tessera_mode_enter(&guard, &io, &unchanged, INPUT, OUTPUT) == TESSERA_CONSOLE_OK);
    assert(tessera_mode_enter(&guard, &io, &unchanged, INPUT, OUTPUT) == TESSERA_CONSOLE_BUSY);
    assert(tessera_mode_restore(&guard, &io) == TESSERA_CONSOLE_OK);
    assert(!c.writes);
    assert_original(&c);
}

int main(void)
{
    unavailable_never_writes();
    mode_lifecycle_is_exclusive_and_exact();
    failed_first_write_is_treated_as_uncertain();
    second_write_failure_rolls_back_both_endpoints();
    partial_restore_failure_is_retryable_and_blocks_enter();
    unchanged_modes_never_write();
    puts("Tessera console mode guard: 6/6");
}
