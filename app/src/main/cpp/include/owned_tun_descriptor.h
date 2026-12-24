#pragma once

#include <cstdint>
#include <fcntl.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <unistd.h>
#include <utility>

inline bool ensure_nonblocking_fd(int fd) {
    if (fd < 0) return false;
    const int flags = ::fcntl(fd, F_GETFL, 0);
    if (flags == -1) return false;
    if ((flags & O_NONBLOCK) == 0 && ::fcntl(fd, F_SETFL, flags | O_NONBLOCK) == -1) {
        return false;
    }
    const int verified = ::fcntl(fd, F_GETFL, 0);
    return verified != -1 && (verified & O_NONBLOCK) != 0;
}

struct TrackedSocketFd {
    int fd = -1;
    uint64_t dev = 0;
    uint64_t ino = 0;
};

inline bool capture_socket_identity(int fd, TrackedSocketFd &out) {
    if (fd < 0) return false;
    struct stat st{};
    if (::fstat(fd, &st) != 0 || !S_ISSOCK(st.st_mode)) {
        return false;
    }
    out = TrackedSocketFd{fd, static_cast<uint64_t>(st.st_dev), static_cast<uint64_t>(st.st_ino)};
    return true;
}

inline bool shutdown_if_same_socket(const TrackedSocketFd &entry) {
    if (entry.fd < 0) return false;
    struct stat current{};
    if (::fstat(entry.fd, &current) != 0 || !S_ISSOCK(current.st_mode)) {
        return false;
    }
    if (static_cast<uint64_t>(current.st_dev) != entry.dev ||
        static_cast<uint64_t>(current.st_ino) != entry.ino) {
        return false;
    }
    return ::shutdown(entry.fd, SHUT_RDWR) == 0;
}

// OpenConnect 9.21 borrows externally supplied TUN descriptors when no vpnc
// script is set. This owner stays on the native worker through vpninfo cleanup.
class OwnedTunDescriptor {
public:
    OwnedTunDescriptor() = default;
    OwnedTunDescriptor(const OwnedTunDescriptor &) = delete;
    OwnedTunDescriptor &operator=(const OwnedTunDescriptor &) = delete;
    ~OwnedTunDescriptor() { reset(); }

    void reset(int replacement = -1) {
        const int previous = std::exchange(fd, replacement);
        if (previous >= 0) ::close(previous);
    }

private:
    int fd = -1;
};
