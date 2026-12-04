#include "ipc_protocol.hpp"
#include "zygisk.hpp"

#include <android/log.h>
#include <atomic>
#include <cctype>
#include <cerrno>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

#define LOG_TAG "TanukiSMS-Companion"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using namespace tanuki::ipc;

std::atomic<uint64_t> g_event_seq{0};

void ensure_dirs() {
    ::mkdir(DATA_ROOT_DIR, 0700);
    ::chmod(DATA_ROOT_DIR, 0700);
    ::mkdir(EVENTS_DIR, 0700);
    ::chmod(EVENTS_DIR, 0700);
    ::mkdir(LOGS_DIR, 0700);
    ::chmod(LOGS_DIR, 0700);
}

bool read_file_bytes(const char *path, std::vector<uint8_t> &out, size_t max_size) {
    int fd = ::open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    struct stat st{};
    if (::fstat(fd, &st) != 0 || st.st_size < 0 || static_cast<size_t>(st.st_size) > max_size) {
        ::close(fd);
        return false;
    }
    out.resize(static_cast<size_t>(st.st_size));
    bool ok = (st.st_size == 0) || read_exact(fd, out.data(), out.size());
    ::close(fd);
    return ok;
}

bool write_file_atomic_fsync(const std::string &path, const void *data, size_t len) {
    std::string tmp = path + ".tmp";
    int fd = ::open(tmp.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) return false;
    bool ok = (len == 0) || write_exact(fd, data, len);
    if (ok) ok = (::fsync(fd) == 0);
    ::close(fd);
    if (!ok) {
        ::unlink(tmp.c_str());
        return false;
    }
    if (::rename(tmp.c_str(), path.c_str()) != 0) {
        ::unlink(tmp.c_str());
        return false;
    }
    ::chmod(path.c_str(), 0600);
    return true;
}

// Lightweight JSON string/number field extractors (avoids heavy JSON deps in root companion)
std::string extract_json_string(const std::string &json, const std::string &key) {
    std::string needle = "\"" + key + "\"";
    auto pos = json.find(needle);
    if (pos == std::string::npos) return "";
    pos = json.find(':', pos + needle.size());
    if (pos == std::string::npos) return "";
    pos = json.find('"', pos + 1);
    if (pos == std::string::npos) return "";
    auto end = pos + 1;
    while (end < json.size() && json[end] != '"') {
        if (json[end] == '\\' && end + 1 < json.size()) end += 2;
        else ++end;
    }
    if (end >= json.size()) return "";
    return json.substr(pos + 1, end - pos - 1);
}

int64_t extract_json_int64(const std::string &json, const std::string &key, int64_t fallback = 0) {
    std::string needle = "\"" + key + "\"";
    auto pos = json.find(needle);
    if (pos == std::string::npos) return fallback;
    pos = json.find(':', pos + needle.size());
    if (pos == std::string::npos) return fallback;
    ++pos;
    while (pos < json.size() && std::isspace(static_cast<unsigned char>(json[pos]))) ++pos;
    char *endptr = nullptr;
    long long val = std::strtoll(json.c_str() + pos, &endptr, 10);
    return (endptr != json.c_str() + pos) ? static_cast<int64_t>(val) : fallback;
}

bool extract_json_bool(const std::string &json, const std::string &key, bool fallback = false) {
    std::string needle = "\"" + key + "\"";
    auto pos = json.find(needle);
    if (pos == std::string::npos) return fallback;
    pos = json.find(':', pos + needle.size());
    if (pos == std::string::npos) return fallback;
    ++pos;
    while (pos < json.size() && std::isspace(static_cast<unsigned char>(json[pos]))) ++pos;
    if (json.compare(pos, 4, "true") == 0) return true;
    if (json.compare(pos, 5, "false") == 0) return false;
    return fallback;
}

void exec_and_wait(const char *path, char *const argv[]) {
    pid_t pid = ::fork();
    if (pid == 0) {
        int devnull = ::open("/dev/null", O_RDWR);
        if (devnull >= 0) {
            ::dup2(devnull, STDIN_FILENO);
            ::dup2(devnull, STDOUT_FILENO);
            ::dup2(devnull, STDERR_FILENO);
            if (devnull > 2) ::close(devnull);
        }
        ::execv(path, argv);
        ::_exit(127);
    } else if (pid > 0) {
        int status = 0;
        ::waitpid(pid, &status, 0);
    }
}

bool is_safe_otp_code(const std::string &code) {
    if (code.size() < 3 || code.size() > 16) return false;
    for (unsigned char c : code) {
        if (!(std::isalnum(c) || c == '-')) return false;
    }
    return true;
}

bool is_safe_event_id(const std::string &id) {
    if (id.empty() || id.size() > 64) return false;
    for (unsigned char c : id) {
        if (!(std::isalnum(c) || c == '-' || c == '_')) return false;
    }
    return true;
}

