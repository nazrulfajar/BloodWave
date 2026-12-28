#include <jni.h>
#include <stdlib.h>
#include "bloodwave.h"

static void throw_io(JNIEnv *env, const char *message) {
    jclass type = (*env)->FindClass(env, "java/io/IOException");
    if (type) (*env)->ThrowNew(env, type, message);
}

// Register only the optional renderer. Catalog and audio remain available if
// this device cannot create a BloodView.
JNIEXPORT jboolean JNICALL
Java_com_nazrulfajar_bloodwave_WaveControls_registerView(JNIEnv *env, jclass cls) {
    (void)cls;
    JavaVM *vm = NULL;
    if ((*env)->GetJavaVM(env, &vm) != JNI_OK) return JNI_FALSE;
    return bw_register_view((uint64_t)(uintptr_t)vm) == JNI_VERSION_1_6;
}

JNIEXPORT jbyteArray JNICALL
Java_com_nazrulfajar_bloodwave_Catalog_transform(JNIEnv *env, jclass cls, jint op, jbyteArray input) {
    (void)cls;
    if (!input) return NULL;
    jsize size = (*env)->GetArrayLength(env, input);
    jbyte *data = (*env)->GetByteArrayElements(env, input, NULL);
    if (!data) return NULL;
    const size_t cap = 1024 * 1024;
    uint8_t *out = malloc(cap);
    uint64_t n = out ? bw_mobile(op, (const uint8_t *)data, size, out, cap) : 0;
    (*env)->ReleaseByteArrayElements(env, input, data, JNI_ABORT);
    jbyteArray result = NULL;
    if (n && n <= cap) {
        result = (*env)->NewByteArray(env, (jsize)n);
        if (result) (*env)->SetByteArrayRegion(env, result, 0, (jsize)n, (const jbyte *)out);
    }
    free(out);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_com_nazrulfajar_bloodwave_Catalog_api(JNIEnv *env, jclass cls, jbyteArray input) {
    (void)cls;
    if (!input) {
        throw_io(env, "Missing Blood API input");
        return NULL;
    }
    jsize size = (*env)->GetArrayLength(env, input);
    jbyte *data = (*env)->GetByteArrayElements(env, input, NULL);
    if (!data) {
        throw_io(env, "Cannot read Blood API input");
        return NULL;
    }
    const size_t limit = 8u * 1024u * 1024u;
    size_t cap = 1024u * 1024u;
    uint8_t *out = NULL;
    uint64_t n = 0;
    for (;;) {
        uint8_t *next = malloc(cap);
        if (!next) {
            free(out);
            (*env)->ReleaseByteArrayElements(env, input, data, JNI_ABORT);
            throw_io(env, "Out of memory for Blood API output");
            return NULL;
        }
        free(out);
        out = next;
        n = bw_api((const uint8_t *)data, (size_t)size, out, cap);
        if (n <= cap) break;
        if (n > limit) {
            free(out);
            (*env)->ReleaseByteArrayElements(env, input, data, JNI_ABORT);
            throw_io(env, "Blood API response exceeds 8 MiB limit");
            return NULL;
        }
        size_t grown = cap > limit / 2 ? limit : cap * 2;
        if (n > grown) grown = (size_t)n;
        if (grown > limit) grown = limit;
        cap = grown;
    }
    (*env)->ReleaseByteArrayElements(env, input, data, JNI_ABORT);
    jbyteArray result = NULL;
    if (n == 0) {
        throw_io(env, "Blood API returned an empty response");
    } else {
        result = (*env)->NewByteArray(env, (jsize)n);
        if (result) (*env)->SetByteArrayRegion(env, result, 0, (jsize)n, (const jbyte *)out);
        else throw_io(env, "Cannot allocate Blood API result");
    }
    free(out);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_nazrulfajar_bloodwave_Catalog_next(JNIEnv *env, jclass cls, jint index, jint count, jboolean repeat) {
    (void)env; (void)cls;
    uint64_t n = bw_next(index, count, repeat);
    return n < (uint64_t)count ? (jint)n : -1;
}
