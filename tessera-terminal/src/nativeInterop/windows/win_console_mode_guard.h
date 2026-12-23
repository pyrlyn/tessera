#ifndef TESSERA_WIN_CONSOLE_MODE_GUARD_H
#define TESSERA_WIN_CONSOLE_MODE_GUARD_H

#include <stdint.h>
#include "win_console_modes.h"

enum tessera_console_endpoint { TESSERA_CONSOLE_INPUT, TESSERA_CONSOLE_OUTPUT, TESSERA_CONSOLE_ENDPOINTS };

struct tessera_mode_ops {
    void *context;
    int (*capture)(void *, enum tessera_console_endpoint, uintptr_t, uint32_t *);
    int (*set)(void *, uintptr_t, uint32_t);
};

struct tessera_mode_policy {
    uint32_t set_bits[TESSERA_CONSOLE_ENDPOINTS];
    uint32_t clear_bits[TESSERA_CONSOLE_ENDPOINTS];
};

struct tessera_mode_guard {
    uintptr_t handles[TESSERA_CONSOLE_ENDPOINTS];
    uint32_t original[TESSERA_CONSOLE_ENDPOINTS];
    unsigned pending;
    int active;
};

static inline int tessera_mode_restore(struct tessera_mode_guard *guard, const struct tessera_mode_ops *ops)
{
    for (int endpoint = TESSERA_CONSOLE_ENDPOINTS - 1; endpoint >= 0; --endpoint) {
        const unsigned bit = 1u << endpoint;
        if ((guard->pending & bit) && ops->set(ops->context, guard->handles[endpoint], guard->original[endpoint])) {
            guard->pending &= ~bit;
        }
    }
    if (guard->pending) return TESSERA_CONSOLE_RESTORE_FAILED;
    guard->active = 0;
    return TESSERA_CONSOLE_OK;
}

static inline int tessera_mode_enter(struct tessera_mode_guard *guard, const struct tessera_mode_ops *ops,
                                    const struct tessera_mode_policy *policy, uintptr_t input, uintptr_t output)
{
    if (guard->active) return TESSERA_CONSOLE_BUSY;
    if (input == output) return TESSERA_CONSOLE_UNAVAILABLE;

    guard->handles[TESSERA_CONSOLE_INPUT] = input;
    guard->handles[TESSERA_CONSOLE_OUTPUT] = output;
    // Validate both endpoints and capture their exact original modes before any mutation.
    for (int endpoint = 0; endpoint < TESSERA_CONSOLE_ENDPOINTS; ++endpoint) {
        if (!ops->capture(ops->context, endpoint, guard->handles[endpoint], &guard->original[endpoint])) {
            return TESSERA_CONSOLE_UNAVAILABLE;
        }
    }
    guard->active = 1;
    for (int endpoint = 0; endpoint < TESSERA_CONSOLE_ENDPOINTS; ++endpoint) {
        const uint32_t original = guard->original[endpoint];
        const uint32_t desired = (original | policy->set_bits[endpoint]) & ~policy->clear_bits[endpoint];
        if (original == desired) continue;
        // Capture rollback responsibility before attempting a write: treat failures as uncertain.
        guard->pending |= 1u << endpoint;
        if (!ops->set(ops->context, guard->handles[endpoint], desired)) {
            return tessera_mode_restore(guard, ops) == TESSERA_CONSOLE_OK
                ? TESSERA_CONSOLE_ENTER_FAILED : TESSERA_CONSOLE_RESTORE_FAILED;
        }
    }
    return TESSERA_CONSOLE_OK;
}

#endif
