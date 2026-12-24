#include "owned_tun_descriptor.h"

#include <cassert>
#include <cerrno>
#include <fcntl.h>
#include <stdexcept>
#include <sys/socket.h>
#include <unistd.h>

int main() {
    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    {
        OwnedTunDescriptor failed_attempt;
        const int no_descriptor = dup(-1);
        assert(no_descriptor == -1 && errno == EBADF);
        failed_attempt.reset(no_descriptor);
    }
    int duplicate = dup(pair[0]);
    assert(duplicate >= 0);
    {
        OwnedTunDescriptor owner;
        owner.reset(duplicate);
        assert(fcntl(duplicate, F_GETFD) != -1);
        const char sent = 'X';
        char received = 0;
        assert(write(pair[1], &sent, 1) == 1);
        assert(read(duplicate, &received, 1) == 1 && received == sent);
        owner.reset();
        assert(fcntl(duplicate, F_GETFD) == -1 && errno == EBADF);

        // A stale destructor must leave the new resource using the same number open.
        assert(dup2(pair[1], duplicate) == duplicate);
        owner.reset();
    }
    assert(fcntl(duplicate, F_GETFD) != -1);
    close(duplicate);

    duplicate = dup(pair[0]);
    assert(duplicate >= 0);
    try {
        OwnedTunDescriptor owner;
        owner.reset(duplicate);
        throw std::runtime_error("synthetic native startup failure");
    } catch (const std::runtime_error &) {
        assert(fcntl(duplicate, F_GETFD) == -1 && errno == EBADF);
    }
    assert(fcntl(pair[0], F_GETFD) != -1);
    assert(ensure_nonblocking_fd(pair[0]));
    assert((fcntl(pair[0], F_GETFL) & O_NONBLOCK) != 0);
    assert(!ensure_nonblocking_fd(-1));

    // Verify tracked socket identity prevents shutting down a reused FD number.
    int pipe_fds[2];
    assert(pipe(pipe_fds) == 0);
    TrackedSocketFd pipe_identity{};
    assert(!capture_socket_identity(pipe_fds[0], pipe_identity));
    close(pipe_fds[0]);
    close(pipe_fds[1]);

    int sock_a[2];
    int sock_b[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, sock_a) == 0);
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, sock_b) == 0);
    TrackedSocketFd tracked_a{};
    assert(capture_socket_identity(sock_a[0], tracked_a));
    // Close sock_a[0] and reuse the exact same numeric fd for sock_b[0].
    assert(dup2(sock_b[0], sock_a[0]) == sock_a[0]);
    close(sock_b[0]);
    assert(!shutdown_if_same_socket(tracked_a));
    const char ping = 'P';
    char pong = 0;
    assert(write(sock_b[1], &ping, 1) == 1);
    assert(read(sock_a[0], &pong, 1) == 1 && pong == ping);

    TrackedSocketFd tracked_b{};
    assert(capture_socket_identity(sock_a[0], tracked_b));
    assert(shutdown_if_same_socket(tracked_b));
    assert(read(sock_b[1], &pong, 1) == 0);

    close(sock_a[0]);
    close(sock_a[1]);
    close(sock_b[1]);
    close(pair[0]);
    close(pair[1]);
}
