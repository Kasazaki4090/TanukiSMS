#include "ipc_protocol.hpp"
#include "zygisk.hpp"

#include <android/log.h>
#include <cstdint>
#include <cstring>
#include <dlfcn.h>
#include <memory>
#include <mutex>
#include <string>
#include <sys/mman.h>
#include <unistd.h>
#include <vector>

#if defined(TANUKI_HAS_LSPLANT)
#include <lsplant.hpp>
#endif
#if defined(TANUKI_HAS_DOBBY)
#include <dobby.h>
#endif
#if defined(TANUKI_HAS_XDL)
#include "xdl_prefix.h"
#endif

#define LOG_TAG "TanukiSMS-Zygisk"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using namespace tanuki::ipc;

// Persistent companion socket opened in preAppSpecialize and exempted via api->exemptFd().
// Zygisk API (including connectCompanion) is only valid during pre[XXX]Specialize and
// Zygisk unloads itself after post[XXX]Specialize.
std::mutex g_companion_mutex;
int g_companion_fd = -1;
bool g_lsplant_ready = false;

bool companion_exchange_bytes(
    uint16_t cmd,
    const void *req_data,
    uint32_t req_len,
    std::vector<uint8_t> &resp_out,
    uint32_t max_resp_bytes = MAX_PAYLOAD_BYTES) {
    std::lock_guard<std::mutex> lock(g_companion_mutex);
    if (g_companion_fd < 0) {
        LOGE("companion_exchange_bytes: companion fd is closed (cmd=%u)", cmd);
        return false;
    }
    bool ok = write_frame(g_companion_fd, cmd, req_data, req_len);
    uint16_t resp_cmd = 0;
    if (ok) {
        ok = read_frame(g_companion_fd, resp_cmd, resp_out, max_resp_bytes);
    }
    if (!ok) {
        LOGE("companion_exchange_bytes: I/O failed (cmd=%u, errno=%d); closing fd", cmd, errno);
        ::close(g_companion_fd);
        g_companion_fd = -1;
        return false;
    }
    return true;
}

void report_native_status(bool hook_ok, const std::string &detail) {
    std::string escaped;
    escaped.reserve(detail.size());
    for (char c : detail) {
        if (c == '"' || c == '\\' || c == '\n' || c == '\r') {
            escaped.push_back(' ');
        } else {
            escaped.push_back(c);
        }
    }
    std::string json = std::string("{\"sdkInt\":0,\"manufacturer\":\"Android\",\"model\":\"Native\",\"hookOk\":") +
                       (hook_ok ? "true" : "false") + ",\"hookDetail\":\"" + escaped + "\"}";
    std::vector<uint8_t> resp;
    companion_exchange_bytes(CMD_PING_STATUS, json.data(), static_cast<uint32_t>(json.size()), resp);
}

bool fetch_agent_dex(std::vector<uint8_t> &dex_out) {
    constexpr uint32_t MAX_DEX_BYTES = 8u * 1024u * 1024u;
    bool ok = companion_exchange_bytes(CMD_GET_AGENT_DEX, nullptr, 0, dex_out, MAX_DEX_BYTES);
    return ok && !dex_out.empty();
}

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
    std::string req;
    if (payload_jstr != nullptr) {
        const char *utf = env->GetStringUTFChars(payload_jstr, nullptr);
        if (utf) {
            req.assign(utf);
            env->ReleaseStringUTFChars(payload_jstr, utf);
        }
    }

    std::vector<uint8_t> resp_bytes;
    if (!companion_exchange_bytes(
            static_cast<uint16_t>(cmd), req.data(), static_cast<uint32_t>(req.size()), resp_bytes)) {
        return nullptr;
    }
    std::string resp_str(resp_bytes.begin(), resp_bytes.end());
    return env->NewStringUTF(resp_str.c_str());
}

void make_page_rwx(void *target) {
    static const uintptr_t page_size = static_cast<uintptr_t>(::sysconf(_SC_PAGESIZE));
    uintptr_t addr = reinterpret_cast<uintptr_t>(target);
    uintptr_t aligned = addr & ~(page_size - 1);
    ::mprotect(reinterpret_cast<void *>(aligned), page_size * 2, PROT_READ | PROT_WRITE | PROT_EXEC);
}

