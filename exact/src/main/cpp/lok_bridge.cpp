// The bridge between app.folio.exact.edit.LokBridge and the C table of LibreOfficeKit. It adds what the JNI functions
// inside the library lack (keyboard composition, load options, slides) and passes every string as UTF-8 bytes, because
// the ready ones cut Cyrillic on paste and fail on emoji.
//
// All functions are called from one thread, "lok". The engine calls back from its own threads.

#include <android/log.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include <string>

#define LOK_USE_UNSTABLE_API
#include "LibreOfficeKit/LibreOfficeKit.h"
#include "LibreOfficeKit/LibreOfficeKitEnums.h"

#define LOG(...) __android_log_print(ANDROID_LOG_WARN, "FolioLok", __VA_ARGS__)

namespace {

JavaVM* vm = nullptr;
jclass bridge = nullptr;
jmethodID onEvent = nullptr;
pthread_key_t attached;

LibreOfficeKit* office(jlong handle) { return reinterpret_cast<LibreOfficeKit*>(handle); }
LibreOfficeKitDocument* document(jlong handle) { return reinterpret_cast<LibreOfficeKitDocument*>(handle); }

/** The bytes of a Java array as a C string; a null array gives a null pointer. */
class Text {
public:
    Text(JNIEnv* env, jbyteArray bytes) : present(bytes != nullptr) {
        if (!present) return;
        value.resize(env->GetArrayLength(bytes));
        env->GetByteArrayRegion(bytes, 0, static_cast<jsize>(value.size()), reinterpret_cast<jbyte*>(value.data()));
    }
    const char* get() const { return present ? value.c_str() : nullptr; }
    size_t size() const { return value.size(); }

private:
    bool present;
    std::string value;
};

jbyteArray toBytes(JNIEnv* env, const char* text) {
    if (text == nullptr) return nullptr;
    const jsize size = static_cast<jsize>(strlen(text));
    jbyteArray bytes = env->NewByteArray(size);
    if (bytes != nullptr) env->SetByteArrayRegion(bytes, 0, size, reinterpret_cast<const jbyte*>(text));
    return bytes;
}

/** Hands over a string the engine allocated with malloc. */
jbyteArray take(JNIEnv* env, char* text) {
    jbyteArray bytes = toBytes(env, text);
    free(text);
    return bytes;
}

JNIEnv* currentEnv() {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK) return env;
    // A thread of the engine: it stays attached until it ends.
    if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return nullptr;
    pthread_setspecific(attached, vm);
    return env;
}

/** [data] is the number of the document, 0 for the engine itself. */
void callback(int type, const char* payload, void* data) {
    JNIEnv* env = currentEnv();
    if (env == nullptr) return;
    jbyteArray bytes = toBytes(env, payload == nullptr ? "" : payload);
    if (bytes != nullptr) {
        env->CallStaticVoidMethod(bridge, onEvent, static_cast<jint>(reinterpret_cast<intptr_t>(data)),
                                  static_cast<jint>(type), bytes);
        env->DeleteLocalRef(bytes);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
    }
}

} // namespace

#define LOK(result, name) extern "C" JNIEXPORT result JNICALL Java_app_folio_exact_edit_LokBridge_##name

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* machine, void*) {
    vm = machine;
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass local = env->FindClass("app/folio/exact/edit/LokBridge");
    if (local == nullptr) return JNI_ERR;
    bridge = static_cast<jclass>(env->NewGlobalRef(local));
    onEvent = env->GetStaticMethodID(bridge, "onEvent", "(II[B)V");
    if (onEvent == nullptr) return JNI_ERR;
    pthread_key_create(&attached, [](void*) { vm->DetachCurrentThread(); });
    return JNI_VERSION_1_6;
}

/** The engine behind LibreOfficeKit.getLibreOfficeKitHandle(), or 0 when its tables are not of the pinned version. */
LOK(jlong, attach)(JNIEnv* env, jclass, jobject handle) {
    auto* lok = static_cast<LibreOfficeKit*>(env->GetDirectBufferAddress(handle));
    if (lok == nullptr || lok->pClass == nullptr) return 0;
    if (lok->pClass->nSize != sizeof(LibreOfficeKitClass)) {
        LOG("the engine's table has %zu bytes, expected %zu", lok->pClass->nSize, sizeof(LibreOfficeKitClass));
        return 0;
    }
    lok->pClass->setOptionalFeatures(lok, LOK_FEATURE_DOCUMENT_PASSWORD | LOK_FEATURE_DOCUMENT_PASSWORD_TO_MODIFY
                                              | LOK_FEATURE_PART_IN_INVALIDATION_CALLBACK);
    lok->pClass->registerCallback(lok, callback, nullptr);
    return reinterpret_cast<jlong>(lok);
}

LOK(jbyteArray, error)(JNIEnv* env, jclass, jlong handle) {
    return take(env, office(handle)->pClass->getError(office(handle)));
}

