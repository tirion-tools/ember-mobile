/* Thin JNI bridge from com.tirion.ember.EmberNative to pure-Rust libember (ember.h).
 * Every method returns either a Java String or a String[2..3] tuple {result, [extra], error}.
 */
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>

#include "ember.h"

static jstring make_jstr_and_free(JNIEnv* env, char* s) {
  if (!s) return NULL;
  jstring out = (*env)->NewStringUTF(env, s);
  ember_string_free(s);
  return out;
}

static jobjectArray make_str_pair(JNIEnv* env, char* ok_val, char* err_val) {
  jclass str_cls = (*env)->FindClass(env, "java/lang/String");
  if (!str_cls) {
    if (ok_val) ember_string_free(ok_val);
    if (err_val) ember_string_free(err_val);
    return NULL;
  }
  jobjectArray arr = (*env)->NewObjectArray(env, 2, str_cls, NULL);
  if (arr) {
    jstring j0 = make_jstr_and_free(env, ok_val);
    jstring j1 = make_jstr_and_free(env, err_val);
    if (j0) {
      (*env)->SetObjectArrayElement(env, arr, 0, j0);
      (*env)->DeleteLocalRef(env, j0);
    }
    if (j1) {
      (*env)->SetObjectArrayElement(env, arr, 1, j1);
      (*env)->DeleteLocalRef(env, j1);
    }
  } else {
    if (ok_val) ember_string_free(ok_val);
    if (err_val) ember_string_free(err_val);
  }
  (*env)->DeleteLocalRef(env, str_cls);
  return arr;
}

JNIEXPORT jstring JNICALL
Java_com_tirion_ember_EmberNative_defaultRelayUrl(JNIEnv* env, jclass clazz) {
  (void)clazz;
  const char* url = ember_default_relay_url();
  return (*env)->NewStringUTF(env, url ? url : "https://ember.tirion.tools");
}

JNIEXPORT jstring JNICALL
Java_com_tirion_ember_EmberNative_sanitizeTitle(JNIEnv* env, jclass clazz, jstring jraw) {
  (void)clazz;
  if (!jraw) return (*env)->NewStringUTF(env, "");
  const char* raw = (*env)->GetStringUTFChars(env, jraw, NULL);
  if (!raw) return (*env)->NewStringUTF(env, "");
  char* out = ember_sanitize_title(raw);
  (*env)->ReleaseStringUTFChars(env, jraw, raw);
  return out ? make_jstr_and_free(env, out) : (*env)->NewStringUTF(env, "");
}

JNIEXPORT jobjectArray JNICALL
Java_com_tirion_ember_EmberNative_decodePairingCode(JNIEnv* env, jclass clazz, jstring jcode) {
  (void)clazz;
  if (!jcode) return make_str_pair(env, NULL, NULL);
  const char* code = (*env)->GetStringUTFChars(env, jcode, NULL);
  if (!code) return make_str_pair(env, NULL, NULL);
  char* err = NULL;
  char* json = ember_decode_pairing_code_json(code, &err);
  (*env)->ReleaseStringUTFChars(env, jcode, code);
  return make_str_pair(env, json, err);
}

JNIEXPORT jobjectArray JNICALL
Java_com_tirion_ember_EmberNative_deriveMailboxId(JNIEnv* env, jclass clazz, jstring jkey,
                                                  jstring jdeviceId, jboolean jlegacy) {
  (void)clazz;
  if (!jkey || !jdeviceId) return make_str_pair(env, NULL, NULL);
  const char* key = (*env)->GetStringUTFChars(env, jkey, NULL);
  const char* dev = (*env)->GetStringUTFChars(env, jdeviceId, NULL);
  char* err = NULL;
  char* id = (key && dev) ? ember_derive_mailbox_id(key, dev, jlegacy == JNI_TRUE, &err) : NULL;
  if (key) (*env)->ReleaseStringUTFChars(env, jkey, key);
  if (dev) (*env)->ReleaseStringUTFChars(env, jdeviceId, dev);
  return make_str_pair(env, id, err);
}

