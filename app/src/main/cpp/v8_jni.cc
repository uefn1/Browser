#include <jni.h>
#include <android/log.h>
#include <libplatform/libplatform.h>
#include <v8.h>

#include <atomic>
#include <chrono>\n#include <cstdint>\n#include <stdexcept>
#include <condition_variable>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

namespace {
constexpr char kTag[] = "BrowserV8";
std::once_flag g_v8_once;
std::unique_ptr<v8::Platform> g_platform;

struct Runtime {
    v8::ArrayBuffer::Allocator* allocator = nullptr;
    v8::Isolate* isolate = nullptr;
    v8::Global<v8::Context> context;
};

void InitializeV8() {
    std::call_once(g_v8_once, [] {
        v8::V8::InitializeICUDefaultLocation(nullptr);
        v8::V8::InitializeExternalStartupData(nullptr);
        g_platform = v8::platform::NewDefaultPlatform();
        v8::V8::InitializePlatform(g_platform.get());
        if (!v8::V8::Initialize()) throw std::runtime_error("V8 initialization failed");
    });
}

std::u16string ToUtf16(JNIEnv* env, jstring value) {
    if (!value) return {};
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (!chars) return {};
    jsize length = env->GetStringLength(value);
    std::u16string result(reinterpret_cast<const char16_t*>(chars),
                          reinterpret_cast<const char16_t*>(chars) + length);
    env->ReleaseStringChars(value, chars);
    return result;
}

jstring NewJavaString(JNIEnv* env, const std::u16string& value) {
    return env->NewString(reinterpret_cast<const jchar*>(value.data()),
                          static_cast<jsize>(value.size()));
}

jstring NewJavaAscii(JNIEnv* env, const std::string& value) {
    std::u16string text(value.begin(), value.end());
    return NewJavaString(env, text);
}

Runtime* FromHandle(jlong handle) {
    return reinterpret_cast<Runtime*>(static_cast<intptr_t>(handle));
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_uefn1_browser_engine_V8EngineAdapter_createRuntime(JNIEnv*, jobject) {
    try {
        InitializeV8();
        auto runtime = std::make_unique<Runtime>();
        runtime->allocator = v8::ArrayBuffer::Allocator::NewDefaultAllocator();
        v8::Isolate::CreateParams params;
        params.array_buffer_allocator = runtime->allocator;
        runtime->isolate = v8::Isolate::New(params);
        if (!runtime->isolate) throw std::runtime_error("V8 isolate creation failed");
        {
            v8::Isolate::Scope isolate_scope(runtime->isolate);
            v8::HandleScope handle_scope(runtime->isolate);
            auto context = v8::Context::New(runtime->isolate);
            runtime->context.Reset(runtime->isolate, context);
        }
        return static_cast<jlong>(reinterpret_cast<intptr_t>(runtime.release()));
    } catch (const std::exception& e) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "createRuntime: %s", e.what());
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_uefn1_browser_engine_V8EngineAdapter_evaluate(
        JNIEnv* env, jobject, jlong handle, jstring source, jlong timeout_ms) {
    Runtime* runtime = FromHandle(handle);
    if (!runtime || !runtime->isolate) return NewJavaAscii(env, "ERROR: invalid V8 runtime");
    const std::u16string code = ToUtf16(env, source);
    v8::Isolate* isolate = runtime->isolate;
    std::atomic<bool> finished{false};
    std::atomic<bool> timed_out{false};
    std::mutex mutex;
    std::condition_variable cv;
    std::thread watchdog;
    if (timeout_ms > 0) {
        watchdog = std::thread([&] {
            std::unique_lock<std::mutex> lock(mutex);
            if (!cv.wait_for(lock, std::chrono::milliseconds(timeout_ms),
                             [&] { return finished.load(); })) {
                timed_out.store(true);
                isolate->TerminateExecution();
            }
        });
    }

    std::string output;
    {
        v8::Isolate::Scope isolate_scope(isolate);
        v8::HandleScope handle_scope(isolate);
        auto context = runtime->context.Get(isolate);
        v8::Context::Scope context_scope(context);
        v8::TryCatch try_catch(isolate);
        auto text = v8::String::NewFromUtf8(isolate, code.c_str(),
                v8::NewStringType::kNormal, static_cast<int>(code.size()));
        if (text.IsEmpty()) {
            output = "ERROR: source conversion failed";
        } else {
            auto script = v8::Script::Compile(context, text.ToLocalChecked());
            if (script.IsEmpty()) {
                v8::String::Utf8Value message(isolate, try_catch.Exception());
                output = "ERROR: compile failed";
            } else {
                auto result = script.ToLocalChecked()->Run(context);
                if (result.IsEmpty()) {
                    v8::String::Utf8Value message(isolate, try_catch.Exception());
                    output = "ERROR: execution failed";
                } else {
                    v8::String::Utf8Value value(isolate, result.ToLocalChecked());
                    output = *value ? *value : "";
                }
            }
        }
    }
    finished.store(true);
    cv.notify_all();
    if (watchdog.joinable()) watchdog.join();
    if (timed_out.load()) {
        isolate->CancelTerminateExecution();
        return NewJavaAscii(env, "TIMEOUT: JavaScript execution deadline exceeded");
    }
    return NewJavaString(env, output);
}

extern "C" JNIEXPORT void JNICALL
Java_com_uefn1_browser_engine_V8EngineAdapter_destroyRuntime(JNIEnv*, jobject, jlong handle) {
    Runtime* runtime = FromHandle(handle);
    if (!runtime) return;
    runtime->context.Reset();
    if (runtime->isolate) runtime->isolate->Dispose();
    delete runtime->allocator;
    delete runtime;
}
