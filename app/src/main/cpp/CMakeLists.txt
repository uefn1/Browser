cmake_minimum_required(VERSION 3.22.1)
project(browser_v8 LANGUAGES CXX)

# Copy the contents of the v8-android-arm64 SDK artifact into third_party/v8.
set(V8_ROOT "${CMAKE_CURRENT_LIST_DIR}/third_party/v8")
set(V8_ARCHIVE "${V8_ROOT}/lib/arm64-v8a/libv8_monolith.a")

add_library(browser_native_marker STATIC native_build_marker.cc)\n\n# JSC is supplied as an Android AAR; JNI resolves its public C API dynamically.\nadd_library(browser_jsc SHARED jsc_jni.cc)\ntarget_compile_features(browser_jsc PRIVATE cxx_std_17)\ntarget_compile_options(browser_jsc PRIVATE -fexceptions -frtti -fvisibility=hidden)\nfind_library(jsc-log-lib log REQUIRED)\nfind_library(jsc-dl-lib dl REQUIRED)\ntarget_link_libraries(browser_jsc PRIVATE ${jsc-log-lib} ${jsc-dl-lib})

if(EXISTS "${V8_ARCHIVE}")
    add_library(browser_v8 SHARED v8_jni.cc)
    target_include_directories(browser_v8 PRIVATE "${V8_ROOT}/include")
    target_compile_features(browser_v8 PRIVATE cxx_std_17)
    target_compile_options(browser_v8 PRIVATE -fexceptions -frtti -fvisibility=hidden)
    find_library(log-lib log REQUIRED)
    find_library(android-lib android REQUIRED)
    find_library(dl-lib dl REQUIRED)
    target_link_libraries(browser_v8 PRIVATE "${V8_ARCHIVE}" ${log-lib} ${android-lib} ${dl-lib})
else()
    message(STATUS "V8 SDK not present; browser_v8 JNI library will not be built")
endif()
