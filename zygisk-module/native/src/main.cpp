#include "ipc_protocol.hpp"
#include "zygisk.hpp"

#include <android/log.h>
#include <cstring>
#include <dlfcn.h>
#include <string>
#include <unistd.h>
#include <vector>

#if defined(TANUKI_HAS_LSPLANT)
#include <lsplant.hpp>
#endif
#if defined(TANUKI_HAS_DOBBY)
#include <dobby.h>
#endif

#define LOG_TAG "TanukiSMS-Zygisk"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using namespace tanuki::ipc;

zygisk::Api *g_api = nullptr;
bool g_lsplant_ready = false;

jobject native_hook_method(JNIEnv *env, jclass, jobject target_method, jobject hooker_obj, jobject callback_method) {
#if defined(TANUKI_HAS_LSPLANT)
    if (!g_lsplant_ready || !target_method || !hooker_obj || !callback_method) {
        return nullptr;
    }
    return lsplant::Hook(env, target_method, hooker_obj, callback_method);
#else
    LOGW("LSPlant not linked in this build; nativeHookMethod returning null");
    return nullptr;
#endif
}

jboolean native_deoptimize(JNIEnv *env, jclass, jobject target_method) {
#if defined(TANUKI_HAS_LSPLANT)
    if (!g_lsplant_ready || !target_method) return JNI_FALSE;
    return lsplant::Deoptimize(env, target_method) ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

jstring native_companion_exchange(JNIEnv *env, jclass, jint cmd, jstring payload_jstr) {
    if (!g_api) return nullptr;
    int fd = g_api->connectCompanion();
    if (fd < 0) {
        LOGE("connectCompanion failed");
        return nullptr;
    }

    std::string req;
    if (payload_jstr != nullptr) {
        const char *utf = env->GetStringUTFChars(payload_jstr, nullptr);
        if (utf) {
            req.assign(utf);
            env->ReleaseStringUTFChars(payload_jstr, utf);
        }
    }

    bool ok = write_json_frame(fd, static_cast<uint16_t>(cmd), req);
    uint16_t resp_cmd = 0;
    std::vector<uint8_t> resp_bytes;
    if (ok) {
        ok = read_frame(fd, resp_cmd, resp_bytes);
    }
    ::close(fd);

    if (!ok) return nullptr;
    std::string resp_str(resp_bytes.begin(), resp_bytes.end());
    return env->NewStringUTF(resp_str.c_str());
}

bool init_lsplant(JNIEnv *env) {
#if defined(TANUKI_HAS_LSPLANT) && defined(TANUKI_HAS_DOBBY)
    void *art_handle = ::dlopen("libart.so", RTLD_NOW);
    lsplant::InitInfo init_info{
        .inline_hooker = [](void *target, void *hooker) -> void * {
            dobby_dummy_func_t backup = nullptr;
            return DobbyHook(target, reinterpret_cast<dobby_dummy_func_t>(hooker), &backup) == 0
                       ? reinterpret_cast<void *>(backup)
                       : nullptr;
        },
        .inline_unhooker = [](void *target) -> bool {
            return DobbyDestroy(target) == 0;
        },
        .art_symbol_resolver = [art_handle](std::string_view symbol) -> void * {
            return art_handle ? ::dlsym(art_handle, std::string(symbol).c_str()) : nullptr;
        },
        .art_symbol_prefix_resolver = nullptr,
    };
    g_lsplant_ready = lsplant::Init(env, init_info);
    LOGI("LSPlant init result: %d", g_lsplant_ready ? 1 : 0);
    return g_lsplant_ready;
#else
    LOGW("LSPlant/Dobby disabled at compile time");
    return false;
#endif
}

bool fetch_agent_dex(zygisk::Api *api, std::vector<uint8_t> &dex_out) {
    int fd = api->connectCompanion();
    if (fd < 0) return false;
    bool ok = write_frame(fd, CMD_GET_AGENT_DEX, nullptr, 0);
    uint16_t cmd = 0;
    constexpr uint32_t MAX_DEX_BYTES = 8u * 1024u * 1024u;
    if (ok) {
        ok = read_frame(fd, cmd, dex_out, MAX_DEX_BYTES);
    }
    ::close(fd);
    return ok && !dex_out.empty();
}

void load_and_start_agent(JNIEnv *env, const std::vector<uint8_t> &dex_bytes) {
    // Allocate direct ByteBuffer backed by persistent heap copy
    auto *dex_copy = new uint8_t[dex_bytes.size()];
    std::memcpy(dex_copy, dex_bytes.data(), dex_bytes.size());
    jobject byte_buf = env->NewDirectByteBuffer(dex_copy, static_cast<jlong>(dex_bytes.size()));
    if (!byte_buf) {
        LOGE("NewDirectByteBuffer failed");
        delete[] dex_copy;
        return;
    }

    jclass cl_cls = env->FindClass("java/lang/ClassLoader");
    jmethodID get_sys_cl = env->GetStaticMethodID(cl_cls, "getSystemClassLoader", "()Ljava/lang/ClassLoader;");
    jobject sys_cl = env->CallStaticObjectMethod(cl_cls, get_sys_cl);

    jclass dex_cl_cls = env->FindClass("dalvik/system/InMemoryDexClassLoader");
    jmethodID dex_cl_ctor = env->GetMethodID(
        dex_cl_cls, "<init>", "(Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V");
    jobject agent_cl = env->NewObject(dex_cl_cls, dex_cl_ctor, byte_buf, sys_cl);
    if (env->ExceptionCheck() || !agent_cl) {
        env->ExceptionClear();
        LOGE("InMemoryDexClassLoader creation failed");
        return;
    }

    jmethodID load_class = env->GetMethodID(cl_cls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");

    // Register JNI native methods on io.github.tanukisms.agent.NativeBridge
    jstring bridge_name = env->NewStringUTF("io.github.tanukisms.agent.NativeBridge");
    auto bridge_cls = static_cast<jclass>(env->CallObjectMethod(agent_cl, load_class, bridge_name));
    if (env->ExceptionCheck() || !bridge_cls) {
        env->ExceptionClear();
        LOGE("Failed to load NativeBridge from agent.dex");
        return;
    }

    JNINativeMethod methods[] = {
        {"nativeHookMethod", "(Ljava/lang/reflect/Member;Ljava/lang/Object;Ljava/lang/reflect/Method;)Ljava/lang/reflect/Method;",
         reinterpret_cast<void *>(native_hook_method)},
        {"nativeDeoptimize", "(Ljava/lang/reflect/Member;)Z",
         reinterpret_cast<void *>(native_deoptimize)},
        {"nativeCompanionExchange", "(ILjava/lang/String;)Ljava/lang/String;",
         reinterpret_cast<void *>(native_companion_exchange)},
    };
    if (env->RegisterNatives(bridge_cls, methods, 3) != 0) {
        env->ExceptionClear();
        LOGE("RegisterNatives failed on NativeBridge");
        return;
    }

    // Invoke TanukiAgentEntry.init(ClassLoader)
    jstring entry_name = env->NewStringUTF("io.github.tanukisms.agent.TanukiAgentEntry");
    auto entry_cls = static_cast<jclass>(env->CallObjectMethod(agent_cl, load_class, entry_name));
    if (env->ExceptionCheck() || !entry_cls) {
        env->ExceptionClear();
        LOGE("Failed to load TanukiAgentEntry from agent.dex");
        return;
    }
    jmethodID init_mid = env->GetStaticMethodID(entry_cls, "init", "(Ljava/lang/ClassLoader;)V");
    if (!init_mid) {
        env->ExceptionClear();
        LOGE("TanukiAgentEntry.init(ClassLoader) not found");
        return;
    }
    env->CallStaticVoidMethod(entry_cls, init_mid, sys_cl);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        LOGE("Exception inside TanukiAgentEntry.init");
    } else {
        LOGI("TanukiSMS agent initialized inside com.android.phone");
    }
}

class TanukiZygiskModule : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api *api, JNIEnv *env) override {
        api_ = api;
        env_ = env;
        g_api = api;
    }

    void preAppSpecialize(zygisk::AppSpecializeArgs *args) override {
        if (!args || !args->nice_name) {
            api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
            return;
        }
        const char *proc = env_->GetStringUTFChars(args->nice_name, nullptr);
        bool is_phone = (proc != nullptr && std::strcmp(proc, "com.android.phone") == 0);
        if (proc) env_->ReleaseStringUTFChars(args->nice_name, proc);

        if (!is_phone) {
            // DEC-007: Strictly unload from every process other than com.android.phone
            api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
            return;
        }

        target_phone_ = true;
        LOGI("Matched target process com.android.phone (uid=%d)", args->uid);
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs *) override {
        if (!target_phone_) return;

        if (!init_lsplant(env_)) {
            LOGE("Aborting agent load because LSPlant init failed");
            return;
        }

        std::vector<uint8_t> dex_bytes;
        if (!fetch_agent_dex(api_, dex_bytes)) {
            LOGE("Failed to fetch agent.dex from companion");
            return;
        }

        load_and_start_agent(env_, dex_bytes);
    }

    void preServerSpecialize(zygisk::ServerSpecializeArgs *) override {
        api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
    }

private:
    zygisk::Api *api_ = nullptr;
    JNIEnv *env_ = nullptr;
    bool target_phone_ = false;
};

} // namespace

REGISTER_ZYGISK_MODULE(TanukiZygiskModule)
