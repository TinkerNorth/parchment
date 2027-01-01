// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
// Host unit test harness for parchment_adpf.c using compile-time seam macros
// (zero #ifdefs in production parchment_adpf.c).

#ifndef _XOPEN_SOURCE
#define _XOPEN_SOURCE 700
#endif

#include <dlfcn.h>
#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

struct APerformanceHintManager {
    int id;
};

struct APerformanceHintSession {
    int id;
    int32_t last_tid;
    int64_t last_target_nanos;
};

typedef void (*NotifyHookFn)(struct APerformanceHintSession *session,
                             bool cpu,
                             bool gpu,
                             const char *debug_name);

// Seam state controlled by each test case.
static struct APerformanceHintManager g_fake_manager = {1};
static struct APerformanceHintSession g_fake_sessions[128];
static size_t g_next_session_slot = 0u;
static int g_fake_dl_handle_token = 0xAD;

static bool g_dlopen_should_fail = false;
static int g_dlopen_calls = 0;
static int g_dlclose_calls = 0;
static int g_dlsym_missing_mask = 0; // bit 0=getManager, 1=create, 2=close, 3=notify

static int g_pthread_once_rc = 0;
static bool g_once_ran = false;

static int g_mutex_lock_calls = 0;
static int g_mutex_fail_on_call = 0; // 1-based call index to fail; 0 = never fail
static int g_mutex_held = 0;

static pid_t g_tid_value = 4242;
static bool g_get_manager_null = false;
static bool g_create_session_null = false;
static int g_notify_status = 0;
static int g_notify_calls = 0;
static int g_close_calls = 0;
static struct APerformanceHintSession *g_last_closed_session = NULL;
static bool g_last_notify_cpu = false;
static bool g_last_notify_gpu = false;
static const char *g_last_notify_debug_name = NULL;
static NotifyHookFn g_notify_hook = NULL;

static struct APerformanceHintManager *fake_get_manager(void) {
    return g_get_manager_null ? NULL : &g_fake_manager;
}

static struct APerformanceHintSession *fake_create_session(
        struct APerformanceHintManager *manager,
        const int32_t *thread_ids,
        size_t size,
        int64_t initial_target_nanos) {
    if (manager != &g_fake_manager || thread_ids == NULL || size != 1u) {
        fprintf(stderr, "FAIL: unexpected createSession arguments\n");
        abort();
    }
    if (g_create_session_null) {
        return NULL;
    }
    struct APerformanceHintSession *session =
            &g_fake_sessions[g_next_session_slot % (sizeof(g_fake_sessions) / sizeof(g_fake_sessions[0]))];
    g_next_session_slot++;
    session->id = (int)g_next_session_slot;
    session->last_tid = thread_ids[0];
    session->last_target_nanos = initial_target_nanos;
    return session;
}

static void fake_close_session(struct APerformanceHintSession *session) {
    g_close_calls++;
    g_last_closed_session = session;
}

static int fake_notify_workload_increase(
        struct APerformanceHintSession *session,
        bool cpu,
        bool gpu,
        const char *debug_name) {
    g_notify_calls++;
    g_last_notify_cpu = cpu;
    g_last_notify_gpu = gpu;
    g_last_notify_debug_name = debug_name;
    if (g_notify_hook != NULL) {
        NotifyHookFn hook = g_notify_hook;
        hook(session, cpu, gpu, debug_name);
    }
    return g_notify_status;
}

static void *test_dlopen(const char *filename, int flags) {
    g_dlopen_calls++;
    if (filename == NULL || strcmp(filename, "libandroid.so") != 0
            || flags != (RTLD_NOW | RTLD_LOCAL)) {
        fprintf(stderr, "FAIL: unexpected dlopen(%s, %d)\n", filename ? filename : "(null)", flags);
        abort();
    }
    return g_dlopen_should_fail ? NULL : &g_fake_dl_handle_token;
}

static void *fn_to_void_ptr(const void *fn_ptr_addr, size_t sz) {
    void *out = NULL;
    if (sz != sizeof(out)) {
        abort();
    }
    memcpy(&out, fn_ptr_addr, sizeof(out));
    return out;
}

