# Native engine SDK staging

The V8 workflow produces the pinned Android ARM64 static SDK artifact. To enable the JNI target:

1. Download the `v8-android-arm64-<commit>` artifact from the V8 workflow run.
2. Copy its contents into this directory so that these paths exist:
   - `include/v8.h`
   - `include/libplatform/libplatform.h`
   - `lib/arm64-v8a/libv8_monolith.a`
3. Build the Android app with the NDK/CMake configuration.

The CMake project deliberately omits `libbrowser_v8.so` if the static SDK is absent. The Java adapter then reports the runtime as unavailable rather than pretending V8 executed.

Do not commit generated V8 binaries to the repository. Keep the upstream commit and build arguments with the SDK artifact.
