# Engine integration status

Updated: 2026-12-09

This document distinguishes registered adapter contracts from engines whose upstream native runtimes are actually packaged and executable.

## Connected in the Android application

- `BrowserApplication` owns the process-wide `EngineRegistry` and `EngineManager`.
- `EngineBootstrap` registers V8, JavaScriptCore, and SpiderMonkey adapters at startup.
- Native JavaScript adapters have a common JNI boundary, serialized string input/output, a per-engine single-thread executor, runtime-handle ownership, timeout/error mapping, and shutdown handling.
- A missing native shared library causes that adapter's initialization to fail independently. It does not prevent the browser application from starting or other adapters from initializing.
- Typed domain contracts have been added for HTML parsing, CSS parsing, style resolution, layout, graphics, network, image decoding, media, font shaping, and WebAssembly.

## Not yet integrated as executable engines

| Engine | Current state | Remaining work |
|---|---|---|
| V8 | Adapter registered; JNI contract defined | Run pinned Android ARM64 V8 build, link `libbrowser_v8.so`, implement JNI against V8 Platform/Isolate/Context, package and test on Android |
| JavaScriptCore | Adapter registered; JNI contract defined | Build/link JavaScriptCore for Android ARM64 and implement JNI |
| SpiderMonkey | Adapter registered; JNI contract defined | Build/link SpiderMonkey for Android ARM64 and implement JNI |
| HTML parser | Typed streaming contract | Select/build parser implementation and connect DOM tree builder |
| CSS parser | Typed contract | Select/build CSS parser and AST representation |
| Style resolver | Typed contract | Implement cascade, inheritance, computed styles and invalidation |
| Layout | Typed contract | Implement layout tree and algorithms |
| Graphics | Typed Surface contract | Implement display list, compositor and GPU backend |
| Network | Typed request/response contract | Implement HTTP/TLS/cache/cookie policy and streaming/cancellation |
| Image decoder | Typed bounded decode contract | Integrate format decoders and allocation limits |
| Media | Typed inspection contract | Integrate Android codec/media pipeline |
| Font | Typed shaping contract | Integrate font loading and shaping |
| WebAssembly | Typed instantiation contract | Integrate a WASM runtime and sandbox/resource limits |

## Important runtime boundary

The current page renderer remains Android WebView. Its JavaScript runtime is managed internally by the platform WebView and is not routed through these new adapters. Registering the V8/JSC/SpiderMonkey adapters does not replace WebView's JavaScript engine.

The three native JavaScript adapters remain unavailable until their matching shared libraries and JNI implementations are included. In particular, the separate V8 source-build workflow creates a static V8 SDK artifact; it does not by itself create the `browser_v8` JNI shared library.

## Next gates

1. Build and verify the pinned V8 SDK artifact.
2. Add the V8 JNI/CMake shared library and a native evaluation smoke test.
3. Add Android ARM64 JSC and SpiderMonkey build pipelines and JNI implementations.
4. Add lifecycle, registry, selector, timeout, cancellation, and fallback unit tests.
5. Implement concrete non-JavaScript engines behind the typed domain contracts.
6. Route browser navigation, script execution and rendering through the new engine services instead of WebView.
7. Add benchmark profiles and only then enable measured AUTO selection.

No engine should be marked fully integrated until its binary is packaged and its Android runtime tests pass.
