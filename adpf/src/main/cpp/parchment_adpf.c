// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

#include <dlfcn.h>
#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>

typedef struct APerformanceHintManager APerformanceHintManager;
typedef struct APerformanceHintSession APerformanceHintSession;

typedef APerformanceHintManager *(*GetManagerFn)(void);
typedef APerformanceHintSession *(*CreateSessionFn)(
        APerformanceHintManager *manager,
        const int32_t *threadIds,
        size_t size,
        int64_t initialTargetWorkDurationNanos);
typedef void (*CloseSessionFn)(APerformanceHintSession *session);
typedef int (*NotifyWorkloadIncreaseFn)(
        APerformanceHintSession *session,
        bool cpu,
        bool gpu,
        const char *debugName);

_Static_assert(sizeof(GetManagerFn) == sizeof(void *), "dlsym requires function/data pointer parity");
_Static_assert(sizeof(CreateSessionFn) == sizeof(void *), "dlsym requires function/data pointer parity");
_Static_assert(sizeof(CloseSessionFn) == sizeof(void *), "dlsym requires function/data pointer parity");
_Static_assert(
        sizeof(NotifyWorkloadIncreaseFn) == sizeof(void *),
        "dlsym requires function/data pointer parity");
_Static_assert(sizeof(pid_t) <= sizeof(int32_t), "pid_t must fit in int32_t");
_Static_assert(sizeof(jlong) == sizeof(uint64_t), "jlong must match uint64_t width");
_Static_assert(sizeof(uintptr_t) <= sizeof(uint64_t), "uintptr_t must fit in uint64_t");

enum {
    RESULT_OK = 0,
    RESULT_UNAVAILABLE = -1,
    RESULT_INVALID_HANDLE = -2,
    RESULT_RATE_LIMITED = -3,
    RESULT_NOT_SUPPORTED = -4,
    RESULT_PIPE = -5,
    RESULT_INVALID_ARG = -6,
    RESULT_UNKNOWN = -7
};

enum {
    REASON_TOUCH_DOWN = 0,
    REASON_FLING_START = 1,
    REASON_PROGRAMMATIC_JUMP = 2,
    REASON_GPU_BURST = 3
};

static pthread_once_t sResolveOnce = PTHREAD_ONCE_INIT;
static void *sLibAndroidHandle = NULL;
static GetManagerFn sGetManager = NULL;
static CreateSessionFn sCreateSession = NULL;
static CloseSessionFn sCloseSession = NULL;
static NotifyWorkloadIncreaseFn sNotifyWorkloadIncrease = NULL;
static bool sSupported = false;

static void resolveSymbols(void) {
    void *handle = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
    if (handle == NULL) {
        return;
    }
    void *getManagerSym = dlsym(handle, "APerformanceHint_getManager");
    void *createSessionSym = dlsym(handle, "APerformanceHint_createSession");
    void *closeSessionSym = dlsym(handle, "APerformanceHint_closeSession");
    void *notifyWorkloadIncreaseSym = dlsym(handle, "APerformanceHint_notifyWorkloadIncrease");
    if (getManagerSym == NULL
            || createSessionSym == NULL
            || closeSessionSym == NULL
            || notifyWorkloadIncreaseSym == NULL) {
        (void)dlclose(handle);
        return;
    }
    memcpy(&sGetManager, &getManagerSym, sizeof(sGetManager));
    memcpy(&sCreateSession, &createSessionSym, sizeof(sCreateSession));
    memcpy(&sCloseSession, &closeSessionSym, sizeof(sCloseSession));
    memcpy(&sNotifyWorkloadIncrease,
           &notifyWorkloadIncreaseSym,
           sizeof(sNotifyWorkloadIncrease));
    sLibAndroidHandle = handle;
    sSupported = true;
}

static bool ensureResolved(void) {
    if (pthread_once(&sResolveOnce, resolveSymbols) != 0) {
        return false;
    }
    return sLibAndroidHandle != NULL && sSupported;
}

static jlong sessionToHandle(APerformanceHintSession *session) {
    const uint64_t bits = (uint64_t)(uintptr_t)session;
    jlong handle = 0;
    memcpy(&handle, &bits, sizeof(handle));
    return handle;
}

static APerformanceHintSession *handleToSession(jlong sessionHandle) {
    uint64_t bits = 0;
    memcpy(&bits, &sessionHandle, sizeof(bits));
    if (bits == 0 || bits > (uint64_t)UINTPTR_MAX) {
        return NULL;
    }
    return (APerformanceHintSession *)(uintptr_t)bits;
}

static const char *reasonDebugName(jint reasonCode) {
    switch (reasonCode) {
        case REASON_TOUCH_DOWN:
            return "parchment_touch_down";
        case REASON_FLING_START:
            return "parchment_fling_start";
        case REASON_PROGRAMMATIC_JUMP:
            return "parchment_programmatic_jump";
        case REASON_GPU_BURST:
            return "parchment_gpu_burst";
        default:
            return NULL;
    }
}

static jint mapStatus(int status) {
    switch (status) {
        case 0:
            return RESULT_OK;
        case EBUSY:
            return RESULT_RATE_LIMITED;
        case ENOTSUP:
        case EPERM:
            return RESULT_NOT_SUPPORTED;
        case EPIPE:
            return RESULT_PIPE;
        case EINVAL:
            return RESULT_INVALID_ARG;
        default:
            return RESULT_UNKNOWN;
    }
}

JNIEXPORT jboolean JNICALL
Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    if (!ensureResolved()) {
        return JNI_FALSE;
    }
    return sGetManager() != NULL ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread(
        JNIEnv *env, jclass clazz, jlong initialTargetWorkDurationNanos) {
    (void)env;
    (void)clazz;
    if (!ensureResolved() || initialTargetWorkDurationNanos < 0) {
        return 0;
    }
    APerformanceHintManager *manager = sGetManager();
    if (manager == NULL) {
        return 0;
    }
    const pid_t rawTid = gettid();
    if (rawTid <= 0) {
        return 0;
    }
    const int32_t tid = (int32_t)rawTid;
    APerformanceHintSession *session =
            sCreateSession(manager, &tid, 1u, (int64_t)initialTargetWorkDurationNanos);
    if (session == NULL) {
        return 0;
    }
    return sessionToHandle(session);
}

JNIEXPORT jint JNICALL
Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease(
        JNIEnv *env,
        jclass clazz,
        jlong sessionHandle,
        jboolean cpu,
        jboolean gpu,
        jint reasonCode) {
    (void)env;
    (void)clazz;
    if (!ensureResolved()) {
        return RESULT_UNAVAILABLE;
    }
    APerformanceHintSession *session = handleToSession(sessionHandle);
    if (session == NULL) {
        return RESULT_INVALID_HANDLE;
    }
    const bool notifyCpu = cpu != JNI_FALSE;
    const bool notifyGpu = gpu != JNI_FALSE;
    if (!notifyCpu && !notifyGpu) {
        return RESULT_INVALID_ARG;
    }
    const char *debugName = reasonDebugName(reasonCode);
    if (debugName == NULL) {
        return RESULT_INVALID_ARG;
    }
    const int status = sNotifyWorkloadIncrease(session, notifyCpu, notifyGpu, debugName);
    return mapStatus(status);
}

JNIEXPORT void JNICALL
Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(
        JNIEnv *env, jclass clazz, jlong sessionHandle) {
    (void)env;
    (void)clazz;
    if (!ensureResolved()) {
        return;
    }
    APerformanceHintSession *session = handleToSession(sessionHandle);
    if (session == NULL) {
        return;
    }
    sCloseSession(session);
}
