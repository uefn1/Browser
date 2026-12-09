# Engine integration status

Updated: 2026-12-09 (single-APK integration pass)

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
| SpiderMonkey | Pinned Firefox source; Android ARM64 SDK workflow completed successfully and uploaded an approximately 90 MB SDK artifact. JSAPI JNI bridge and optional CMake target added. | The first SDK-enabled APK build exposed a C++17/C++20 mismatch; that was corrected. The next SDK package step failed because Mozilla's generated js-config.h destination was a dangling symlink. The packaging workflow now dereferences generated include symlinks and replaces generated headers with concrete files. APK packaging and device runtime verification remain outstanding. |
| V8 | Pinned V8 source; Isolate/Context JNI bridge and optional CMake target; Android ARM64 SDK workflow is running. | SDK artifact and APK integration not yet confirmed. The previous GN generation failed because depot_tools bootstrap metadata was absent; the workflow now explicitly runs ensure_bootstrap.py before GN generation. |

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

Single-app packaging policy: the installable product is exactly one Android applicationId and one APK. V8, JavaScriptCore and SpiderMonkey are native libraries inside that APK, never separate apps/APKs. The main APK workflow now requires both V8 and SpiderMonkey SDK artifacts and fails closed rather than publishing a partial APK; its APK verification requires all three JS engine libraries.

The latest SDK workflow retries are running after fixes to the two previously observed packaging/bootstrap failures. No successful all-engine APK has been confirmed yet. An engine is not called fully integrated until its native binary is packaged and Android runtime tests pass.
