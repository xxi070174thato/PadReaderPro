#include <jni.h>

extern "C" JNIEXPORT jint JNICALL
Java_com_padreader_core_pdf_PdfiumNativeBridge_nativeGetPageCount(
    JNIEnv* env, jobject /* thiz */, jlong docPtr) {
    return 0;
}
