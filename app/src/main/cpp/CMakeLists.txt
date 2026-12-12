cmake_minimum_required(VERSION 3.22.1)
project(browser_native_engines LANGUAGES CXX)

set(V8_ROOT "${CMAKE_CURRENT_LIST_DIR}/third_party/v8")
set(V8_ARCHIVE "${V8_ROOT}/lib/arm64-v8a/libv8_monolith.a")
set(SM_ROOT "${CMAKE_CURRENT_LIST_DIR}/third_party/spidermonkey")
file(GLOB SPIDERMONKEY_LIBRARIES "${SM_ROOT}/lib/arm64-v8a/libmozjs*.so")

add_library(browser_native_marker STATIC native_build_marker.cc)

# JSC is packaged by the Android AAR. Resolve its stable C API at runtime.
add_library(browser_jsc SHARED jsc_jni.cc)
target_compile_features(browser_jsc PRIVATE cxx_std_17)
target_compile_options(browser_jsc PRIVATE -fexceptions -frtti -fvisibility=hidden)
find_library(jsc_log log REQUIRED)
find_library(jsc_dl dl REQUIRED)
target_link_libraries(browser_jsc PRIVATE ${jsc_log} ${jsc_dl})

# V8 SDK is staged separately to keep normal APK builds small and fast.
if(EXISTS "${V8_ARCHIVE}")
    add_library(browser_v8 SHARED v8_jni.cc)
    target_include_directories(browser_v8 PRIVATE "${V8_ROOT}/include")
    target_compile_features(browser_v8 PRIVATE cxx_std_20)
    target_compile_options(browser_v8 PRIVATE -fexceptions -frtti -fvisibility=hidden)
    find_library(v8_log log REQUIRED)
    find_library(v8_android android REQUIRED)
    find_library(v8_dl dl REQUIRED)
    target_link_options(browser_v8 PRIVATE "-Wl,-z,max-page-size=16384")
    target_link_libraries(browser_v8 PRIVATE "${V8_ARCHIVE}" ${v8_log} ${v8_android} ${v8_dl})
else()
    message(STATUS "V8 SDK not present; browser_v8 JNI library will not be built")
endif()

# SpiderMonkey is optional until the Android ARM64 SDK artifact is staged.
if(SPIDERMONKEY_LIBRARIES)
    list(GET SPIDERMONKEY_LIBRARIES 0 SPIDERMONKEY_LIBRARY)
    add_library(browser_spidermonkey SHARED spidermonkey_jni.cc)
    target_include_directories(browser_spidermonkey PRIVATE "${SM_ROOT}/include")
    target_compile_features(browser_spidermonkey PRIVATE cxx_std_20)
    # SpiderMonkey 140 public headers require an explicit platform family macro.
    # Android uses the POSIX/Unix file-handle API.
    target_compile_definitions(browser_spidermonkey PRIVATE XP_UNIX)
    target_compile_options(browser_spidermonkey PRIVATE -fexceptions -frtti -fvisibility=hidden)
    find_library(sm_log log REQUIRED)
    target_link_libraries(browser_spidermonkey PRIVATE "${SPIDERMONKEY_LIBRARY}" ${sm_log})
else()
    message(STATUS "SpiderMonkey Android SDK not present; browser_spidermonkey JNI library will not be built")
endif()
