#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <chrono>
#include <cstdint>
#include <string>
#include <vector>

namespace {
constexpr char kTag[] = "BrowserJSC";
using JSContextGroupRef = void*;
using JSGlobalContextRef = void*;
using JSStringRef = const void*;
using JSValueRef = const void*;
using JSObjectRef = void*;
using JSShouldTerminateCallback = bool (*)(JSGlobalContextRef, void*);
struct Runtime {
    void* library = nullptr;
    JSContextGroupRef group = nullptr;
    JSGlobalContextRef context = nullptr;
    JSContextGroupRef (*groupCreate)() = nullptr;
    void (*groupRelease)(JSContextGroupRef) = nullptr;
    JSGlobalContextRef (*contextCreate)(JSContextGroupRef, void*) = nullptr;
    void (*contextRelease)(JSGlobalContextRef) = nullptr;
    JSStringRef (*stringCreate)(const char*) = nullptr;
    void (*stringRelease)(JSStringRef) = nullptr;
    JSValueRef (*evaluate)(JSGlobalContextRef, JSStringRef, JSObjectRef, JSStringRef, int, JSValueRef*) = nullptr;
    JSStringRef (*valueToString)(JSGlobalContextRef, JSValueRef, JSValueRef*) = nullptr;
    size_t (*maxUtf8Size)(JSStringRef) = nullptr;
    size_t (*copyUtf8)(JSStringRef, char*, size_t) = nullptr;
    void (*setTimeLimit)(JSContextGroupRef, double, JSShouldTerminateCallback, void*) = nullptr;
    void (*clearTimeLimit)(JSContextGroupRef) = nullptr;
};
struct Deadline { std::chrono::steady_clock::time_point at; };
bool ShouldTerminate(JSGlobalContextRef, void* opaque) {
    return std::chrono::steady_clock::now() >= static_cast<Deadline*>(opaque)->at;
}
template <typename T> bool LoadSymbol(void* lib,const char* name,T* out) {
    *out=reinterpret_cast<T>(dlsym(lib,name)); return *out!=nullptr;
}
std::string ToUtf8(JNIEnv* env,jstring source) {
    if (!source) return {};
    const jchar* chars=env->GetStringChars(source,nullptr); if(!chars) return {};
    jsize n=env->GetStringLength(source); std::string out;
    for(jsize i=0;i<n;++i) {
        uint32_t cp=chars[i];
        if(cp>=0xD800&&cp<=0xDBFF&&i+1<n&&chars[i+1]>=0xDC00&&chars[i+1]<=0xDFFF)
            cp=0x10000+((cp-0xD800)<<10)+(chars[++i]-0xDC00);
        if(cp<=0x7F) out.push_back((char)cp);
        else if(cp<=0x7FF) { out.push_back((char)(0xC0|(cp>>6))); out.push_back((char)(0x80|(cp&63))); }
        else if(cp<=0xFFFF) { out.push_back((char)(0xE0|(cp>>12))); out.push_back((char)(0x80|((cp>>6)&63))); out.push_back((char)(0x80|(cp&63))); }
        else { out.push_back((char)(0xF0|(cp>>18))); out.push_back((char)(0x80|((cp>>12)&63))); out.push_back((char)(0x80|((cp>>6)&63))); out.push_back((char)(0x80|(cp&63))); }
    }
    env->ReleaseStringChars(source,chars); return out;
}
jstring ToJavaString(JNIEnv* env,const std::string& s) {
    std::vector<jchar> out;
    for(size_t i=0;i<s.size();) {
        uint32_t cp=(unsigned char)s[i++];
        if(cp>=0xF0) {
            uint32_t b2=(unsigned char)s[i++], b3=(unsigned char)s[i++], b4=(unsigned char)s[i++];
            cp=((cp&7)<<18)|((b2&63)<<12)|((b3&63)<<6)|(b4&63);
        } else if(cp>=0xE0) {
            uint32_t b2=(unsigned char)s[i++], b3=(unsigned char)s[i++];
            cp=((cp&15)<<12)|((b2&63)<<6)|(b3&63);
        } else if(cp>=0xC0) {
            uint32_t b2=(unsigned char)s[i++];
            cp=((cp&31)<<6)|(b2&63);
        }
        if(cp<=0xFFFF) out.push_back((jchar)cp);
        else { cp-=0x10000; out.push_back((jchar)(0xD800+(cp>>10))); out.push_back((jchar)(0xDC00+(cp&1023))); }
    }
    return env->NewString(out.data(),(jsize)out.size());
}
void Destroy(Runtime* r) {
    if(!r) return;
    if(r->context&&r->contextRelease) r->contextRelease(r->context);
    if(r->group&&r->groupRelease) r->groupRelease(r->group);
    if(r->library) dlclose(r->library);
    delete r;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_uefn1_browser_engine_JavaScriptCoreEngineAdapter_createRuntime(JNIEnv*,jobject) {
    auto* r=new Runtime();
    r->library=dlopen("libjsc.so",RTLD_NOW|RTLD_LOCAL);
    if(!r->library) { __android_log_print(ANDROID_LOG_ERROR,kTag,"libjsc.so unavailable: %s",dlerror()); delete r; return 0; }
    bool ok=LoadSymbol(r->library,"JSContextGroupCreate",&r->groupCreate)&&
        LoadSymbol(r->library,"JSContextGroupRelease",&r->groupRelease)&&
        LoadSymbol(r->library,"JSGlobalContextCreateInGroup",&r->contextCreate)&&
        LoadSymbol(r->library,"JSGlobalContextRelease",&r->contextRelease)&&
        LoadSymbol(r->library,"JSStringCreateWithUTF8CString",&r->stringCreate)&&
        LoadSymbol(r->library,"JSStringRelease",&r->stringRelease)&&
        LoadSymbol(r->library,"JSEvaluateScript",&r->evaluate)&&
        LoadSymbol(r->library,"JSValueToStringCopy",&r->valueToString)&&
        LoadSymbol(r->library,"JSStringGetMaximumUTF8CStringSize",&r->maxUtf8Size)&&
        LoadSymbol(r->library,"JSStringGetUTF8CString",&r->copyUtf8)&&
        LoadSymbol(r->library,"JSContextGroupSetExecutionTimeLimit",&r->setTimeLimit)&&
        LoadSymbol(r->library,"JSContextGroupClearExecutionTimeLimit",&r->clearTimeLimit);
    if(!ok) { __android_log_print(ANDROID_LOG_ERROR,kTag,"Required JavaScriptCore C API symbols missing"); Destroy(r); return 0; }
    r->group=r->groupCreate(); if(r->group) r->context=r->contextCreate(r->group,nullptr);
    if(!r->context) { Destroy(r); return 0; }
    return (jlong)reinterpret_cast<intptr_t>(r);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_uefn1_browser_engine_JavaScriptCoreEngineAdapter_evaluate(JNIEnv* env,jobject,jlong handle,jstring source,jlong timeoutMs) {
    auto* r=reinterpret_cast<Runtime*>(static_cast<intptr_t>(handle));
    if(!r||!r->context) return ToJavaString(env,"ERROR: invalid JavaScriptCore context");
    std::string code=ToUtf8(env,source); JSStringRef script=r->stringCreate(code.c_str());
    if(!script) return ToJavaString(env,"ERROR: source conversion failed");
    Deadline deadline{std::chrono::steady_clock::now()+std::chrono::milliseconds(timeoutMs)};
    r->setTimeLimit(r->group,(double)timeoutMs/1000.0,ShouldTerminate,&deadline);
    JSValueRef exception=nullptr;
    JSValueRef result=r->evaluate(r->context,script,nullptr,nullptr,1,&exception);
    r->clearTimeLimit(r->group); r->stringRelease(script);
    JSValueRef value=exception?exception:result;
    if(!value) return ToJavaString(env,"ERROR: JavaScriptCore evaluation failed");
    JSValueRef conversionException=nullptr; JSStringRef text=r->valueToString(r->context,value,&conversionException);
    if(!text) return ToJavaString(env,"ERROR: JavaScriptCore result conversion failed");
    size_t capacity=r->maxUtf8Size(text); std::vector<char> buffer(capacity?capacity:1);
    r->copyUtf8(text,buffer.data(),buffer.size()); std::string output(buffer.data()); r->stringRelease(text);
    if(std::chrono::steady_clock::now()>=deadline.at) return ToJavaString(env,"TIMEOUT: JavaScript execution deadline exceeded");
    if(exception) return ToJavaString(env,"ERROR: JavaScriptCore exception: "+output);
    return ToJavaString(env,output);
}
extern "C" JNIEXPORT void JNICALL
Java_com_uefn1_browser_engine_JavaScriptCoreEngineAdapter_destroyRuntime(JNIEnv*,jobject,jlong handle) {
    Destroy(reinterpret_cast<Runtime*>(static_cast<intptr_t>(handle)));
}
