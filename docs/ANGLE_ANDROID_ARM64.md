# ANGLE Android ARM64 build

- Upstream: https://github.com/google/angle
- Pinned commit: `1e2fafa5dc006313408f7366dab74f29b40638fa`
- ABI: `arm64-v8a`
- Minimum Android API: 26
- Backend: Vulkan
- Workflow: `.github/workflows/angle-android-arm64.yml`
- Release tag: `engine-angle-android-arm64`

ANGLE uses Chromium's depot_tools / gclient / GN / Ninja build chain. Its official Android build instructions require Linux and an Android-target GN configuration. The workflow is manual because dependency sync and full native build are exceptionally large and should not block normal APK CI.

Important: the ANGLE libraries are not automatically selected as the device's system GLES driver. Android's ANGLE package selection has platform and debuggability/root constraints. The browser must separately integrate EGL/GLES loading or use supported Android driver-selection mechanisms; this SDK is not a substitute for the browser compositor.
