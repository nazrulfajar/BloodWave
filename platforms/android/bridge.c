#include <jni.h>
#include <stdlib.h>
#include "bloodwave.h"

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

JNIEXPORT jint JNICALL
Java_com_nazrulfajar_bloodwave_Catalog_next(JNIEnv *env, jclass cls, jint index, jint count, jboolean repeat) {
    (void)env; (void)cls;
    uint64_t n = bw_next(index, count, repeat);
    return n < (uint64_t)count ? (jint)n : -1;
}
