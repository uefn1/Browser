package com.uefn1.browser;

import android.app.Application;
import com.uefn1.browser.engine.EngineManager;
import com.uefn1.browser.engine.EngineRegistry;
import com.uefn1.browser.engine.EngineBootstrap;
import com.uefn1.browser.engine.EngineSelectionPreferences;
import com.uefn1.browser.engine.EngineBenchmarkRunner;
import com.uefn1.browser.engine.EnginePerformanceStore;
import com.uefn1.browser.core.BrowserEventLoop;
import com.uefn1.browser.core.NavigationHistory;
import com.uefn1.browser.core.OriginStorage;
import android.os.Build;
import java.util.List;
import java.util.concurrent.CompletionStage;

/** Owns the process-wide engine registry and manager. */
public final class BrowserApplication extends Application {
    private EngineRegistry engineRegistry;
    private EngineManager engineManager;
    private CompletionStage<List<String>> engineInitialization;
    private BrowserEnginePipeline browserPipeline;
    private EngineSelectionPreferences engineSelectionPreferences;
    private BrowserEventLoop browserEventLoop;
    private NavigationHistory navigationHistory;
    private OriginStorage originStorage;

    @Override public void onCreate() {
        super.onCreate();
        browserEventLoop = new BrowserEventLoop();
        navigationHistory = new NavigationHistory();
        originStorage = new OriginStorage(this);
        engineRegistry = EngineBootstrap.createRegistry();
        engineManager = new EngineManager(engineRegistry);
        engineInitialization = engineManager.initializeAll();
        engineSelectionPreferences = new EngineSelectionPreferences(this);
        EnginePerformanceStore performanceStore = new EnginePerformanceStore(this);
        String[] abis = Build.SUPPORTED_ABIS;
        String primaryAbi = abis.length == 0 ? "unknown" : abis[0];
        engineManager.setPerformanceScores(performanceStore.load(primaryAbi, Build.VERSION.SDK_INT));
        engineInitialization.thenAccept(failures -> new EngineBenchmarkRunner().benchmark(engineRegistry)
                .thenAccept(scores -> {
                    performanceStore.save(primaryAbi, Build.VERSION.SDK_INT, scores);
                    engineManager.setPerformanceScores(scores);
                }));
        browserPipeline = new BrowserEnginePipeline(engineManager, engineInitialization, engineSelectionPreferences);
    }

    public BrowserEventLoop getBrowserEventLoop() { return browserEventLoop; }
    public NavigationHistory getNavigationHistory() { return navigationHistory; }
    public OriginStorage getOriginStorage() { return originStorage; }
    public EngineRegistry getEngineRegistry() { return engineRegistry; }
    public EngineManager getEngineManager() { return engineManager; }
    public CompletionStage<List<String>> getEngineInitialization() { return engineInitialization; }
    public BrowserEnginePipeline getBrowserPipeline() { return browserPipeline; }
    public EngineSelectionPreferences getEngineSelectionPreferences() { return engineSelectionPreferences; }

    @Override public void onTerminate() {
        if (engineManager != null) engineManager.close();
        if (browserEventLoop != null) browserEventLoop.close();
        super.onTerminate();
    }
}
