# Engine integration status

Updated: 2026-12-09

This status separates registered contracts, source implementations, packaged native libraries, and verified Android runtime execution.

## Application and service wiring

- BrowserApplication creates the process-wide registry and manager.
- EngineBootstrap registers the three JavaScript adapters and initial platform/domain adapters.
- EngineManager.getReadyEngine(type, domain) exposes typed ready engines.
- BrowserEnginePipeline connects network fetch to HTML parsing and CSS parsing to style resolution and layout using immutable JSON snapshots and generation IDs; it also routes standalone JS evaluation through the selector.\n- MainActivity exposes persistent AUTO/V8/JSC/SpiderMonkey selection. The setting applies to BrowserEnginePipeline only, not WebView internal scripts.
- Initialization failures are isolated per adapter.

## Domain engines currently implemented

| Domain | Implementation | Known limits |
|---|---|---|
| HTML parser | jsoup-based streaming input and bounded DOM JSON snapshot | Not a complete browser DOM/script integration |
| CSS parser | Rule/declaration parser | Limited selector subset; at-rules and full CSS syntax not supported |
| Style resolver | Basic tag/class/id/inline cascade | Not full CSS cascade, pseudo selectors or invalidation |
| Layout | Initial block-flow layout | No Flexbox/Grid/full inline formatting |
| Graphics | Android Canvas display-list backend | CPU renderer, no GPU/Vulkan compositor |
| Network | HTTP(S) fetch, timeouts and body-size cap | No integrated browser cookie/cache/HTTP3 policy or streaming cancellation |
| Image | Bounded BitmapFactory decoding | Full format/color-management conformance not verified |
| Media | Android metadata inspection | Playback/decoder pipeline not connected |
| Font | Android Paint measurement | Not full OpenType shaping/bidi/fallback |
| WebAssembly | Interface only | No runtime implementation |

## JavaScript engines

| Engine | Code in repository | Native runtime status |
|---|---|---|
| V8 | Java Adapter, JNI C++ Isolate/Context bridge source, optional CMake target, pinned source-build workflow | SDK artifact has not been built/verified; libbrowser_v8.so not confirmed in APK |
| JavaScriptCore | Adapter, JNI C API bridge source, CMake target, Android JSC AAR dependency | APK build passed with JSC AAR and JNI target; on-device load/evaluation smoke test not yet run |
| SpiderMonkey | Adapter and pinned Android ARM64 build workflow | Current workflow is running at source-fetch stage; no packaged library or JNI bridge yet |

The JSC dependency is the React Native Community prebuilt JavaScriptCore Android package. Mozilla's official build documentation describes Android aarch64 SpiderMonkey builds using the GeckoView Android bootstrap and aarch64-linux-android target. The repository workflow follows that route but still needs a successful run.

## Browser rendering boundary

The UI still renders pages using Android WebView. The new pipeline provides independent fetch/parse/style/layout services but has not replaced WebView rendering. WebView's internal JavaScript runtime is not routed through the registered adapters.

## Important missing requirements

- JS event loop, Promise microtask checkpoints, Web APIs, DOM bindings and Workers
- Real SpiderMonkey JSAPI/JNI bridge and a successful Android ARM64 SDK artifact
- V8 SDK artifact, final JNI shared library packaging and runtime smoke test
- JSC runtime smoke test and confirmation of packaged ABI symbols
- WebAssembly runtime
- Full CSS/layout conformance and GPU compositor
- Cookie/cache/TLS policy integration and network cancellation
- Lifecycle/registry/selector JUnit test source exists but was not executed: Maven Central returned HTTP 429 during test dependency resolution. Cancellation, timeout, fallback and domain contract tests remain incomplete.
- Device-specific benchmark records and measured AUTO selection

No engine is considered fully integrated until its binary is packaged and Android runtime tests pass.
