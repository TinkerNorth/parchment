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

enum {
    ADPF_MAX_SLOTS = 64
};

enum {
    RESULT_OK = 0,
    RESULT_UNAVAILABLE = -1,
    RESULT_INVALID_HANDLE = -2,
    RESULT_RATE_LIMITED = -3,
    RESULT_NOT_SUPPORTED = -4,
    RESULT_PIPE = -5,
    RESULT_INVALID_ARG = -6,
    RESULT_UNKNOWN = -7,
    RESULT_PERMISSION_DENIED = -8
};

enum {
    REASON_TOUCH_DOWN = 0,
    REASON_FLING_START = 1,
    REASON_PROGRAMMATIC_JUMP = 2,
    REASON_GPU_BURST = 3
};

typedef struct {
    APerformanceHintSession *session;
    uint32_t generation;
    uint32_t in_flight;
    bool active;
    bool closing;
} AdpfSlot;

_Static_assert(sizeof(GetManagerFn) == sizeof(void *), "dlsym requires function/data pointer parity");
_Static_assert(sizeof(CreateSessionFn) == sizeof(void *), "dlsym requires function/data pointer parity");
_Static_assert(sizeof(CloseSessionFn) == sizeof(void *), "dlsym requires function/data pointer parity");
_Static_assert(
        sizeof(NotifyWorkloadIncreaseFn) == sizeof(void *),
        "dlsym requires function/data pointer parity");
_Static_assert(sizeof(pid_t) <= sizeof(int32_t), "pid_t must fit in int32_t");
_Static_assert(sizeof(jlong) == sizeof(uint64_t), "jlong must match uint64_t width");
_Static_assert(ADPF_MAX_SLOTS > 0 && ADPF_MAX_SLOTS < UINT32_MAX, "slot count must fit in uint32_t");

// All static state stays zero-initialized in .bss so 16 KB ELF alignment adds 0 B on disk.
static pthread_once_t sResolveOnce = PTHREAD_ONCE_INIT;
static void *sLibAndroidHandle = NULL;
static GetManagerFn sGetManager = NULL;
static CreateSessionFn sCreateSession = NULL;
static CloseSessionFn sCloseSession = NULL;
static NotifyWorkloadIncreaseFn sNotifyWorkloadIncrease = NULL;
static bool sSupported = false;

static pthread_mutex_t sTableLock = PTHREAD_MUTEX_INITIALIZER;
static AdpfSlot sSlots[ADPF_MAX_SLOTS];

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

static jlong packHandle(uint32_t idx, uint32_t generation) {
    const uint64_t bits = ((uint64_t)generation << 32) | (uint64_t)(idx + 1u);
    jlong handle = 0;
    memcpy(&handle, &bits, sizeof(handle));
    return handle;
}

static bool unpackHandle(jlong sessionHandle, uint32_t *outIdx, uint32_t *outGen) {
    uint64_t bits = 0;
    memcpy(&bits, &sessionHandle, sizeof(bits));
    const uint32_t low = (uint32_t)(bits & 0xFFFFFFFFu);
    const uint32_t gen = (uint32_t)(bits >> 32);
    if (gen == 0u || low == 0u || low > (uint32_t)ADPF_MAX_SLOTS) {
        return false;
    }
    *outIdx = low - 1u;
    *outGen = gen;
    return true;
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
            return RESULT_NOT_SUPPORTED;
        case EPERM:
            return RESULT_PERMISSION_DENIED;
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

    jlong handle = 0;
    if (pthread_mutex_lock(&sTableLock) == 0) {
        for (uint32_t idx = 0u; idx < (uint32_t)ADPF_MAX_SLOTS; idx++) {
            AdpfSlot *slot = &sSlots[idx];
            if (!slot->active && !slot->closing && slot->in_flight == 0u) {
                uint32_t nextGen = slot->generation + 1u;
                if (nextGen == 0u) {
                    nextGen = 1u;
                }
                slot->session = session;
                slot->generation = nextGen;
                slot->in_flight = 0u;
                slot->active = true;
                slot->closing = false;
                handle = packHandle(idx, nextGen);
                break;
            }
        }
        (void)pthread_mutex_unlock(&sTableLock);
    }

    if (handle == 0) {
        sCloseSession(session);
        return 0;
    }
    return handle;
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
    if (sessionHandle == 0) {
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

    uint32_t idx = 0u;
    uint32_t gen = 0u;
    if (!unpackHandle(sessionHandle, &idx, &gen)) {
        return RESULT_INVALID_HANDLE;
    }

    APerformanceHintSession *session = NULL;
    if (pthread_mutex_lock(&sTableLock) != 0) {
        return RESULT_UNAVAILABLE;
    }
    AdpfSlot *slot = &sSlots[idx];
    if (slot->active
            && slot->generation == gen
            && slot->session != NULL
            && slot->in_flight < UINT32_MAX) {
        slot->in_flight++;
        session = slot->session;
    }
    (void)pthread_mutex_unlock(&sTableLock);

    if (session == NULL) {
        return RESULT_INVALID_HANDLE;
    }

    const int status = sNotifyWorkloadIncrease(session, notifyCpu, notifyGpu, debugName);

    APerformanceHintSession *toClose = NULL;
    if (pthread_mutex_lock(&sTableLock) == 0) {
        if (slot->in_flight > 0u) {
            slot->in_flight--;
        }
        if (slot->closing && slot->in_flight == 0u) {
            toClose = slot->session;
            slot->session = NULL;
            slot->closing = false;
        }
        (void)pthread_mutex_unlock(&sTableLock);
    }

    if (toClose != NULL) {
        sCloseSession(toClose);
    }
    return mapStatus(status);
}

JNIEXPORT void JNICALL
Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession(
        JNIEnv *env, jclass clazz, jlong sessionHandle) {
    (void)env;
    (void)clazz;
    if (!ensureResolved() || sessionHandle == 0) {
        return;
    }

    uint32_t idx = 0u;
    uint32_t gen = 0u;
    if (!unpackHandle(sessionHandle, &idx, &gen)) {
        return;
    }

    APerformanceHintSession *toClose = NULL;
    if (pthread_mutex_lock(&sTableLock) == 0) {
        AdpfSlot *slot = &sSlots[idx];
        if (slot->active && slot->generation == gen) {
            slot->active = false;
            if (slot->in_flight == 0u) {
                toClose = slot->session;
                slot->session = NULL;
            } else {
                slot->closing = true;
            }
        }
        (void)pthread_mutex_unlock(&sTableLock);
    }

    if (toClose != NULL) {
        sCloseSession(toClose);
    }
}