static void *test_dlsym(void *handle, const char *symbol) {
    if (handle != &g_fake_dl_handle_token || symbol == NULL) {
        fprintf(stderr, "FAIL: unexpected dlsym handle or symbol\n");
        abort();
    }
    if (strcmp(symbol, "APerformanceHint_getManager") == 0) {
        if ((g_dlsym_missing_mask & 1) != 0) {
            return NULL;
        }
        struct APerformanceHintManager *(*fn)(void) = fake_get_manager;
        return fn_to_void_ptr(&fn, sizeof(fn));
    }
    if (strcmp(symbol, "APerformanceHint_createSession") == 0) {
        if ((g_dlsym_missing_mask & 2) != 0) {
            return NULL;
        }
        struct APerformanceHintSession *(*fn)(
                struct APerformanceHintManager *, const int32_t *, size_t, int64_t) =
                fake_create_session;
        return fn_to_void_ptr(&fn, sizeof(fn));
    }
    if (strcmp(symbol, "APerformanceHint_closeSession") == 0) {
        if ((g_dlsym_missing_mask & 4) != 0) {
            return NULL;
        }
        void (*fn)(struct APerformanceHintSession *) = fake_close_session;
        return fn_to_void_ptr(&fn, sizeof(fn));
    }
    if (strcmp(symbol, "APerformanceHint_notifyWorkloadIncrease") == 0) {
        if ((g_dlsym_missing_mask & 8) != 0) {
            return NULL;
        }
        int (*fn)(struct APerformanceHintSession *, bool, bool, const char *) =
                fake_notify_workload_increase;
        return fn_to_void_ptr(&fn, sizeof(fn));
    }
    fprintf(stderr, "FAIL: unknown dlsym symbol %s\n", symbol);
    abort();
}

static int test_dlclose(void *handle) {
    if (handle != &g_fake_dl_handle_token) {
        fprintf(stderr, "FAIL: unexpected dlclose handle\n");
        abort();
    }
    g_dlclose_calls++;
    return 0;
}

static pid_t test_gettid(void) {
    return g_tid_value;
}

static int test_pthread_once(pthread_once_t *once_control, void (*init_routine)(void)) {
    (void)once_control;
    if (g_pthread_once_rc != 0) {
        return g_pthread_once_rc;
    }
    if (!g_once_ran) {
        g_once_ran = true;
        init_routine();
    }
    return 0;
}

static int test_pthread_mutex_lock(pthread_mutex_t *mutex) {
    (void)mutex;
    g_mutex_lock_calls++;
    if (g_mutex_fail_on_call > 0 && g_mutex_lock_calls == g_mutex_fail_on_call) {
        return EINVAL;
    }
    if (g_mutex_held != 0) {
        fprintf(stderr, "FAIL: recursive lock detected on sTableLock\n");
        abort();
    }
    g_mutex_held = 1;
    return 0;
}

static int test_pthread_mutex_unlock(pthread_mutex_t *mutex) {
    (void)mutex;
    if (g_mutex_held != 1) {
        fprintf(stderr, "FAIL: unlock without holding sTableLock\n");
        abort();
    }
    g_mutex_held = 0;
    return 0;
}

#define dlopen test_dlopen
#define dlsym test_dlsym
#define dlclose test_dlclose
#define gettid test_gettid
#define pthread_once test_pthread_once
#define pthread_mutex_lock test_pthread_mutex_lock
#define pthread_mutex_unlock test_pthread_mutex_unlock

#include "../../main/cpp/parchment_adpf.c"

#undef dlopen
#undef dlsym
#undef dlclose
#undef gettid
#undef pthread_once
#undef pthread_mutex_lock
#undef pthread_mutex_unlock

