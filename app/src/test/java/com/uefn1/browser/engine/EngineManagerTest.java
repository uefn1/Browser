package com.uefn1.browser.engine;

import org.junit.Test;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import static org.junit.Assert.*;

public class EngineManagerTest {
    private static final class FakeNetwork implements EngineAdapter {
        private boolean ready;
        @Override public EngineDescriptor describe() {
            return new EngineDescriptor("fake-network", "Fake Network", "1", EngineDomain.NETWORK,
                    Collections.emptySet(), Collections.emptySet(),
                    Collections.singleton(ExecutionMode.NATIVE), 26);
        }
        @Override public void initialize() { ready = true; }
        @Override public boolean isReady() { return ready; }
        @Override public java.util.concurrent.CompletionStage<EngineResult> execute(EngineRequest request) {
            return CompletableFuture.completedFuture(EngineResult.success("ok", 0));
        }
        @Override public void close() { ready = false; }
    }

    @Test public void managerInitializesAndExposesTypedReadyAdapter() {
        EngineRegistry registry = new EngineRegistry();
        FakeNetwork adapter = new FakeNetwork();
        registry.register(adapter);
        EngineManager manager = new EngineManager(registry);
        assertTrue(manager.initializeAll().toCompletableFuture().join().isEmpty());
        assertSame(adapter, manager.getReadyEngine(FakeNetwork.class, EngineDomain.NETWORK));
        manager.close();
        assertFalse(adapter.isReady());
    }

    @Test public void initializationFailureDoesNotHideOtherAdapters() {
        EngineRegistry registry = new EngineRegistry();
        FakeNetwork ready = new FakeNetwork();
        EngineAdapter broken = new FakeNetwork() {
            @Override public void initialize() { throw new IllegalStateException("expected test failure"); }
        };
        // Use distinct descriptors to avoid duplicate registry IDs.
        registry.register(ready);
        EngineAdapter failing = new EngineAdapter() {
            @Override public EngineDescriptor describe() {
                return new EngineDescriptor("broken-network", "Broken", "1", EngineDomain.NETWORK,
                        Collections.emptySet(), Collections.emptySet(),
                        Collections.singleton(ExecutionMode.NATIVE), 26);
            }
            @Override public void initialize() { throw new IllegalStateException("expected test failure"); }
            @Override public boolean isReady() { return false; }
            @Override public java.util.concurrent.CompletionStage<EngineResult> execute(EngineRequest request) {
                return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.ERROR,"broken",0));
            }
            @Override public void close() { }
        };
        registry.register(failing);
        EngineManager manager = new EngineManager(registry);
        java.util.List<String> failures = manager.initializeAll().toCompletableFuture().join();
        assertEquals(1, failures.size());
        assertSame(ready, manager.getReadyEngine(FakeNetwork.class, EngineDomain.NETWORK));
        manager.close();
    }
}
