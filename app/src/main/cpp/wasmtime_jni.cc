#include <jni.h>
#include <wasm.h>
#include <wasmtime.h>

#include <cstdint>
#include <memory>
#include <mutex>
#include <new>

namespace {
std::mutex g_mutex;
wasm_engine_t* g_engine = nullptr;

struct WasmInstanceHandle {
    wasmtime_store_t* store = nullptr;
    wasmtime_module_t* module = nullptr;
    wasmtime_instance_t instance{};
};

void DeleteHandle(WasmInstanceHandle* handle) {
    if (!handle) return;
    if (handle->module) wasmtime_module_delete(handle->module);
    if (handle->store) wasmtime_store_delete(handle->store);
    delete handle;
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_uefn1_browser_engine_WasmtimeEngineAdapter_nativeCreateEngine(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_engine) return reinterpret_cast<jlong>(g_engine);
    wasm_config_t* config = wasm_config_new();
    if (!config) return 0;
    wasmtime_config_consume_fuel_set(config, true);
    wasm_engine_t* engine = wasm_engine_new_with_config(config);
    if (!engine) return 0;
    g_engine = engine;
    return reinterpret_cast<jlong>(engine);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_uefn1_browser_engine_WasmtimeEngineAdapter_nativeInstantiate(
        JNIEnv* env, jclass, jlong engineHandle, jbyteArray moduleBytes, jlong memoryLimitBytes) {
    if (!engineHandle || !moduleBytes || memoryLimitBytes <= 0) return 0;
    const jsize length = env->GetArrayLength(moduleBytes);
    if (length <= 0 || length > 32 * 1024 * 1024) return 0;
    jbyte* bytes = env->GetByteArrayElements(moduleBytes, nullptr);
    if (!bytes) return 0;

    auto handle = std::unique_ptr<WasmInstanceHandle>(new (std::nothrow) WasmInstanceHandle());
    if (!handle) {
        env->ReleaseByteArrayElements(moduleBytes, bytes, JNI_ABORT);
        return 0;
    }

    auto* engine = reinterpret_cast<wasm_engine_t*>(engineHandle);
    wasmtime_error_t* error = wasmtime_module_new(engine,
            reinterpret_cast<const uint8_t*>(bytes), static_cast<size_t>(length), &handle->module);
    env->ReleaseByteArrayElements(moduleBytes, bytes, JNI_ABORT);
    if (error || !handle->module) {
        if (error) wasmtime_error_delete(error);
        return 0;
    }

    handle->store = wasmtime_store_new(engine, nullptr, nullptr);
    if (!handle->store) return 0;
    wasmtime_store_limiter(handle->store, static_cast<int64_t>(memoryLimitBytes),
            100000, 16, 16, 16);
    wasmtime_context_t* context = wasmtime_store_context(handle->store);
    error = wasmtime_context_set_fuel(context, 100000000ULL);
    if (error) {
        wasmtime_error_delete(error);
        return 0;
    }

    wasm_trap_t* trap = nullptr;
    error = wasmtime_instance_new(context, handle->module, nullptr, 0, &handle->instance, &trap);
    if (error || trap) {
        if (error) wasmtime_error_delete(error);
        if (trap) wasm_trap_delete(trap);
        return 0;
    }
    return reinterpret_cast<jlong>(handle.release());
}

extern "C" JNIEXPORT void JNICALL
Java_com_uefn1_browser_engine_WasmtimeEngineAdapter_nativeDestroyInstance(
        JNIEnv*, jclass, jlong instanceHandle) {
    DeleteHandle(reinterpret_cast<WasmInstanceHandle*>(instanceHandle));
}

extern "C" JNIEXPORT void JNICALL
Java_com_uefn1_browser_engine_WasmtimeEngineAdapter_nativeDestroyEngine(
        JNIEnv*, jclass, jlong engineHandle) {
    std::lock_guard<std::mutex> lock(g_mutex);
    auto* engine = reinterpret_cast<wasm_engine_t*>(engineHandle);
    if (engine && engine == g_engine) {
        wasm_engine_delete(g_engine);
        g_engine = nullptr;
    }
}
