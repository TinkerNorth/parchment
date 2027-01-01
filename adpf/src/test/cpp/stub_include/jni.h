// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
// Minimal host JNI stub header used only when compiling parchment_adpf_host_test.c.

#ifndef PARCHMENT_TEST_STUB_JNI_H_
#define PARCHMENT_TEST_STUB_JNI_H_

#include <stdint.h>

typedef uint8_t jboolean;
typedef int32_t jint;
typedef int64_t jlong;

#define JNI_FALSE 0
#define JNI_TRUE 1

#define JNIEXPORT
#define JNICALL

typedef struct JNIEnv_ JNIEnv;
typedef void *jclass;

#endif /* PARCHMENT_TEST_STUB_JNI_H_ */
