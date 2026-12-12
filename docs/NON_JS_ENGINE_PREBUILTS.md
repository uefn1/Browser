# Non-JavaScript Android ARM64 engine prebuilts

Updated: 2026-12-12

This inventory covers the non-JavaScript domains in `ENGINE_API_SPEC.md`. The packaging workflow accepts only artifacts that contain ARM64 Android native binaries. It extracts ARM64 files from multi-ABI AARs/APKs and checks ELF machine type before publishing the shared SDK bundle.

## Pinned prebuilt sources

| Domain | Engine / artifact | Version | Source type | ARM64 validation | Integration status |
|---|---|---:|---|---|---|
| Graphics | Skia | m143-da51f0d60e-5 | Unofficial prebuilt Android Release ZIP | ZIP SHA-256 pinned; native archive/library checked | SDK download only; not wired into the compositor |
| Layout | Facebook Yoga | 3.2.1 | Unofficial Android ARM64 release archive | SHA-256 pinned; AArch64 ELF checked | Flexbox backend candidate; not wired into browser layout |
| Network | Chromium Cronet | 500.1.0 | Official Google Maven AAR | ARM64 JNI libraries extracted and checked | SDK download only; current network adapter remains platform HTTP |
| Image | WebpPlayer / libwebp | 1.0.6 | Unofficial Android AAR | SHA-256 pinned; AArch64 ELF checked | Animated WebP-specific decoder; not a general image decoder |
| Image + Media | FFmpegKit maintained full LGPL | 8.1.9 | Community-maintained Maven Central AAR | Maven SHA-256 checked; ARM64 JNI libraries extracted and checked | SDK download only; no browser playback/decoder adapter wired |
| WebAssembly | wasm3 | 0.9.1-beta.1 | Upstream Android sample APK; native library extracted | APK SHA-256 pinned; AArch64 ELF checked | Interpreter SDK candidate; not wired to WebAssemblyEngine |
| CSS parser | Lightning CSS | 1.33.0 | Android ARM64 Node-API package | Pinned npm version; ELF AArch64 checked | Node-API addon only; not directly loadable through JNI without a Node-API host |
| HTML / CSS / Layout | Servo Android embedding engine (includes Stylo) | v0.9.0 | Official upstream Android ARM64 AAR | AAR SHA-256 pinned; extracted AArch64 ELF checked | Full browser-engine candidate; not yet connected to this browser's engine interfaces |
| Font | FreeType JNI native | 25.8.1-2.13.3 | Maven Central Android AAR | ARM64 JNI libraries extracted and AArch64 ELF checked | SDK download only; not wired to font backend |
| Font shaping | HarfBuzz Android native | 0.1.0 | Maven Central Android AAR | ARM64 JNI libraries extracted and AArch64 ELF checked | SDK download only; not wired to font shaping pipeline |

## Remaining distinctions and gaps

- Servo v0.9.0 supplies an Android ARM64 browser-engine AAR with HTML parsing and Stylo-based CSS style resolution included. This is **not** a standalone parser or standalone style-resolver library; it is a complete engine candidate and may overlap with existing browser subsystems. Its use requires a deliberate engine-integration decision.
- No independent Gumbo/Lexbor HTML parser SDK is included in this bundle. Servo currently covers the HTML parsing capability as part of its full engine package.
- Yoga is a Flexbox layout library, not a complete CSS layout engine.
- Lightning CSS is a Node-API addon. It is downloaded and architecture-checked, but it is not directly loadable through JNI without a Node-API host.
- WebpPlayer is animated-WebP-specific, not a general image decoder.
- FFmpeg is a media/image decoder candidate, not wired into browser playback or decoding.
- Skia, Cronet, wasm3, FreeType and HarfBuzz are downloaded SDKs; none is considered runtime-integrated merely because its binary is present.

Do not substitute x86_64 binaries, Linux AArch64 binaries, or Java-only JARs for Android ARM64 native SDKs. Source archives alone do not count as prebuilt ARM64 SDKs. Do not mark a domain runtime-complete based only on a package being downloaded: adapter integration, capability tests, and Android runtime tests are separate gates.

## Build and publication

Workflow: `.github/workflows/other-engines-android.yml`

Shared release asset: `non-js-engines-android-arm64.tar.gz`

The Android APK workflow downloads the archive and verifies every `.so` and `.node` file as AArch64 before proceeding. The bundle is staged under `app/src/main/cpp/third_party/non-js-engines`; staging does not claim that the libraries are linked or selected by the browser yet.

## Licensing and compatibility notes

- Skia is distributed under its upstream license set; preserve all license files from the prebuilt archive.
- Yoga is MIT-licensed.
- Cronet is Chromium and bundled-dependency licensed; preserve its AAR metadata and license notices.
- FFmpeg full is LGPL-3.0. Do not substitute a `-gpl` artifact without a separate licensing decision.
- WebpPlayer wrapper is MIT; bundled libwebp is BSD-licensed.
- wasm3 is MIT-licensed.
- Lightning CSS is MPL-2.0.
- Servo is distributed under its upstream Mozilla Public License 2.0 terms; preserve notices and review redistribution obligations.
- FreeType is dual-licensed under FTL or GPLv2; preserve its selected license and notices.
- HarfBuzz is distributed under its upstream MIT-like license; preserve notices.
- ARM64 ELF validation does not by itself prove Android API compatibility, 16 KB page-size compatibility, security suitability, ABI compatibility with another native library, or successful runtime integration. Those require separate checks.
