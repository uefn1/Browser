package com.uefn1.browser.engine;

import org.junit.Test;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import static org.junit.Assert.*;

public class EngineSelectionTest {
    private static final EngineCapability JS = new EngineCapability("js.test", 1);

    private static final class FakeEngine implements EngineAdapter {
        private final EngineDescriptor descriptor;
        private boolean ready;
        FakeEngine(String id) {
            descriptor = new EngineDescriptor(id, id, "test", EngineDomain.JAVASCRIPT,
                    Collections.singleton(JS), Collections.singleton("arm64-v8a"),
                    Collections.singleton(ExecutionMode.INTERPRETER), 26);
        }
        @Override public EngineDescriptor describe() { return descriptor; }
        @Override public void initialize() { ready = true; }
        @Override public boolean isReady() { return ready; }
        @Override public java.util.concurrent.CompletionStage<EngineResult> execute(EngineRequest request) {
            return CompletableFuture.completedFuture(EngineResult.success("ok", 1));
        }
        @Override public void close() { ready = false; }
    }

    @Test public void autoSelectionPrefersV8IndependentOfRegistrationOrder() {
        EngineRegistry registry = new EngineRegistry();
        FakeEngine jsc = new FakeEngine("javascriptcore");
        FakeEngine v8 = new FakeEngine("v8");
        registry.register(jsc); registry.register(v8);
        jsc.initialize(); v8.initialize();
        EngineSelector.Selection selection = new EngineSelector().select(registry,
                EngineDomain.JAVASCRIPT, new EngineRequest("1+1", 1000,
                        Collections.singleton(JS)), "arm64-v8a", 35,
                EngineSelector.Mode.AUTO, null, false);
        assertEquals("v8", selection.getAdapter().describe().getId());
    }

    @Test public void manualSelectionUsesPinnedCompatibleEngine() {
        EngineRegistry registry = new EngineRegistry();
        FakeEngine v8 = new FakeEngine("v8");
        FakeEngine jsc = new FakeEngine("javascriptcore");
        registry.register(v8); registry.register(jsc);
        v8.initialize(); jsc.initialize();
        EngineSelector.Selection selection = new EngineSelector().select(registry,
                EngineDomain.JAVASCRIPT, new EngineRequest("1+1", 1000,
                        Collections.singleton(JS)), "arm64-v8a", 35,
                EngineSelector.Mode.MANUAL, "javascriptcore", false);
        assertEquals("javascriptcore", selection.getAdapter().describe().getId());
    }

    @Test public void incompatibleAbiIsRejected() {
        EngineRegistry registry = new EngineRegistry();
        FakeEngine v8 = new FakeEngine("v8"); registry.register(v8); v8.initialize();
        EngineSelector.Selection selection = new EngineSelector().select(registry,
                EngineDomain.JAVASCRIPT, new EngineRequest("1+1", 1000,
                        Collections.singleton(JS)), "x86_64", 35,
                EngineSelector.Mode.AUTO, null, false);
        assertNull(selection.getAdapter());
    }

    @Test public void registryRejectsDuplicateIds() {
        EngineRegistry registry = new EngineRegistry();
        registry.register(new FakeEngine("v8"));
        try {
            registry.register(new FakeEngine("v8"));
            fail("duplicate ID must be rejected");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("already registered"));
        }
    }
}
