# Engine integration status

Updated: 2026-12-09

This file distinguishes source code, SDK artifacts, APK packaging, and verified Android execution.

## Application and pipeline wiring

- BrowserApplication owns EngineRegistry, EngineManager and persistent AUTO/PINNED settings.
- EngineBootstrap registers V8, JavaScriptCore, SpiderMonkey and platform/domain adapters.
- Native JavaScript runtime creation, evaluation and destruction are serialized on one dedicated engine thread.
- BrowserEnginePipeline connects HTTP(S) navigation → HTML snapshot → linked/inline CSS fetch and parse → style resolution → block layout → Canvas display-list rendering.
- Navigation IDs are propagated to transport and parser cancellation.
- Image decode, font shaping/measurement and media inspection have typed pipeline entry points.
- MainActivity exposes AUTO/V8/JSC/SpiderMonkey selection. It only selects the standalone BrowserEnginePipeline JS runtime; WebView's internal JS remains WebView-owned.

## Domain adapters

| Domain | Current adapter | Status / limits |
|---|---|---|
| HTML parser | jsoup streaming adapter | Bounded JSON DOM snapshot; no browser DOM/script scheduling |
| CSS parser | Basic CSS rule parser | Limited selector/declaration subset; no full CSSOM or @rules |
| Style resolver | Basic cascade | tag/class/id/inline subset; no full cascade/invalidation |
| Layout | Basic block-flow | No Flexbox/Grid/full inline formatting |
| Graphics | Android Canvas display-list | CPU path only; no GPU/Vulkan compositor |
| Network | Android HTTP(S) | Timeout, body cap, Navigation-ID cancellation; cookie/cache/HTTP2/3 policy not integrated |
| Image | Android BitmapFactory | Bounded decode; format/color conformance not complete |
| Media | Android MediaMetadataRetriever | Metadata only; playback pipeline not implemented |
| Font | Android Paint | Basic metrics/glyph run; full shaping/bidi/fallback not implemented |
| WebAssembly | Interface contract | No concrete runtime |

## JavaScript engines

| Engine | Source / SDK | APK / runtime state |
|---|---|---|
| JavaScriptCore | jsc-android AAR + JNI C API bridge + CMake target | Prior APK build confirmed libjsc.so and libbrowser_jsc.so packaging. Device runtime smoke test remains outstanding. |
| SpiderMonkey | Pinned Firefox source; Android ARM64 SDK workflow completed successfully and uploaded an approximately 90 MB SDK artifact. JSAPI JNI bridge and optional CMake target added. | The first SDK-enabled APK build exposed a C++17/C++20 mismatch; that was corrected. The next build reached SpiderMonkey JNI compilation but failed because generated js-config.h was missing from the SDK package. The SDK workflow now copies generated configuration headers from the Mozilla object directory. APK packaging and device runtime verification remain outstanding. |
| V8 | Pinned V8 source; Isolate/Context JNI bridge and optional CMake target; Android ARM64 SDK workflow is running. | SDK artifact and APK integration not yet confirmed. |

## AUTO benchmark

- A side-effect-free arithmetic suite performs two warmups and five measured runs for each ready JavaScript adapter.
- Median latency is persisted by ABI and Android API.
- AUTO uses measured latency only when every currently compatible ready engine has a valid score; otherwise it uses deterministic V8 → JSC → SpiderMonkey priority rather than treating missing data as fast.
- Device benchmark validity and temperature/power controls remain unverified; the current profile is a first synthetic benchmark, not a browser workload suite.

## Browser rendering boundary

MainActivity still renders pages using Android WebView. The independent pipeline is an initial parallel implementation and does not yet replace WebView. WebView scripts are not intercepted by these adapters.

## Outstanding specification requirements

- Runtime/realm lifecycle state reporting, structured EngineError and complete cancellation/timeout/ownership conformance tests
- Browser event loop, Promise microtask checkpoints, timers, DOM bindings, Web APIs and Workers
- Android runtime smoke tests for JSC, SpiderMonkey and V8
- WebAssembly runtime
- Full CSS/layout conformance and GPU compositor
- Browser cookie/cache/TLS policy, HTTP/2/3 and full streaming cancellation
- Benchmark profiles with full device/engine/build metadata, p90/variance/memory and workload coverage
- JUnit suite execution (previous Maven Central dependency resolution returned HTTP 429)

An engine is not called fully integrated until its native binary is packaged and Android runtime tests pass.
