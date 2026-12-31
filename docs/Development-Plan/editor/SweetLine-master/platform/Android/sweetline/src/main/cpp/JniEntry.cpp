#include <jni.h>
#include "JEngine.hpp"

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* java_vm, void*) {
  sweetline_jni::globalJavaVm() = java_vm;
  JNIEnv* env = nullptr;
  if (java_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || env == nullptr) {
    return JNI_ERR;
  }
  sweetline_jni::CancelTokenJni::registerMethods(env);
  sweetline_jni::DocumentJni::registerMethods(env);
  sweetline_jni::EngineJni::registerMethods(env);
  sweetline_jni::AnalyzerJni::registerMethods(env);
  sweetline_jni::DocumentAnalyzerJni::registerMethods(env);
  return JNI_VERSION_1_6;
}