/** A null password gives up on the protected document. */
LOK(void, setPassword)(JNIEnv* env, jclass, jlong handle, jbyteArray url, jbyteArray password) {
    office(handle)->pClass->setDocumentPassword(office(handle), Text(env, url).get(), Text(env, password).get());
}

/** Returns 0 when the document cannot be loaded. */
LOK(jlong, load)(JNIEnv* env, jclass, jlong handle, jbyteArray url, jbyteArray options) {
    auto* doc = office(handle)->pClass->documentLoadWithOptions(office(handle), Text(env, url).get(),
                                                                Text(env, options).get());
    if (doc != nullptr && doc->pClass->nSize != sizeof(LibreOfficeKitDocumentClass)) {
        LOG("the document's table has %zu bytes, expected %zu", doc->pClass->nSize, sizeof(LibreOfficeKitDocumentClass));
        doc->pClass->destroy(doc);
        return 0;
    }
    return reinterpret_cast<jlong>(doc);
}

/** Events of the document come with [number] from now on. */
LOK(void, start)(JNIEnv* env, jclass, jlong handle, jint number, jbyteArray arguments) {
    auto* doc = document(handle);
    doc->pClass->initializeForRendering(doc, Text(env, arguments).get());
    doc->pClass->registerCallback(doc, callback, reinterpret_cast<void*>(static_cast<intptr_t>(number)));
}

LOK(void, destroy)(JNIEnv*, jclass, jlong handle) {
    auto* doc = document(handle);
    doc->pClass->registerCallback(doc, nullptr, nullptr);
    doc->pClass->destroy(doc);
}

LOK(jint, type)(JNIEnv*, jclass, jlong handle) { return document(handle)->pClass->getDocumentType(document(handle)); }

LOK(jint, view)(JNIEnv*, jclass, jlong handle) { return document(handle)->pClass->getView(document(handle)); }

LOK(void, setView)(JNIEnv*, jclass, jlong handle, jint view) {
    document(handle)->pClass->setView(document(handle), view);
}

LOK(jint, parts)(JNIEnv*, jclass, jlong handle) { return document(handle)->pClass->getParts(document(handle)); }

LOK(jint, part)(JNIEnv*, jclass, jlong handle) { return document(handle)->pClass->getPart(document(handle)); }

LOK(void, setPart)(JNIEnv*, jclass, jlong handle, jint part) {
    document(handle)->pClass->setPart(document(handle), part);
}

LOK(jbyteArray, partName)(JNIEnv* env, jclass, jlong handle, jint part) {
    return take(env, document(handle)->pClass->getPartName(document(handle), part));
}

/** JSON. */
LOK(jbyteArray, partInfo)(JNIEnv* env, jclass, jlong handle, jint part) {
    return take(env, document(handle)->pClass->getPartInfo(document(handle), part));
}

/** JSON about all slides: the only place where the speaker notes can be read without leaving the slide view. */
LOK(jbyteArray, presentationInfo)(JNIEnv* env, jclass, jlong handle) {
    return take(env, document(handle)->pClass->getPresentationInfo(document(handle)));
}

LOK(void, selectPart)(JNIEnv*, jclass, jlong handle, jint part, jboolean selected) {
    document(handle)->pClass->selectPart(document(handle), part, selected ? 1 : 0);
}

/** [after] is the part the selected ones will follow, -1 for the beginning. */
LOK(void, moveSelectedParts)(JNIEnv*, jclass, jlong handle, jint after) {
    document(handle)->pClass->moveSelectedParts(document(handle), after, false);
}

/** Takes a LibreOfficeKitPartMode (0 slides, 1 notes), but [editMode] and tiles count 0 slides, 2 notes. */
LOK(void, setPartMode)(JNIEnv*, jclass, jlong handle, jint mode) {
    document(handle)->pClass->setPartMode(document(handle), mode);
}

LOK(jint, editMode)(JNIEnv*, jclass, jlong handle) {
    return document(handle)->pClass->getEditMode(document(handle));
}

LOK(jbyteArray, pageRectangles)(JNIEnv* env, jclass, jlong handle) {
    return take(env, document(handle)->pClass->getPartPageRectangles(document(handle)));
}

/** Width and height packed into one number. */
LOK(jlong, size)(JNIEnv*, jclass, jlong handle) {
    long width = 0;
    long height = 0;
    document(handle)->pClass->getDocumentSize(document(handle), &width, &height);
    return static_cast<jlong>(width) << 32 | (static_cast<jlong>(height) & 0xffffffffLL);
}

/** Paints premultiplied RGBA into a direct buffer of width * height * 4 bytes. */
LOK(jboolean, paint)(JNIEnv* env, jclass, jlong handle, jobject buffer, jint part, jint mode, jint width, jint height,
                     jint x, jint y, jint areaWidth, jint areaHeight) {
    auto* pixels = static_cast<unsigned char*>(env->GetDirectBufferAddress(buffer));
    const size_t size = static_cast<size_t>(width) * height * 4;
    if (pixels == nullptr || static_cast<size_t>(env->GetDirectBufferCapacity(buffer)) < size) return JNI_FALSE;
    auto* doc = document(handle);
    memset(pixels, 0, size);
    doc->pClass->paintPartTile(doc, pixels, part, mode, width, height, x, y, areaWidth, areaHeight);
    if (doc->pClass->getTileMode(doc) == LOK_TILEMODE_BGRA) {
        for (size_t i = 0; i < size; i += 4) {
            const unsigned char blue = pixels[i];
            pixels[i] = pixels[i + 2];
            pixels[i + 2] = blue;
        }
    }
    return JNI_TRUE;
}

