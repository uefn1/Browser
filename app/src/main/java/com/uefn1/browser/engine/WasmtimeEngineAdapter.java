package com.uefn1.browser.engine;

import com.uefn1.browser.engine.domain.WebAssemblyEngine;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Wasmtime C API adapter for standalone core WebAssembly modules without host imports. */
public final class WasmtimeEngineAdapter implements WebAssemblyEngine {
    private static final String VERSION = "48.0.11";
    private volatile long engineHandle;
    private volatile boolean ready;

    private static final boolean NATIVE_AVAILABLE;
    static {
        boolean available;
        try {
            System.loadLibrary("wasmtime");
            System.loadLibrary("browser_wasmtime_jni");
            available = true;
        } catch (UnsatisfiedLinkError error) {
            available = false;
        }
        NATIVE_AVAILABLE = available;
    }

    private static native long nativeCreateEngine();
    private static native long nativeInstantiate(long engine, byte[] module, long memoryLimitBytes);
    private static native void nativeDestroyInstance(long instanceHandle);
    private static native void nativeDestroyEngine(long engineHandle);

    @Override public EngineDescriptor describe() {
        Set<EngineCapability> caps = new HashSet<>();
        caps.add(new EngineCapability("wasm.core", 1));
        caps.add(new EngineCapability("wasm.bulk-memory", 1));
        return new EngineDescriptor("wasmtime-wasm", "Wasmtime", VERSION,
                EngineDomain.WEBASSEMBLY, caps, Collections.singleton("arm64-v8a"),
                Collections.singleton(ExecutionMode.JIT), 26);
    }

    @Override public synchronized void initialize() {
        if (ready) return;
        if (!NATIVE_AVAILABLE) throw new IllegalStateException("Wasmtime native libraries are not packaged");
        long handle = nativeCreateEngine();
        if (handle == 0) throw new IllegalStateException("Wasmtime engine initialization failed");
        engineHandle = handle;
        ready = true;
    }

    @Override public boolean isReady() { return ready && engineHandle != 0; }

    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(
                EngineResult.Status.UNSUPPORTED,
                "Use WebAssemblyEngine.instantiate() for module instantiation", 0));
    }

    @Override public CompletionStage<WasmInstance> instantiate(ByteBuffer moduleBytes, long memoryLimitBytes) {
        if (!isReady()) return failed(new IllegalStateException("Wasmtime is not initialized"));
        if (moduleBytes == null || memoryLimitBytes <= 0)
            return failed(new IllegalArgumentException("WASM bytes and positive memory limit are required"));
        ByteBuffer source = moduleBytes.asReadOnlyBuffer();
        if (source.remaining() == 0 || source.remaining() > 32 * 1024 * 1024)
            return failed(new IllegalArgumentException("WASM module size is outside the allowed range"));
        byte[] bytes = new byte[source.remaining()];
        source.get(bytes);
        return CompletableFuture.supplyAsync(() -> {
            long handle = nativeInstantiate(engineHandle, bytes, memoryLimitBytes);
            if (handle == 0) throw new IllegalStateException(
                    "Wasmtime rejected the module or it requires unsupported host imports");
            return new WasmInstance(handle);
        });
    }

    public void release(WasmInstance instance) {
        if (instance != null && instance.instanceId != 0)
            nativeDestroyInstance(instance.instanceId);
    }

    private static <T> CompletionStage<T> failed(Throwable error) {
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(error);
        return future;
    }

    @Override public synchronized void close() {
        ready = false;
        long handle = engineHandle;
        engineHandle = 0;
        if (handle != 0) nativeDestroyEngine(handle);
    }
}