#define CHECK(cond)                                                                         \
    do {                                                                                    \
        if (!(cond)) {                                                                      \
            fprintf(stderr, "ASSERTION FAILED at %s:%d: %s\n", __FILE__, __LINE__, #cond);  \
            exit(1);                                                                        \
        }                                                                                   \
    } while (0)

static void reset_all(void) {
    static const pthread_once_t kOnceInit = PTHREAD_ONCE_INIT;
    sResolveOnce = kOnceInit;
    sLibAndroidHandle = NULL;
    sGetManager = NULL;
    sCreateSession = NULL;
    sCloseSession = NULL;
    sNotifyWorkloadIncrease = NULL;
    sSupported = false;
    memset(sSlots, 0, sizeof(sSlots));

    g_next_session_slot = 0u;
    g_dlopen_should_fail = false;
    g_dlopen_calls = 0;
    g_dlclose_calls = 0;
    g_dlsym_missing_mask = 0;
    g_pthread_once_rc = 0;
    g_once_ran = false;
    g_mutex_lock_calls = 0;
    g_mutex_fail_on_call = 0;
    g_mutex_held = 0;
    g_tid_value = 4242;
    g_get_manager_null = false;
    g_create_session_null = false;
    g_notify_status = 0;
    g_notify_calls = 0;
    g_close_calls = 0;
    g_last_closed_session = NULL;
    g_last_notify_cpu = false;
    g_last_notify_gpu = false;
    g_last_notify_debug_name = NULL;
    g_notify_hook = NULL;
}

static void test_dlopen_and_dlsym_resolution_paths(void) {
    // dlopen returns NULL
    reset_all();
    g_dlopen_should_fail = true;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_FALSE);
    CHECK(g_dlopen_calls == 1);
    CHECK(g_dlclose_calls == 0);
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, 16666666) == 0);
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, 1, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN) == RESULT_UNAVAILABLE);
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, 1);
    CHECK(g_close_calls == 0);

    // Partial dlsym failures across all 4 required symbols
    const int missing_masks[] = {1, 2, 4, 8};
    for (size_t i = 0u; i < sizeof(missing_masks) / sizeof(missing_masks[0]); i++) {
        reset_all();
        g_dlsym_missing_mask = missing_masks[i];
        CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_FALSE);
        CHECK(g_dlopen_calls == 1);
        CHECK(g_dlclose_calls == 1);
        CHECK(sLibAndroidHandle == NULL);
        CHECK(!sSupported);
    }

    // pthread_once failure
    reset_all();
    g_pthread_once_rc = EAGAIN;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_FALSE);
    CHECK(g_dlopen_calls == 0);

    // Defensive ensureResolved branch: sLibAndroidHandle != NULL && !sSupported
    reset_all();
    g_once_ran = true;
    sLibAndroidHandle = &g_fake_dl_handle_token;
    sSupported = false;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_FALSE);

    // Resolved but getManager returns NULL
    reset_all();
    g_get_manager_null = true;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_FALSE);

    // Resolved and getManager succeeds
    reset_all();
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_TRUE);
    CHECK(g_dlopen_calls == 1);
    // Second call uses cached resolution
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_TRUE);
    CHECK(g_dlopen_calls == 1);
}

static void test_create_session_validation_and_exhaustion(void) {
    // Negative initialTargetWorkDurationNanos
    reset_all();
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, -1) == 0);

    // Zero initialTargetWorkDurationNanos is allowed
    reset_all();
    jlong h0 = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 0);
    CHECK(h0 != 0);
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, h0);
    CHECK(g_close_calls == 1);

    // getManager returns NULL during create
    reset_all();
    g_get_manager_null = true;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, 1000) == 0);

    // gettid() <= 0 (both 0 and -1)
    reset_all();
    g_tid_value = 0;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, 1000) == 0);
    g_tid_value = -5;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, 1000) == 0);

    // sCreateSession returns NULL
    reset_all();
    g_create_session_null = true;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, 1000) == 0);

    // pthread_mutex_lock failure during create closes session and returns 0
    reset_all();
    g_mutex_fail_on_call = 1;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, 1000) == 0);
    CHECK(g_close_calls == 1);
    CHECK(g_mutex_held == 0);

    // Skip slots with closing=true or in_flight>0 even when active=false
    reset_all();
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_TRUE);
    sSlots[0].active = false;
    sSlots[0].closing = true;
    sSlots[0].in_flight = 0u;
    sSlots[1].active = false;
    sSlots[1].closing = false;
    sSlots[1].in_flight = 1u;
    jlong skipped_h = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 8333333);
    uint32_t out_idx = 99u;
    uint32_t out_gen = 0u;
    CHECK(unpackHandle(skipped_h, &out_idx, &out_gen));
    CHECK(out_idx == 2u);
    CHECK(out_gen == 1u);

    // ADPF_MAX_SLOTS (64) exhaustion and recovery
    reset_all();
    jlong handles[ADPF_MAX_SLOTS];
    for (int i = 0; i < ADPF_MAX_SLOTS; i++) {
        handles[i] = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                NULL, NULL, 16666666);
        CHECK(handles[i] != 0);
    }
    // 65th session fails and closes newly created native session
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
                  NULL, NULL, 16666666) == 0);
    CHECK(g_close_calls == 1);

    // Close one slot and reallocate it with bumped generation
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, handles[7]);
    CHECK(g_close_calls == 2);
    jlong reused = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 16666666);
    CHECK(reused != 0);
    CHECK(reused != handles[7]);
    CHECK(unpackHandle(reused, &out_idx, &out_gen));
    CHECK(out_idx == 7u);
    CHECK(out_gen == 2u);

    // Generation wraparound: UINT32_MAX -> 1 (skips 0)
    reset_all();
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(NULL, NULL) == JNI_TRUE);
    sSlots[0].generation = UINT32_MAX;
    jlong wrapped = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 16666666);
    CHECK(wrapped != 0);
    CHECK(unpackHandle(wrapped, &out_idx, &out_gen));
    CHECK(out_idx == 0u);
    CHECK(out_gen == 1u);
}