LOK(void, zoom)(JNIEnv*, jclass, jlong handle, jint pixels, jint twips) {
    document(handle)->pClass->setClientZoom(document(handle), pixels, pixels, twips, twips);
}

LOK(void, visibleArea)(JNIEnv*, jclass, jlong handle, jint x, jint y, jint width, jint height) {
    document(handle)->pClass->setClientVisibleArea(document(handle), x, y, width, height);
}

/** The key goes down and up. */
LOK(void, key)(JNIEnv*, jclass, jlong handle, jint character, jint code) {
    auto* doc = document(handle);
    doc->pClass->postKeyEvent(doc, LOK_KEYEVENT_KEYINPUT, character, code);
    doc->pClass->postKeyEvent(doc, LOK_KEYEVENT_KEYUP, character, code);
}

LOK(void, click)(JNIEnv*, jclass, jlong handle, jint x, jint y, jint count) {
    auto* doc = document(handle);
    constexpr int left = 1; // MOUSE_LEFT of vcl/event.hxx
    doc->pClass->postMouseEvent(doc, LOK_MOUSEEVENT_MOUSEBUTTONDOWN, x, y, count, left, 0);
    doc->pClass->postMouseEvent(doc, LOK_MOUSEEVENT_MOUSEBUTTONUP, x, y, count, left, 0);
}

/** The text under composition; [done] leaves it in the document. */
LOK(void, compose)(JNIEnv* env, jclass, jlong handle, jbyteArray text, jboolean done) {
    auto* doc = document(handle);
    doc->pClass->postWindowExtTextInputEvent(doc, 0, LOK_EXT_TEXTINPUT, Text(env, text).get());
    if (done) doc->pClass->postWindowExtTextInputEvent(doc, 0, LOK_EXT_TEXTINPUT_END, "");
}

LOK(void, deleteAround)(JNIEnv*, jclass, jlong handle, jint before, jint after) {
    document(handle)->pClass->removeTextContext(document(handle), 0, before, after);
}

/** 0 moves the start of the selection, 1 its end. */
LOK(void, selectText)(JNIEnv*, jclass, jlong handle, jint which, jint x, jint y) {
    document(handle)->pClass->setTextSelection(document(handle), which == 0 ? LOK_SETTEXTSELECTION_START
                                                                            : LOK_SETTEXTSELECTION_END, x, y);
}

/** 0 takes the selected object or its handle, 1 puts it down. */
LOK(void, dragObject)(JNIEnv*, jclass, jlong handle, jint which, jint x, jint y) {
    document(handle)->pClass->setGraphicSelection(
        document(handle), which == 0 ? LOK_SETGRAPHICSELECTION_START : LOK_SETGRAPHICSELECTION_END, x, y);
}

/** Text formats only: the engine returns a C string. */
LOK(jbyteArray, selected)(JNIEnv* env, jclass, jlong handle, jbyteArray mime) {
    char* used = nullptr;
    char* text = document(handle)->pClass->getTextSelection(document(handle), Text(env, mime).get(), &used);
    free(used);
    return take(env, text);
}

LOK(jboolean, paste)(JNIEnv* env, jclass, jlong handle, jbyteArray mime, jbyteArray data) {
    const Text bytes(env, data);
    return document(handle)->pClass->paste(document(handle), Text(env, mime).get(), bytes.get(), bytes.size());
}

/** The answer comes as LOK_CALLBACK_UNO_COMMAND_RESULT. */
LOK(void, command)(JNIEnv* env, jclass, jlong handle, jbyteArray name, jbyteArray arguments) {
    document(handle)->pClass->postUnoCommand(document(handle), Text(env, name).get(), Text(env, arguments).get(), true);
}

LOK(jbyteArray, values)(JNIEnv* env, jclass, jlong handle, jbyteArray command) {
    return take(env, document(handle)->pClass->getCommandValues(document(handle), Text(env, command).get()));
}

LOK(void, closeWindow)(JNIEnv*, jclass, jlong handle, jint window) {
    document(handle)->pClass->postWindow(document(handle), window, LOK_WINDOW_CLOSE, nullptr);
}

/** Do not trust the answer alone: the engine reports success for files it could not write. */
LOK(jboolean, save)(JNIEnv* env, jclass, jlong handle, jbyteArray url, jbyteArray format, jbyteArray options) {
    return document(handle)->pClass->saveAs(
               document(handle), Text(env, url).get(), Text(env, format).get(), Text(env, options).get()) != 0;
}
