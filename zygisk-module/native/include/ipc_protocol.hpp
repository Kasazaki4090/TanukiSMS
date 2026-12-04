#pragma once

#include <cerrno>
#include <cstdint>
#include <cstring>
#include <string>
#include <unistd.h>
#include <vector>

namespace tanuki::ipc {

constexpr uint32_t FRAME_MAGIC = 0x544E4B53u; // "TNKS"
constexpr uint32_t MAX_PAYLOAD_BYTES = 1024u * 1024u; // 1 MB

constexpr uint16_t CMD_PING_STATUS = 0x0001u;
constexpr uint16_t CMD_GET_RULES   = 0x0002u;
constexpr uint16_t CMD_REPORT_EVENT = 0x0003u;
constexpr uint16_t CMD_AUTO_INPUT  = 0x0004u;
// Internal companion command used during postAppSpecialize to stream agent.dex
constexpr uint16_t CMD_GET_AGENT_DEX = 0x00F0u;

constexpr const char *MODULE_VERSION = "0.1.2";
constexpr const char *DATA_ROOT_DIR  = "/data/adb/tanukisms";
constexpr const char *RULES_PATH     = "/data/adb/tanukisms/rules.json";
constexpr const char *STATUS_PATH    = "/data/adb/tanukisms/status.json";
constexpr const char *EVENTS_DIR     = "/data/adb/tanukisms/events";
constexpr const char *LOGS_DIR       = "/data/adb/tanukisms/logs";
constexpr const char *AGENT_DEX_PATH = "/data/adb/modules/tanukisms/agent.dex";

struct FrameHeader {
    uint32_t magic;
    uint16_t cmd;
    uint16_t flags;
    uint32_t payload_len;
} __attribute__((packed));

static_assert(sizeof(FrameHeader) == 12, "FrameHeader must be 12 bytes");

inline bool read_exact(int fd, void *buf, size_t len) {
    auto *p = static_cast<uint8_t *>(buf);
    size_t off = 0;
    while (off < len) {
        ssize_t n = ::read(fd, p + off, len - off);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        off += static_cast<size_t>(n);
    }
    return true;
}

inline bool write_exact(int fd, const void *buf, size_t len) {
    const auto *p = static_cast<const uint8_t *>(buf);
    size_t off = 0;
    while (off < len) {
        ssize_t n = ::write(fd, p + off, len - off);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        off += static_cast<size_t>(n);
    }
    return true;
}

inline bool write_frame(int fd, uint16_t cmd, const void *payload, uint32_t len, uint16_t flags = 0) {
    if (len > MAX_PAYLOAD_BYTES) return false;
    FrameHeader hdr{FRAME_MAGIC, cmd, flags, len};
    if (!write_exact(fd, &hdr, sizeof(hdr))) return false;
    if (len > 0 && !write_exact(fd, payload, len)) return false;
    return true;
}

inline bool write_json_frame(int fd, uint16_t cmd, const std::string &json, uint16_t flags = 0) {
    return write_frame(fd, cmd, json.data(), static_cast<uint32_t>(json.size()), flags);
}

inline bool read_frame(int fd, uint16_t &cmd_out, std::vector<uint8_t> &payload_out, uint32_t max_bytes = MAX_PAYLOAD_BYTES) {
    FrameHeader hdr{};
    if (!read_exact(fd, &hdr, sizeof(hdr))) return false;
    if (hdr.magic != FRAME_MAGIC) return false;
    if (hdr.payload_len > max_bytes) return false;
    cmd_out = hdr.cmd;
    payload_out.resize(hdr.payload_len);
    if (hdr.payload_len > 0 && !read_exact(fd, payload_out.data(), hdr.payload_len)) {
        return false;
    }
    return true;
}

} // namespace tanuki::ipc
