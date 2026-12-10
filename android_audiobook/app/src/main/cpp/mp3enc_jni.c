// Minimal JNI bridge to LAME (LGPL) for mono float PCM -> MP3.
#include <jni.h>
#include <stdlib.h>
#include "lame.h"

JNIEXPORT jlong JNICALL
Java_com_audiobook_reader_export_Mp3Encoder_nativeInit(JNIEnv *env, jclass cls, jint sampleRate, jint kbps, jint quality) {
    lame_global_flags *gf = lame_init();
    if (!gf) return 0;
    lame_set_in_samplerate(gf, sampleRate);
    lame_set_out_samplerate(gf, sampleRate);
    lame_set_num_channels(gf, 1);
    lame_set_mode(gf, MONO);
    lame_set_brate(gf, kbps);
    lame_set_quality(gf, quality); // 2 = high, 5 = good/fast
    lame_set_write_id3tag_automatic(gf, 0);
    if (lame_init_params(gf) < 0) { lame_close(gf); return 0; }
    return (jlong) (intptr_t) gf;
}

JNIEXPORT jbyteArray JNICALL
Java_com_audiobook_reader_export_Mp3Encoder_nativeEncode(JNIEnv *env, jclass cls, jlong ptr, jfloatArray pcm, jint n) {
    lame_global_flags *gf = (lame_global_flags *) (intptr_t) ptr;
    int cap = (int) (1.25 * n + 7200);
    unsigned char *out = malloc(cap);
    jfloat *in = (*env)->GetFloatArrayElements(env, pcm, NULL);
    int bytes = lame_encode_buffer_ieee_float(gf, in, in, n, out, cap);
    (*env)->ReleaseFloatArrayElements(env, pcm, in, JNI_ABORT);
    if (bytes < 0) { free(out); return NULL; }
    jbyteArray r = (*env)->NewByteArray(env, bytes);
    (*env)->SetByteArrayRegion(env, r, 0, bytes, (const jbyte *) out);
    free(out);
    return r;
}

JNIEXPORT jbyteArray JNICALL
Java_com_audiobook_reader_export_Mp3Encoder_nativeFlush(JNIEnv *env, jclass cls, jlong ptr) {
    lame_global_flags *gf = (lame_global_flags *) (intptr_t) ptr;
    unsigned char out[7200];
    int bytes = lame_encode_flush(gf, out, sizeof(out));
    if (bytes < 0) bytes = 0;
    jbyteArray r = (*env)->NewByteArray(env, bytes);
    (*env)->SetByteArrayRegion(env, r, 0, bytes, (const jbyte *) out);
    return r;
}

JNIEXPORT void JNICALL
Java_com_audiobook_reader_export_Mp3Encoder_nativeClose(JNIEnv *env, jclass cls, jlong ptr) {
    lame_close((lame_global_flags *) (intptr_t) ptr);
}