bool init_lsplant(JNIEnv *env, std::string &err_out) {
#if defined(TANUKI_HAS_LSPLANT) && defined(TANUKI_HAS_DOBBY)
#if !defined(__i386__)
    dobby_enable_near_branch_trampoline();
#endif

    int sym_ok = 0;
    int sym_miss = 0;
    int hook_ok = 0;
    int hook_fail = 0;
    std::string last_miss;

#if defined(TANUKI_HAS_XDL)
    std::unique_ptr<void, decltype(&xdl_close)> art(xdl_open("libart.so", XDL_DEFAULT), &xdl_close);
    if (!art) {
        LOGE("xdl_open(libart.so) failed");
        err_out = "xdl_open_libart_failed";
        return false;
    }
    lsplant::InitInfo init_info{
        .inline_hooker = [&](void *target, void *hooker) -> void * {
            make_page_rwx(target);
            dobby_dummy_func_t backup = nullptr;
            if (DobbyHook(target, reinterpret_cast<dobby_dummy_func_t>(hooker), &backup) == 0) {
                ++hook_ok;
                return reinterpret_cast<void *>(backup);
            }
            ++hook_fail;
            return nullptr;
        },
        .inline_unhooker = [](void *target) -> bool {
            return DobbyDestroy(target) == 0;
        },
        .art_symbol_resolver = [&](std::string_view symbol) -> void * {
            std::string sym(symbol);
            void *addr = xdl_sym(art.get(), sym.c_str(), nullptr);
            if (!addr) {
                addr = xdl_dsym(art.get(), sym.c_str(), nullptr);
            }
            if (addr) {
                ++sym_ok;
            } else {
                ++sym_miss;
                last_miss = sym;
            }
            return addr;
        },
        .art_symbol_prefix_resolver = [&](std::string_view symbol) -> void * {
            std::string sym(symbol);
            void *addr = xdl_sym(art.get(), sym.c_str(), nullptr);
            if (!addr) {
                addr = xdl_dsym_prefix(art.get(), sym.c_str(), nullptr);
            }
            if (addr) {
                ++sym_ok;
            } else {
                ++sym_miss;
                last_miss = sym;
            }
            return addr;
        },
    };
#else
    lsplant::InitInfo init_info{
        .inline_hooker = [&](void *target, void *hooker) -> void * {
            make_page_rwx(target);
            dobby_dummy_func_t backup = nullptr;
            if (DobbyHook(target, reinterpret_cast<dobby_dummy_func_t>(hooker), &backup) == 0) {
                ++hook_ok;
                return reinterpret_cast<void *>(backup);
            }
            ++hook_fail;
            return nullptr;
        },
        .inline_unhooker = [](void *target) -> bool {
            return DobbyDestroy(target) == 0;
        },
        .art_symbol_resolver = [&](std::string_view symbol) -> void * {
            std::string sym(symbol);
            void *addr = DobbySymbolResolver("libart.so", sym.c_str());
            if (addr) {
                ++sym_ok;
            } else {
                ++sym_miss;
                last_miss = sym;
            }
            return addr;
        },
        .art_symbol_prefix_resolver = nullptr,
    };
#endif

    g_lsplant_ready = lsplant::Init(env, init_info);
    LOGI("LSPlant init result: %d (sym_ok=%d sym_miss=%d hook_ok=%d hook_fail=%d)",
         g_lsplant_ready ? 1 : 0, sym_ok, sym_miss, hook_ok, hook_fail);
    if (!g_lsplant_ready) {
        err_out = "lsplant_init_failed:sym_ok=" + std::to_string(sym_ok) +
                  ",sym_miss=" + std::to_string(sym_miss) +
                  ",hook_ok=" + std::to_string(hook_ok) +
                  ",hook_fail=" + std::to_string(hook_fail) +
                  ",last_miss=" + last_miss;
    }
    return g_lsplant_ready;
#else
    LOGW("LSPlant/Dobby disabled at compile time");
    err_out = "lsplant_disabled_at_compile_time";
    return false;
#endif
}

std::string consume_java_exception(JNIEnv *env) {
    if (!env->ExceptionCheck()) return "";
    jthrowable exc = env->ExceptionOccurred();
    env->ExceptionClear();
    if (!exc) return "unknown_java_exception";
    jclass cls = env->GetObjectClass(exc);
    jmethodID to_str = env->GetMethodID(cls, "toString", "()Ljava/lang/String;");
    auto jstr = static_cast<jstring>(env->CallObjectMethod(exc, to_str));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return "java_exception_tostring_failed";
    }
    if (!jstr) return "java_exception";
    const char *utf = env->GetStringUTFChars(jstr, nullptr);
    std::string out = utf ? utf : "java_exception";
    if (utf) env->ReleaseStringUTFChars(jstr, utf);
    for (char &c : out) {
        if (c == '"' || c == '\\' || c == '\n' || c == '\r') c = ' ';
    }
    return out;
}