static void test_notify_arguments_reasons_statuses_and_handles(void) {
    reset_all();
    jlong handle = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 16666666);
    CHECK(handle != 0);

    // Zero handle
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, 0, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN) == RESULT_INVALID_HANDLE);

    // Neither cpu nor gpu
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_FALSE, JNI_FALSE, REASON_TOUCH_DOWN) == RESULT_INVALID_ARG);

    // Invalid reason codes
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, -1) == RESULT_INVALID_ARG);
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_FALSE, JNI_TRUE, 99) == RESULT_INVALID_ARG);

    // Unpack failures: gen==0, low==0, low > ADPF_MAX_SLOTS
    const jlong bad_gen_zero = packHandle(0u, 0u);
    jlong bad_low_zero = 0;
    const uint64_t low_zero_bits = ((uint64_t)1u << 32);
    memcpy(&bad_low_zero, &low_zero_bits, sizeof(bad_low_zero));
    const jlong bad_low_high = packHandle((uint32_t)ADPF_MAX_SLOTS, 1u);

    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, bad_gen_zero, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN)
          == RESULT_INVALID_HANDLE);
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, bad_low_zero, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN)
          == RESULT_INVALID_HANDLE);
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, bad_low_high, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN)
          == RESULT_INVALID_HANDLE);

    // Every reasonDebugName + cpu/gpu combinations
    const struct {
        jint reason;
        jboolean cpu;
        jboolean gpu;
        const char *expected_name;
    } reason_cases[] = {
        {REASON_TOUCH_DOWN, JNI_TRUE, JNI_FALSE, "parchment_touch_down"},
        {REASON_FLING_START, JNI_FALSE, JNI_TRUE, "parchment_fling_start"},
        {REASON_PROGRAMMATIC_JUMP, JNI_TRUE, JNI_TRUE, "parchment_programmatic_jump"},
        {REASON_GPU_BURST, JNI_FALSE, JNI_TRUE, "parchment_gpu_burst"},
    };
    for (size_t i = 0u; i < sizeof(reason_cases) / sizeof(reason_cases[0]); i++) {
        g_notify_status = 0;
        jint rc = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                NULL,
                NULL,
                handle,
                reason_cases[i].cpu,
                reason_cases[i].gpu,
                reason_cases[i].reason);
        CHECK(rc == RESULT_OK);
        CHECK(g_last_notify_cpu == (reason_cases[i].cpu != JNI_FALSE));
        CHECK(g_last_notify_gpu == (reason_cases[i].gpu != JNI_FALSE));
        CHECK(g_last_notify_debug_name != NULL);
        CHECK(strcmp(g_last_notify_debug_name, reason_cases[i].expected_name) == 0);
    }

    // Every mapStatus errno value + default
    const struct {
        int err;
        jint expected;
    } status_cases[] = {
        {0, RESULT_OK},
        {EBUSY, RESULT_RATE_LIMITED},
        {ENOTSUP, RESULT_NOT_SUPPORTED},
        {EPERM, RESULT_PERMISSION_DENIED},
        {EPIPE, RESULT_PIPE},
        {EINVAL, RESULT_INVALID_ARG},
        {EIO, RESULT_UNKNOWN},
    };
    for (size_t i = 0u; i < sizeof(status_cases) / sizeof(status_cases[0]); i++) {
        g_notify_status = status_cases[i].err;
        jint rc = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN);
        CHECK(rc == status_cases[i].expected);
    }
    g_notify_status = 0;

    // Mutex lock fails on first acquire in notify
    g_mutex_lock_calls = 0;
    g_mutex_fail_on_call = 1;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN) == RESULT_UNAVAILABLE);
    g_mutex_fail_on_call = 0;

    // Mutex lock fails on second acquire (post-notify) -> still returns mapped status
    g_mutex_lock_calls = 0;
    g_mutex_fail_on_call = 2;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN) == RESULT_OK);
    g_mutex_fail_on_call = 0;
    // Restore in_flight left at 1 because second lock was intentionally failed
    sSlots[0].in_flight = 0u;

    // in_flight == UINT32_MAX guard rejects notify
    sSlots[0].in_flight = UINT32_MAX;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN)
          == RESULT_INVALID_HANDLE);
    sSlots[0].in_flight = 0u;

    // Defensive NULL session while active rejects notify
    struct APerformanceHintSession *saved = sSlots[0].session;
    sSlots[0].session = NULL;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN)
          == RESULT_INVALID_HANDLE);
    sSlots[0].session = saved;

    // Close handle -> subsequent notify fails (!slot->active)
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, handle);
    CHECK(g_close_calls == 1);
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN)
          == RESULT_INVALID_HANDLE);

    // Reallocate slot 0 -> stale generation handle rejected by both notify and close
    jlong fresh = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 16666666);
    CHECK(fresh != 0 && fresh != handle);
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN)
          == RESULT_INVALID_HANDLE);
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, handle);
    CHECK(g_close_calls == 1);
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, fresh);
    CHECK(g_close_calls == 2);
}