void spawn_detached_exec(const char *path, char *const argv[]) {
    pid_t pid = ::fork();
    if (pid == 0) {
        // Double-fork so child is reparented to init and never becomes a zombie
        pid_t inner = ::fork();
        if (inner == 0) {
            int devnull = ::open("/dev/null", O_RDWR);
            if (devnull >= 0) {
                ::dup2(devnull, STDIN_FILENO);
                ::dup2(devnull, STDOUT_FILENO);
                ::dup2(devnull, STDERR_FILENO);
                if (devnull > 2) ::close(devnull);
            }
            ::execv(path, argv);
            ::_exit(127);
        }
        ::_exit(0);
    } else if (pid > 0) {
        int status = 0;
        ::waitpid(pid, &status, 0);
    }
}

void wake_app_receiver(const std::string &event_id) {
    if (!is_safe_event_id(event_id)) return;
    std::string id_copy = event_id;
    char arg0[] = "am";
    char arg1[] = "broadcast";
    char arg2[] = "-a";
    char arg3[] = "io.github.tanukisms.action.NEW_EVENT";
    char arg4[] = "-n";
    char arg5[] = "io.github.tanukisms.app/.receiver.EventWakeReceiver";
    char arg6[] = "--es";
    char arg7[] = "event_id";
    char *argv[] = {arg0, arg1, arg2, arg3, arg4, arg5, arg6, arg7, id_copy.data(), nullptr};
    spawn_detached_exec("/system/bin/am", argv);
}

void append_companion_log(const std::string &msg) {
    ensure_dirs();
    std::string log_path = std::string(LOGS_DIR) + "/companion.log";
    int fd = ::open(log_path.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC, 0600);
    if (fd >= 0) {
        std::string line = msg + "\n";
        write_exact(fd, line.data(), line.size());
        ::close(fd);
    }
}

void handle_ping_status(int fd, const std::string &req_json) {
    ensure_dirs();
    if (!write_file_atomic_fsync(STATUS_PATH, req_json.data(), req_json.size())) {
        append_companion_log("handle_ping_status: write failed errno=" + std::to_string(errno));
    } else {
        append_companion_log("handle_ping_status: wrote status.json ok");
    }
    std::string resp = std::string("{\"ok\":true,\"moduleVersion\":\"") + MODULE_VERSION + "\"}";
    write_json_frame(fd, CMD_PING_STATUS, resp);
}

void handle_get_rules(int fd, const std::string &req_json) {
    ensure_dirs();
    int64_t known = extract_json_int64(req_json, "knownUpdatedAt", 0);
    std::vector<uint8_t> raw;
    if (!read_file_bytes(RULES_PATH, raw, MAX_PAYLOAD_BYTES - 128)) {
        write_json_frame(fd, CMD_GET_RULES, "{\"ok\":true,\"modified\":false}");
        return;
    }
    std::string rules_str(raw.begin(), raw.end());
    int64_t file_updated = extract_json_int64(rules_str, "updatedAt", 1);
    if (known > 0 && file_updated == known) {
        write_json_frame(fd, CMD_GET_RULES, "{\"ok\":true,\"modified\":false}");
        return;
    }
    std::string resp = "{\"ok\":true,\"modified\":true,\"rulesJson\":" + rules_str + "}";
    write_json_frame(fd, CMD_GET_RULES, resp);
}

void handle_report_event(int fd, const std::string &req_json) {
    ensure_dirs();
    std::string event_id = extract_json_string(req_json, "eventId");
    if (!is_safe_event_id(event_id)) {
        auto now_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                          std::chrono::system_clock::now().time_since_epoch())
                          .count();
        event_id = "evt-" + std::to_string(now_ms) + "-" + std::to_string(++g_event_seq);
    }
    auto now_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                      std::chrono::system_clock::now().time_since_epoch())
                      .count();
    std::string out_path = std::string(EVENTS_DIR) + "/pending_" + std::to_string(now_ms) + "_" + event_id + ".json";

    if (!write_file_atomic_fsync(out_path, req_json.data(), req_json.size())) {
        LOGE("Failed to persist event %s", event_id.c_str());
        write_json_frame(fd, CMD_REPORT_EVENT, "{\"ok\":false,\"error\":\"persist_failed\"}");
        return;
    }

    // ACK_OK strictly AFTER fsync so com.android.phone never drops an unpersisted SMS
    std::string resp = "{\"ok\":true,\"eventId\":\"" + event_id + "\"}";
    write_json_frame(fd, CMD_REPORT_EVENT, resp);

    wake_app_receiver(event_id);
}