void load_and_start_agent(JNIEnv *env, const std::vector<uint8_t> &dex_bytes) {
    // Allocate direct ByteBuffer backed by persistent heap copy
    auto *dex_copy = new uint8_t[dex_bytes.size()];
    std::memcpy(dex_copy, dex_bytes.data(), dex_bytes.size());
    jobject byte_buf = env->NewDirectByteBuffer(dex_copy, static_cast<jlong>(dex_bytes.size()));
    if (!byte_buf) {
        LOGE("NewDirectByteBuffer failed");
        delete[] dex_copy;
        report_native_status(false, "new_direct_byte_buffer_failed");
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
        std::string err = "inmemory_dex_cl_failed:" + consume_java_exception(env);
        LOGE("%s", err.c_str());
        report_native_status(false, err);
        return;
    }

    jmethodID load_class = env->GetMethodID(cl_cls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");

    // Register JNI native methods on io.github.tanukisms.agent.NativeBridge
    jstring bridge_name = env->NewStringUTF("io.github.tanukisms.agent.NativeBridge");
    auto bridge_cls = static_cast<jclass>(env->CallObjectMethod(agent_cl, load_class, bridge_name));
    if (env->ExceptionCheck() || !bridge_cls) {
        std::string err = "load_native_bridge_failed:" + consume_java_exception(env);
        LOGE("%s", err.c_str());
        report_native_status(false, err);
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
        std::string err = "register_natives_failed:" + consume_java_exception(env);
        LOGE("%s", err.c_str());
        report_native_status(false, err);
        return;
    }

    // Invoke TanukiAgentEntry.init(ClassLoader)
    jstring entry_name = env->NewStringUTF("io.github.tanukisms.agent.TanukiAgentEntry");
    auto entry_cls = static_cast<jclass>(env->CallObjectMethod(agent_cl, load_class, entry_name));
    if (env->ExceptionCheck() || !entry_cls) {
        std::string err = "load_entry_failed:" + consume_java_exception(env);
        LOGE("%s", err.c_str());
        report_native_status(false, err);
        return;
    }
    jmethodID init_mid = env->GetStaticMethodID(entry_cls, "init", "(Ljava/lang/ClassLoader;)V");
    if (!init_mid) {
        std::string err = "init_method_not_found:" + consume_java_exception(env);
        LOGE("%s", err.c_str());
        report_native_status(false, err);
        return;
    }
    env->CallStaticVoidMethod(entry_cls, init_mid, sys_cl);
    if (env->ExceptionCheck()) {
        std::string err = "entry_init_exception:" + consume_java_exception(env);
        LOGE("%s", err.c_str());
        report_native_status(false, err);
    } else {
        LOGI("TanukiSMS agent initialized inside com.android.phone");
    }
}

class TanukiZygiskModule : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api *api, JNIEnv *env) override {
        api_ = api;
        env_ = env;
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

        // Must connectCompanion() in preAppSpecialize while still in zygote context,
        // and exemptFd() so zygote keeps the socket open across specialization.
        int fd = api_->connectCompanion();
        if (fd < 0) {
            LOGE("connectCompanion failed in preAppSpecialize (errno=%d)", errno);
            return;
        }

        bool exempted = api_->exemptFd(fd);
        {
            std::lock_guard<std::mutex> lock(g_companion_mutex);
            g_companion_fd = fd;
        }
        LOGI("Companion connected in preAppSpecialize (fd=%d, exempted=%d)", fd, exempted ? 1 : 0);

        report_native_status(
            false,
            std::string("pre_specialize_connected:exempt=") + (exempted ? "1" : "0"));

        if (!fetch_agent_dex(agent_dex_bytes_)) {
            LOGE("Failed to fetch agent.dex from companion in preAppSpecialize");
            report_native_status(false, "fetch_agent_dex_failed");
        } else {
            LOGI("Fetched agent.dex (%zu bytes) in preAppSpecialize", agent_dex_bytes_.size());
        }
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs *) override {
        if (!target_phone_) return;

        std::string lsplant_err;
        if (!init_lsplant(env_, lsplant_err)) {
            LOGE("Aborting agent load because LSPlant init failed: %s", lsplant_err.c_str());
            report_native_status(false, lsplant_err);
            return;
        }

        if (agent_dex_bytes_.empty()) {
            LOGE("Aborting agent load because agent.dex was not fetched");
            report_native_status(false, "agent_dex_empty");
            return;
        }

        load_and_start_agent(env_, agent_dex_bytes_);
        agent_dex_bytes_.clear();
        agent_dex_bytes_.shrink_to_fit();
    }

    void preServerSpecialize(zygisk::ServerSpecializeArgs *) override {
        api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
    }

private:
    zygisk::Api *api_ = nullptr;
    JNIEnv *env_ = nullptr;
    bool target_phone_ = false;
    std::vector<uint8_t> agent_dex_bytes_;
};

} // namespace

REGISTER_ZYGISK_MODULE(TanukiZygiskModule)