static jlong g_deferred_handle = 0;
static int g_deferred_depth = 0;

static void hook_close_while_in_flight(
        struct APerformanceHintSession *session,
        bool cpu,
        bool gpu,
        const char *debug_name) {
    (void)session;
    (void)cpu;
    (void)gpu;
    (void)debug_name;
    if (g_deferred_depth == 0) {
        // Trigger a second overlapping in-flight notify before closing so we cover
        // BOTH (slot->closing && slot->in_flight != 0) AND (slot->closing && slot->in_flight == 0).
        g_deferred_depth = 1;
        jint inner_rc = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                NULL, NULL, g_deferred_handle, JNI_TRUE, JNI_FALSE, REASON_FLING_START);
        CHECK(inner_rc == RESULT_OK);
        // Inner notify completed while outer was still in flight, so session must not be closed yet!
        CHECK(g_close_calls == 0);
        CHECK(sSlots[0].closing);
        CHECK(sSlots[0].in_flight == 1u);
    } else if (g_deferred_depth == 1) {
        g_deferred_depth = 2;
        Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(
                NULL, NULL, g_deferred_handle);
        // Must defer close because two notifies are currently in flight.
        CHECK(g_close_calls == 0);
        CHECK(!sSlots[0].active);
        CHECK(sSlots[0].closing);
        CHECK(sSlots[0].in_flight == 2u);
    }
}

static void hook_zero_in_flight(
        struct APerformanceHintSession *session,
        bool cpu,
        bool gpu,
        const char *debug_name) {
    (void)session;
    (void)cpu;
    (void)gpu;
    (void)debug_name;
    sSlots[0].in_flight = 0u;
}

static void test_deferred_close_and_close_edge_cases(void) {
    // Concurrent/overlapping in-flight deferred close
    reset_all();
    g_deferred_handle = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 16666666);
    CHECK(g_deferred_handle != 0);
    g_deferred_depth = 0;
    g_notify_hook = hook_close_while_in_flight;

    jint rc = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
            NULL, NULL, g_deferred_handle, JNI_TRUE, JNI_TRUE, REASON_TOUCH_DOWN);
    CHECK(rc == RESULT_OK);
    CHECK(g_close_calls == 1);
    CHECK(sSlots[0].session == NULL);
    CHECK(!sSlots[0].active);
    CHECK(!sSlots[0].closing);
    CHECK(sSlots[0].in_flight == 0u);
    CHECK(g_mutex_held == 0);

    // Defensive branch: slot->in_flight == 0 on post-notify decrement check
    reset_all();
    jlong handle = Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
            NULL, NULL, 16666666);
    CHECK(handle != 0);
    g_notify_hook = hook_zero_in_flight;
    CHECK(Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
                  NULL, NULL, handle, JNI_TRUE, JNI_FALSE, REASON_TOUCH_DOWN) == RESULT_OK);
    g_notify_hook = NULL;

    // Close edge cases: zero handle, malformed handle, mutex failure, double close
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, 0);
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, packHandle(0u, 0u));
    g_mutex_lock_calls = 0;
    g_mutex_fail_on_call = 1;
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, handle);
    CHECK(g_close_calls == 0);
    g_mutex_fail_on_call = 0;

    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, handle);
    CHECK(g_close_calls == 1);
    Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(NULL, NULL, handle);
    CHECK(g_close_calls == 1);
    CHECK(g_mutex_held == 0);
}

int main(void) {
    test_dlopen_and_dlsym_resolution_paths();
    test_create_session_validation_and_exhaustion();
    test_notify_arguments_reasons_statuses_and_handles();
    test_deferred_close_and_close_edge_cases();
    printf("parchment_adpf_host_test: all assertions passed\n");
    return 0;
}
