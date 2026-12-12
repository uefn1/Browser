# Non-JavaScript Android ARM64 engine prebuilts

Updated: 2026-12-12

This inventory covers the non-JavaScript domains in `ENGINE_API_SPEC.md`. The packaging workflow accepts only artifacts that contain ARM64 Android native binaries. It extracts ARM64 files from multi-ABI AARs/APKs and checks ELF machine type before publishing the shared SDK bundle.

## Pinned prebuilt sources

| Domain | Engine / artifact | Version | Source type | ARM64 validation | Integration status |
|---|---|---:|---|---|---|
| Graphics | Skia | m143-da51f0d60e-5 | Unofficial prebuilt Android Release ZIP | ZIP SHA-256 pinned; native archive/library checked | SDK download only; not wired into the compositor |
| Layout | Facebook Yoga | 3.2.1 | Unofficial Android ARM64 release archive | SHA-256 pinned; AArch64 ELF checked | Flexbox backend candidate; not wired into browser layout |
| Network | Chromium Cronet | 143.7445.0 | Official Google Maven AAR | ARM64 JNI libraries extracted and checked | SDK download only; current network adapter remains platform HTTP |
| Image | WebpPlayer / libwebp | 1.0.6 | Unofficial Android AAR | SHA-256 pinned; AArch64 ELF checked | Animated WebP-specific decoder; not a general image decoder |
| Image + Media | FFmpegKit maintained full LGPL | 8.1.9 | Community-maintained Maven Central AAR | Maven SHA-256 checked; ARM64 JNI libraries extracted and checked | SDK download only; no browser playback/decoder adapter wired |
| WebAssembly | wasm3 | 0.9.1-beta.1 | Upstream Android sample APK; native library extracted | APK SHA-256 pinned; AArch64 ELF checked | Interpreter SDK candidate; not wired to WebAssemblyEngine |
| CSS parser | Lightning CSS | 1.33.0 | Android ARM64 Node-API package | Package resolved by pinned npm version; ELF AArch64 checked | Node-API addon only; not directly loadable through JNI without a Node-API host |

## Domains without a verified standalone ARM64 prebuilt

| Domain | Current implementation | Status |
|---|---|---|
| HTML parser | jsoup Java parser | No standalone native Android ARM64 HTML5 parser artifact accepted yet |
| Style resolver | Basic Java cascade adapter | No standalone native Android ARM64 style-resolution engine artifact accepted yet |
| Font shaping | Android Paint platform adapter; font code may also be statically embedded in Skia/FFmpeg dependencies | No separately verified HarfBuzz/FreeType Android ARM64 SDK artifact accepted yet |

Do not substitute x86_64 binaries, source archives, Linux AArch64 binaries, or Java-only JARs for these missing Android ARM64 native SDKs. Do not mark a domain complete based only on a package being downloaded: adapter integration, capability tests, and Android runtime tests are separate gates.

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
- ARM64 ELF validation does not by itself prove Android API compatibility, 16 KB page-size compatibility, security suitability, ABI compatibility with another native library, or successful runtime integration. Those require separate checks.
