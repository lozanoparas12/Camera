#include <jni.h>
#include <GLES3/gl3.h>
#include <android/native_window_jni.h>

extern "C" JNIEXPORT void JNICALL
Java_com_example_fakecamera_NativeBridge_start(JNIEnv* env, jobject thiz, jobject surface) {
    // GL -> ANativeWindow -> ImageReader
}