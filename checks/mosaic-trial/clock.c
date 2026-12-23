// SPDX-License-Identifier: Apache-2.0
// Offline experiment. One shell marker and one line of observations per invocation.
#include <android/log.h>
#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

static int64_t ns(clockid_t clock) {
    struct timespec value;
    if (clock_gettime(clock, &value) || value.tv_sec < 0 ||
        value.tv_sec > (INT64_MAX - value.tv_nsec) / INT64_C(1000000000)) exit(3);
    return (int64_t)value.tv_sec * INT64_C(1000000000) + value.tv_nsec;
}

static int valid(const char *arg) {
    const char *id = !strncmp(arg, "begin-", 6) ? arg + 6 :
                     !strncmp(arg, "end-", 4) ? arg + 4 : NULL;
    if (!id || !*id || *id == '-' || *id == '_') return 0;
    const char *sep = strrchr(id, '-');
    if (!sep || sep - id > 64 || strlen(sep + 1) != 32) return 0;
    return strspn(id, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_") == strlen(id)
        && strspn(sep + 1, "0123456789abcdef") == 32;
}

int main(int argc, char **argv) {
    if (argc != 2 || !valid(argv[1]) || getuid() != 2000) return 2;
    long ticks = sysconf(_SC_CLK_TCK);
    if (ticks <= 0) return 3;
    int64_t m0 = ns(CLOCK_MONOTONIC);
    int64_t b0 = ns(CLOCK_BOOTTIME);
    int64_t r0 = ns(CLOCK_REALTIME);
    if (__android_log_write(ANDROID_LOG_INFO, "ParchmentCheck", argv[1]) != 1) return 4;
    int64_t r1 = ns(CLOCK_REALTIME);
    int64_t b1 = ns(CLOCK_BOOTTIME);
    int64_t m1 = ns(CLOCK_MONOTONIC);
    if (m1 < m0 || b1 < b0 || r1 < r0) return 5;
    if (printf("%s %d %ld %" PRId64 " %" PRId64 " %" PRId64 " %" PRId64 " %" PRId64 " %" PRId64 "\n",
               argv[1], getpid(), ticks, m0, b0, r0, r1, b1, m1) < 0 || fflush(stdout)) return 6;
    return 0;
}
