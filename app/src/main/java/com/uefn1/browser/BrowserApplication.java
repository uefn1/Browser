package com.uefn1.browser;

import android.app.Application;
import com.uefn1.browser.engine.EngineManager;
import com.uefn1.browser.engine.EngineRegistry;
import com.uefn1.browser.engine.EngineBootstrap;

/** Owns the process-wide engine registry and manager. */
public final class BrowserApplication extends Application {
    private EngineRegistry engineRegistry;
    private EngineManager engineManager;

    @Override public void onCreate() {
        super.onCreate();
        engineRegistry = EngineBootstrap.createRegistry();
        engineManager = new EngineManager(engineRegistry);
        // Engine initialization is isolated per adapter; unavailable native
        // packages are recorded as failures and do not prevent app startup.
        engineManager.initializeAll();
    }

    public EngineRegistry getEngineRegistry() { return engineRegistry; }
    public EngineManager getEngineManager() { return engineManager; }

    @Override public void onTerminate() {
        if (engineManager != null) engineManager.close();
        super.onTerminate();
    }
}
