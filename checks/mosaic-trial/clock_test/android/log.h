// SPDX-License-Identifier: Apache-2.0
// Host fixture. Only the test build adds this directory to the include path.
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#ifndef CLOCK_BOOTTIME
#define CLOCK_BOOTTIME ((clockid_t)99)
#endif

static int fault(const char *name) {
    const char *selected = getenv("FAULT");
    return selected && !strcmp(selected, name);
}

#define getuid() (fault("root") ? 0 : fault("app") ? 10209 : 2000)
#define getpid() 1234
#define sysconf(name) ((name) != _SC_CLK_TCK || fault("sysconf") ? -1L : fault("ticks") ? 0L : 100L)
#define printf(...) (fault("print") ? -1 : printf(__VA_ARGS__))
#define fflush(file) (fault("flush") ? EOF : fflush(file))

static int step;

#define clock_gettime sample_time
static int sample_time(clockid_t clock, struct timespec *value) {
    const clockid_t order[] = {CLOCK_MONOTONIC, CLOCK_BOOTTIME, CLOCK_REALTIME,
                               CLOCK_REALTIME, CLOCK_BOOTTIME, CLOCK_MONOTONIC};
    const time_t seconds[] = {1, 2, 3, 3, 2, 1};
    const char *regress[] = {"", "", "", "wall", "boot", "mono"};
    if (step >= 6 || order[step] != clock) abort();
    value->tv_sec = seconds[step];
    value->tv_nsec = step + 1;
    if (step >= 3 && fault(regress[step])) value->tv_nsec = 0;
    if (fault("equal")) value->tv_nsec = 1;
    if (fault("negative")) value->tv_sec = -1;
    if (fault("limit") || fault("overflow")) {
        value->tv_sec = 9223372036LL;
        value->tv_nsec = fault("overflow") ? 854775808 : 854775807;
    }
    ++step;
    return fault("read") || (step == 4 && fault("post")) ? -1 : 0;
}

#define ANDROID_LOG_INFO 4
static int __android_log_write(int priority, const char *tag, const char *label) {
    if (step != 3) abort();
    fprintf(stderr, "%d %s %s\n", priority, tag, label);
    if (fault("denied")) return -EPERM;
    if (fault("dropped")) return 0;
    return fault("unexpected") ? 2 : 1;
}
