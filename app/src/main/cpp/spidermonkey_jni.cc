#include <jni.h>
#include <android/log.h>
#include <jsapi.h>
#include <js/CharacterEncoding.h>
#include <js/CompilationAndEvaluation.h>
#include <js/Context.h>
#include <js/GlobalObject.h>
#include <js/Initialization.h>
#include <js/Interrupt.h>
#include <js/Realm.h>
#include <js/SourceText.h>
#include <js/String.h>
#include <js/Conversions.h>

#include <chrono>
#include <condition_variable>
#include <mutex>
#include <cstdint>
#include <string>
#include <thread>

namespace {
constexpr char kTag[] = "BrowserSpiderMonkey";
constexpr size_t kMaxRuntimeBytes = 64u * 1024u * 1024u;
const JSClass kGlobalClass = {
    "BrowserGlobal", JSCLASS_GLOBAL_FLAGS, &JS::DefaultGlobalClassOps
};
struct Runtime {
    JSContext* context = nullptr;
    JSObject* global = nullptr;
};
struct Deadline {
    std::chrono::steady_clock::time_point at;
    bool timedOut = false;
};
bool InterruptCallback(JSContext* cx) {
    auto* deadline = static_cast<Deadline*>(JS_GetContextPrivate(cx));
    if (!deadline) return true;
    if (std::chrono::steady_clock::now() < deadline->at) return true;
    deadline->timedOut = true;
    return false;
}
std::u16string ReadJavaString(JNIEnv* env, jstring value) {
    if (!value) return {};
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (!chars) return {};
    jsize length = env->GetStringLength(value);
    std::u16string result(reinterpret_cast<const char16_t*>(chars),
                          reinterpret_cast<const char16_t*>(chars) + length);
    env->ReleaseStringChars(value, chars);
    return result;
}
jstring ToJavaString(JNIEnv* env, const char* text) {
    std::u16string value;
    while (*text) value.push_back(static_cast<char16_t>(*text++));
    return env->NewString(reinterpret_cast<const jchar*>(value.data()),
                          static_cast<jsize>(value.size()));
}
jstring ToJavaString(JNIEnv* env, const std::string& text) {
    std::u16string value;
    for (size_t i = 0; i < text.size();) {
        uint32_t cp = static_cast<unsigned char>(text[i++]);
        if (cp >= 0xF0 && i + 2 < text.size()) {
            uint32_t b2 = static_cast<unsigned char>(text[i++]);
            uint32_t b3 = static_cast<unsigned char>(text[i++]);
            uint32_t b4 = static_cast<unsigned char>(text[i++]);
            cp = ((cp & 7) << 18) | ((b2 & 63) << 12) | ((b3 & 63) << 6) | (b4 & 63);
        } else if (cp >= 0xE0 && i + 1 < text.size()) {
            uint32_t b2 = static_cast<unsigned char>(text[i++]);
            uint32_t b3 = static_cast<unsigned char>(text[i++]);
            cp = ((cp & 15) << 12) | ((b2 & 63) << 6) | (b3 & 63);
        } else if (cp >= 0xC0 && i < text.size()) {
            uint32_t b2 = static_cast<unsigned char>(text[i++]);
            cp = ((cp & 31) << 6) | (b2 & 63);
        }
        if (cp <= 0xFFFF) value.push_back(static_cast<char16_t>(cp));
        else {
            cp -= 0x10000;
            value.push_back(static_cast<char16_t>(0xD800 + (cp >> 10)));
            value.push_back(static_cast<char16_t>(0xDC00 + (cp & 1023)));
        }
    }
    return env->NewString(reinterpret_cast<const jchar*>(value.data()),
                          static_cast<jsize>(value.size()));
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_uefn1_browser_engine_SpiderMonkeyEngineAdapter_createRuntime(JNIEnv* env, jobject) {
    if (!JS_IsInitialized() && !JS_Init()) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "JS_Init failed");
        return 0;
    }
    Runtime* runtime = new Runtime();
    runtime->context = JS_NewContext(kMaxRuntimeBytes);
    if (!runtime->context) { delete runtime; return 0; }
    if (!JS::InitSelfHostedCode(runtime->context)) {
        JS_DestroyContext(runtime->context); delete runtime; return 0;
    }
    JS::RealmOptions options;
    runtime->global = JS_NewGlobalObject(runtime->context, &kGlobalClass, nullptr,
            JS::FireOnNewGlobalHook, options);
    if (!runtime->global) {
        JS_DestroyContext(runtime->context); delete runtime; return 0;
    }
    {
        JSAutoRealm realm(runtime->context, runtime->global);
        if (!JS::InitRealmStandardClasses(runtime->context)) {
            JS_DestroyContext(runtime->context); delete runtime; return 0;
        }
    }
    JS_SetContextPrivate(runtime->context, nullptr);
    if (!JS_AddInterruptCallback(runtime->context, InterruptCallback)) {
        JS_DestroyContext(runtime->context); delete runtime; return 0;
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(runtime));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_uefn1_browser_engine_SpiderMonkeyEngineAdapter_evaluate(
        JNIEnv* env, jobject, jlong handle, jstring source, jlong timeoutMs) {
    auto* runtime = reinterpret_cast<Runtime*>(static_cast<intptr_t>(handle));
    if (!runtime || !runtime->context || !runtime->global)
        return ToJavaString(env, "ERROR: invalid SpiderMonkey runtime");
    JSContext* cx = runtime->context;
    const std::u16string code = ReadJavaString(env, source);
    Deadline deadline{std::chrono::steady_clock::now() +
            std::chrono::milliseconds(timeoutMs > 0 ? timeoutMs : 30000), false};
    JS_SetContextPrivate(cx, &deadline);
    std::mutex watchdogMutex;
    std::condition_variable watchdogCv;
    bool finished = false;
    std::thread watchdog;
    if (timeoutMs > 0) {
        watchdog = std::thread([&] {
            std::unique_lock<std::mutex> lock(watchdogMutex);
            if (!watchdogCv.wait_for(lock, std::chrono::milliseconds(timeoutMs),
                    [&] { return finished; })) {
                JS_RequestInterruptCallback(cx);
            }
        });
    }
    std::string output;
    bool ok = false;
    {
        JSAutoRealm realm(cx, runtime->global);
        JS::CompileOptions options(cx);
        options.setFileAndLine("browser://script", 1);
        JS::SourceText<char16_t> sourceText;
        if (sourceText.init(cx, reinterpret_cast<const char16_t*>(code.data()),
                code.size(), JS::SourceOwnership::Borrowed)) {
            JS::RootedValue result(cx);
            ok = JS::Evaluate(cx, options, sourceText, &result);
            if (ok) {
                JS::RootedString value(cx, JS::ToString(cx, result));
                if (value) {
                    JS::UniqueChars utf8 = JS_EncodeStringToUTF8(cx, value);
                    if (utf8) output.assign(utf8.get());
                    else ok = false;
                } else ok = false;
            }
        }
    }
    {
        std::lock_guard<std::mutex> lock(watchdogMutex);
        finished = true;
    }
    watchdogCv.notify_all();
    if (watchdog.joinable()) watchdog.join();
    const bool timedOut = deadline.timedOut;
    JS_SetContextPrivate(cx, nullptr);
    JS_ResetInterruptCallback(cx, true);
    if (timedOut) return ToJavaString(env, "TIMEOUT: SpiderMonkey execution deadline exceeded");
    if (!ok) return ToJavaString(env, "ERROR: SpiderMonkey JavaScript evaluation failed");
    return ToJavaString(env, output);
}

extern "C" JNIEXPORT void JNICALL
Java_com_uefn1_browser_engine_SpiderMonkeyEngineAdapter_destroyRuntime(
        JNIEnv*, jobject, jlong handle) {
    auto* runtime = reinterpret_cast<Runtime*>(static_cast<intptr_t>(handle));
    if (!runtime) return;
    if (runtime->context) {
        JS_SetContextPrivate(runtime->context, nullptr);
        JS_DestroyContext(runtime->context);
    }
    delete runtime;
}