void handle_auto_input(int fd, const std::string &req_json) {
    std::string code = extract_json_string(req_json, "code");
    int64_t delay_ms = extract_json_int64(req_json, "delayMs", 200);
    int64_t interval_ms = extract_json_int64(req_json, "intervalMs", 0);
    bool auto_enter = extract_json_bool(req_json, "autoEnter", false);
    if (!is_safe_otp_code(code)) {
        write_json_frame(fd, CMD_AUTO_INPUT, "{\"ok\":false,\"error\":\"invalid_code\"}");
        return;
    }
    if (delay_ms < 0) delay_ms = 0;
    if (delay_ms > 5000) delay_ms = 5000;
    if (interval_ms < 0) interval_ms = 0;
    if (interval_ms > 1000) interval_ms = 1000;

    // ACK immediately, execute delayed input text asynchronously via fork+execv (NO system())
    write_json_frame(fd, CMD_AUTO_INPUT, "{\"ok\":true}");

    pid_t pid = ::fork();
    if (pid == 0) {
        pid_t inner = ::fork();
        if (inner == 0) {
            if (delay_ms > 0) {
                ::usleep(static_cast<useconds_t>(delay_ms * 1000));
            }
            char arg_input[] = "input";
            char arg_text[] = "text";
            if (interval_ms <= 0) {
                std::string code_copy = code;
                char *argv[] = {arg_input, arg_text, code_copy.data(), nullptr};
                exec_and_wait("/system/bin/input", argv);
            } else {
                for (size_t i = 0; i < code.size(); ++i) {
                    char ch_buf[2] = {code[i], '\0'};
                    char *argv[] = {arg_input, arg_text, ch_buf, nullptr};
                    exec_and_wait("/system/bin/input", argv);
                    if (i + 1 < code.size()) {
                        ::usleep(static_cast<useconds_t>(interval_ms * 1000));
                    }
                }
            }
            if (auto_enter) {
                char arg_keyevent[] = "keyevent";
                char arg_enter[] = "66"; // KEYCODE_ENTER
                char *argv[] = {arg_input, arg_keyevent, arg_enter, nullptr};
                exec_and_wait("/system/bin/input", argv);
            }
            ::_exit(0);
        }
        ::_exit(0);
    } else if (pid > 0) {
        int status = 0;
        ::waitpid(pid, &status, 0);
    }
}

void handle_get_agent_dex(int fd) {
    std::vector<uint8_t> dex_bytes;
    constexpr size_t MAX_DEX_BYTES = 8u * 1024u * 1024u; // 8 MB
    if (!read_file_bytes(AGENT_DEX_PATH, dex_bytes, MAX_DEX_BYTES)) {
        LOGE("Failed to read %s (errno=%d)", AGENT_DEX_PATH, errno);
        append_companion_log(std::string("handle_get_agent_dex: failed to read ") + AGENT_DEX_PATH +
                             " errno=" + std::to_string(errno));
        write_frame(fd, CMD_GET_AGENT_DEX, nullptr, 0, 1);
        return;
    }
    append_companion_log("handle_get_agent_dex: sending " + std::to_string(dex_bytes.size()) + " bytes");
    FrameHeader hdr{FRAME_MAGIC, CMD_GET_AGENT_DEX, 0, static_cast<uint32_t>(dex_bytes.size())};
    if (write_exact(fd, &hdr, sizeof(hdr)) && !dex_bytes.empty()) {
        write_exact(fd, dex_bytes.data(), dex_bytes.size());
    }
}

void companion_handler(int client_fd) {
    append_companion_log("companion_handler: connected fd=" + std::to_string(client_fd));
    while (true) {
        uint16_t cmd = 0;
        std::vector<uint8_t> payload;
        if (!read_frame(client_fd, cmd, payload)) {
            append_companion_log("companion_handler: closed fd=" + std::to_string(client_fd) +
                                 " errno=" + std::to_string(errno));
            break;
        }
        append_companion_log("companion_handler: cmd=" + std::to_string(cmd) +
                             " len=" + std::to_string(payload.size()));
        std::string payload_str(payload.begin(), payload.end());
        switch (cmd) {
            case CMD_PING_STATUS:
                handle_ping_status(client_fd, payload_str);
                break;
            case CMD_GET_RULES:
                handle_get_rules(client_fd, payload_str);
                break;
            case CMD_REPORT_EVENT:
                handle_report_event(client_fd, payload_str);
                break;
            case CMD_AUTO_INPUT:
                handle_auto_input(client_fd, payload_str);
                break;
            case CMD_GET_AGENT_DEX:
                handle_get_agent_dex(client_fd);
                break;
            default:
                write_json_frame(client_fd, cmd, "{\"ok\":false,\"error\":\"unknown_cmd\"}");
                break;
        }
    }
    ::close(client_fd);
}

} // namespace

REGISTER_ZYGISK_COMPANION(companion_handler)