JNIEXPORT jobjectArray JNICALL
Java_com_tirion_ember_EmberNative_derivePushToken(JNIEnv* env, jclass clazz, jstring jkey,
                                                  jstring jdeviceId) {
  (void)clazz;
  if (!jkey || !jdeviceId) return make_str_pair(env, NULL, NULL);
  const char* key = (*env)->GetStringUTFChars(env, jkey, NULL);
  const char* dev = (*env)->GetStringUTFChars(env, jdeviceId, NULL);
  char* err = NULL;
  char* tok = (key && dev) ? ember_derive_push_token(key, dev, &err) : NULL;
  if (key) (*env)->ReleaseStringUTFChars(env, jkey, key);
  if (dev) (*env)->ReleaseStringUTFChars(env, jdeviceId, dev);
  return make_str_pair(env, tok, err);
}

JNIEXPORT jobjectArray JNICALL
Java_com_tirion_ember_EmberNative_relayBoxUrl(JNIEnv* env, jclass clazz, jstring jrelayUrl,
                                              jstring jmailboxId) {
  (void)clazz;
  if (!jrelayUrl || !jmailboxId) return make_str_pair(env, NULL, NULL);
  const char* ru = (*env)->GetStringUTFChars(env, jrelayUrl, NULL);
  const char* mb = (*env)->GetStringUTFChars(env, jmailboxId, NULL);
  char* err = NULL;
  char* url = (ru && mb) ? ember_relay_box_url(ru, mb, &err) : NULL;
  if (ru) (*env)->ReleaseStringUTFChars(env, jrelayUrl, ru);
  if (mb) (*env)->ReleaseStringUTFChars(env, jmailboxId, mb);
  return make_str_pair(env, url, err);
}

JNIEXPORT jobjectArray JNICALL
Java_com_tirion_ember_EmberNative_evaluateMember(JNIEnv* env, jclass clazz, jstring jmemberJson,
                                                 jstring jenvelopeJson, jstring jfetchError,
                                                 jlong nowUnixSecs) {
  (void)clazz;
  jclass str_cls = (*env)->FindClass(env, "java/lang/String");
  if (!str_cls) return NULL;
  jobjectArray arr = (*env)->NewObjectArray(env, 3, str_cls, NULL);
  (*env)->DeleteLocalRef(env, str_cls);
  if (!arr || !jmemberJson) return arr;

  const char* mjson = (*env)->GetStringUTFChars(env, jmemberJson, NULL);
  const char* ejson = jenvelopeJson ? (*env)->GetStringUTFChars(env, jenvelopeJson, NULL) : NULL;
  const char* ferr = jfetchError ? (*env)->GetStringUTFChars(env, jfetchError, NULL) : NULL;

  char* updated = NULL;
  char* err = NULL;
  char* view = mjson ? ember_evaluate_member_json(mjson, ejson, ferr, (uint64_t)(nowUnixSecs > 0 ? nowUnixSecs : 0),
                                                  &updated, &err)
                     : NULL;

  if (mjson) (*env)->ReleaseStringUTFChars(env, jmemberJson, mjson);
  if (ejson) (*env)->ReleaseStringUTFChars(env, jenvelopeJson, ejson);
  if (ferr) (*env)->ReleaseStringUTFChars(env, jfetchError, ferr);

  jstring j0 = make_jstr_and_free(env, view);
  jstring j1 = make_jstr_and_free(env, updated);
  jstring j2 = make_jstr_and_free(env, err);
  if (j0) {
    (*env)->SetObjectArrayElement(env, arr, 0, j0);
    (*env)->DeleteLocalRef(env, j0);
  }
  if (j1) {
    (*env)->SetObjectArrayElement(env, arr, 1, j1);
    (*env)->DeleteLocalRef(env, j1);
  }
  if (j2) {
    (*env)->SetObjectArrayElement(env, arr, 2, j2);
    (*env)->DeleteLocalRef(env, j2);
  }
  return arr;
}
