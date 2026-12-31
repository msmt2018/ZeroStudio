/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#define _GNU_SOURCE
#include "uproot_gpu_ring.h"

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#ifndef MSG_CMSG_CLOEXEC
#define MSG_CMSG_CLOEXEC 0x40000000
#endif

#ifndef MSG_NOSIGNAL
#define MSG_NOSIGNAL 0x4000
#endif

#ifndef MFD_CLOEXEC
#define MFD_CLOEXEC       0x0001U
#endif
#ifndef MFD_ALLOW_SEALING
#define MFD_ALLOW_SEALING 0x0002U
#endif
#ifndef F_ADD_SEALS
#define F_ADD_SEALS       1033
#endif
#ifndef F_GET_SEALS
#define F_GET_SEALS       1034
#endif
#ifndef F_SEAL_SEAL
#define F_SEAL_SEAL       0x0001
#endif
#ifndef F_SEAL_SHRINK
#define F_SEAL_SHRINK     0x0002
#endif
#ifndef F_SEAL_GROW
#define F_SEAL_GROW       0x0004
#endif

static inline void ugpu_cpu_relax(void) {
#if defined(__aarch64__)
    __asm__ volatile("yield" ::: "memory");
#elif defined(__x86_64__) || defined(__i386__)
    __asm__ volatile("pause" ::: "memory");
#elif defined(__arm__)
    __asm__ volatile("yield" ::: "memory");
#else
    __asm__ volatile("" ::: "memory");
#endif
}

uint64_t ugpu_now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
}

uint64_t ugpu_spin_ns(void) {
    static _Atomic int inited = 0;
    static _Atomic uint64_t cached_ns = UGPU_SPIN_NS_DEFAULT;
    if (atomic_load_explicit(&inited, memory_order_acquire) == 0) {
        uint64_t ns = UGPU_SPIN_NS_DEFAULT;
        const char *env = getenv("UPROOT_GPU_SPIN_US");
        if (env && env[0] >= '0' && env[0] <= '9') {
            /* Inline decimal parse avoids glibc 2.38+ __isoc23_strtol symbol dependency */
            uint64_t us = 0;
            for (const char *p = env; *p >= '0' && *p <= '9'; p++) {
                us = us * 10ULL + (uint64_t)(*p - '0');
                if (us > 5000ULL) { us = 5000ULL; break; }
            }
            ns = us * 1000ULL;
        }
        atomic_store_explicit(&cached_ns, ns, memory_order_relaxed);
        atomic_store_explicit(&inited, 1, memory_order_release);
        return ns;
    }
    return atomic_load_explicit(&cached_ns, memory_order_relaxed);
}

int ugpu_seal_memfd(int fd) {
    if (fd < 0) return -1;
    int seals = F_SEAL_SHRINK | F_SEAL_GROW | F_SEAL_SEAL;
    return (fcntl(fd, F_ADD_SEALS, seals) == 0) ? 0 : -1;
}

int ugpu_create_memfd(const char *name, size_t size) {
    int fd = -1;
    int allow_seal = 0;
#ifdef __NR_memfd_create
    fd = (int)syscall(__NR_memfd_create, name ? name : "uproot_gpu",
                      MFD_CLOEXEC | MFD_ALLOW_SEALING);
    if (fd >= 0) {
        allow_seal = 1;
    } else if (errno == EINVAL) {
        fd = (int)syscall(__NR_memfd_create, name ? name : "uproot_gpu", MFD_CLOEXEC);
    }
#endif
    if (fd < 0 && (errno == ENOSYS || errno == EPERM || errno == EINVAL)) {
        /* Fallback for Linux < 3.17 or restricted memfd */
        const char *tmp = getenv("TMPDIR");
        if (!tmp || !tmp[0]) tmp = "/tmp";
        char path[256];
        snprintf(path, sizeof(path), "%s/.ugpu_ring_XXXXXX", tmp);
        fd = mkstemp(path);
        if (fd >= 0) {
            unlink(path);
            fcntl(fd, F_SETFD, FD_CLOEXEC);
        }
    }
    if (fd < 0) return -1;
    if (size > 0) {
        if (ftruncate(fd, (off_t)size) != 0) {
            close(fd);
            return -1;
        }
        if (allow_seal) {
            (void)ugpu_seal_memfd(fd);
        }
    }
    return fd;
}

size_t ugpu_fd_size(int fd) {
    if (fd < 0) return 0;
    /*
     * Linux 4.14 ION dma-bufs (e.g. Exynos 9825 gralloc) report fstat().st_size == 0
     * while lseek(fd, 0, SEEK_END) returns the real allocation size.
     * Always query lseek(SEEK_END) first, then fall back to fstat().
     */
    off_t cur = lseek(fd, 0, SEEK_CUR);
    off_t end = lseek(fd, 0, SEEK_END);
    if (end > 0) {
        if (cur >= 0) (void)lseek(fd, cur, SEEK_SET);
        else (void)lseek(fd, 0, SEEK_SET);
        return (size_t)end;
    }
    struct stat st;
    if (fstat(fd, &st) == 0 && st.st_size > 0) {
        return (size_t)st.st_size;
    }
    return 0;
}

int ugpu_send_fds(int sock_fd, const void *data, size_t len, const int *fds, int nfds) {
    if (sock_fd < 0 || nfds < 0 || nfds > 16) return -1;
    uint8_t dummy = 0;
    struct iovec iov;
    iov.iov_base = (void *)(data && len > 0 ? data : &dummy);
    iov.iov_len = (data && len > 0) ? len : 1;

    struct msghdr msg;
    memset(&msg, 0, sizeof(msg));
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;

    char cbuf[CMSG_SPACE(sizeof(int) * 16)];
    if (nfds > 0 && fds) {
        memset(cbuf, 0, sizeof(cbuf));
        msg.msg_control = cbuf;
        msg.msg_controllen = CMSG_SPACE((size_t)nfds * sizeof(int));
        struct cmsghdr *cm = CMSG_FIRSTHDR(&msg);
        cm->cmsg_level = SOL_SOCKET;
        cm->cmsg_type = SCM_RIGHTS;
        cm->cmsg_len = CMSG_LEN((size_t)nfds * sizeof(int));
        memcpy(CMSG_DATA(cm), fds, (size_t)nfds * sizeof(int));
    }

    ssize_t n;
    do {
        n = sendmsg(sock_fd, &msg, MSG_NOSIGNAL);
    } while (n < 0 && errno == EINTR);
    if (n <= 0) return -1;

    /* If payload was longer than first chunk, finish writing remaining bytes */
    size_t sent = (size_t)n;
    const uint8_t *p = (const uint8_t *)iov.iov_base;
    while (sent < iov.iov_len) {
        ssize_t w;
        do {
            w = send(sock_fd, p + sent, iov.iov_len - sent, MSG_NOSIGNAL);
        } while (w < 0 && errno == EINTR);
        if (w <= 0) return -1;
        sent += (size_t)w;
    }
    return 0;
}

static int ugpu_poll_readable(int fd, int timeout_ms) {
    uint64_t deadline = ugpu_now_ns() + (uint64_t)timeout_ms * 1000000ULL;
    for (;;) {
        uint64_t now = ugpu_now_ns();
        if (now >= deadline) return -ETIMEDOUT;
        int rem_ms = (int)((deadline - now + 999999ULL) / 1000000ULL);
        if (rem_ms < 1) rem_ms = 1;
        struct pollfd pfd;
        pfd.fd = fd;
        pfd.events = POLLIN;
        pfd.revents = 0;
        int pr = poll(&pfd, 1, rem_ms);
        if (pr > 0) {
            if (pfd.revents & POLLIN) return 0;
            if (pfd.revents & (POLLHUP | POLLERR | POLLNVAL)) return -EPIPE;
        } else if (pr == 0) {
            return -ETIMEDOUT;
        } else if (errno != EINTR) {
            return -errno;
        }
    }
}

/*
 * Avoid the musl ancillary-header macro's signed/unsigned comparison on
 * Zig cross targets. Traverse the control buffer with explicit size_t bounds.
 */
static struct cmsghdr *ugpu_next_cmsg(const struct msghdr *msg,
                                      const struct cmsghdr *current) {
    if (!msg || !current || !msg->msg_control) return NULL;

    const unsigned char *base = (const unsigned char *)msg->msg_control;
    const uintptr_t base_address = (uintptr_t)base;
    const uintptr_t current_address = (uintptr_t)current;
    if (current_address < base_address) return NULL;

    const uintptr_t raw_offset = current_address - base_address;
    const size_t control_length = (size_t)msg->msg_controllen;
    if (raw_offset > (uintptr_t)control_length) return NULL;

    size_t offset = (size_t)raw_offset;
    if (control_length - offset < sizeof(*current)) return NULL;

    const size_t current_length = (size_t)current->cmsg_len;
    const size_t minimum_length = (size_t)CMSG_LEN(0);
    if (current_length < minimum_length ||
        current_length > control_length - offset) {
        return NULL;
    }

    const size_t aligned_length = (size_t)CMSG_ALIGN(current_length);
    if (aligned_length < current_length ||
        aligned_length > control_length - offset) {
        return NULL;
    }

    offset += aligned_length;
    if (control_length - offset < sizeof(struct cmsghdr)) return NULL;
    return (struct cmsghdr *)(void *)(base + offset);
}

int ugpu_recv_fds(int sock_fd, void *data, size_t len, int *fds, int max_fds, int *out_nfds) {
    if (out_nfds) *out_nfds = 0;
    if (sock_fd < 0) return -1;

    int pr = ugpu_poll_readable(sock_fd, 2000);
    if (pr != 0) return pr;

    uint8_t dummy = 0;
    struct iovec iov;
    iov.iov_base = (data && len > 0) ? data : &dummy;
    iov.iov_len = (data && len > 0) ? len : 1;

    char cbuf[CMSG_SPACE(sizeof(int) * 16)];
    struct msghdr msg;
    memset(&msg, 0, sizeof(msg));
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    msg.msg_control = cbuf;
    msg.msg_controllen = sizeof(cbuf);

    ssize_t n;
    do {
        n = recvmsg(sock_fd, &msg, MSG_CMSG_CLOEXEC);
    } while (n < 0 && errno == EINTR);
    if (n <= 0) return -1;

    int got_fds = 0;
    for (struct cmsghdr *cm = CMSG_FIRSTHDR(&msg);
         cm != NULL;
         cm = ugpu_next_cmsg(&msg, cm)) {
        const size_t cmsg_length = (size_t)cm->cmsg_len;
        const size_t data_offset = (size_t)CMSG_LEN(0);
        if (cmsg_length < data_offset) break;

        if (cm->cmsg_level == SOL_SOCKET && cm->cmsg_type == SCM_RIGHTS) {
            const size_t data_length = cmsg_length - data_offset;
            const int count = (int)(data_length / sizeof(int));
            int *received_fds = (int *)CMSG_DATA(cm);
            for (int i = 0; i < count; i++) {
                if (fds && got_fds < max_fds) {
                    fds[got_fds++] = received_fds[i];
                } else {
                    close(received_fds[i]);
                }
            }
        }
    }
    if (out_nfds) *out_nfds = got_fds;

    size_t recvd = (size_t)n;
    uint8_t *p = (uint8_t *)iov.iov_base;
    while (recvd < iov.iov_len) {
        int rpr = ugpu_poll_readable(sock_fd, 2000);
        if (rpr != 0) {
            for (int i = 0; i < got_fds; i++) close(fds[i]);
            if (out_nfds) *out_nfds = 0;
            return rpr;
        }
        ssize_t r;
        do {
            r = recv(sock_fd, p + recvd, iov.iov_len - recvd, 0);
        } while (r < 0 && errno == EINTR);
        if (r <= 0) {
            for (int i = 0; i < got_fds; i++) close(fds[i]);
            if (out_nfds) *out_nfds = 0;
            return -1;
        }
        recvd += (size_t)r;
    }
    return 0;
}

static inline void ugpu_kick_efd(int efd) {
    uint64_t one = 1;
    ssize_t w;
    do {
        w = write(efd, &one, sizeof(one));
    } while (w < 0 && errno == EINTR);
}

static inline void ugpu_drain_efd(int efd) {
    uint64_t v = 0;
    ssize_t r;
    do {
        r = read(efd, &v, sizeof(v));
    } while (r < 0 && errno == EINTR);
}

static int ugpu_ring_map(ugpu_ring_t *r, size_t total_size) {
    void *p = mmap(NULL, total_size, PROT_READ | PROT_WRITE, MAP_SHARED, r->ring_fd, 0);
    if (p == MAP_FAILED) return -1;
    r->base = (uint8_t *)p;
    r->map_size = total_size;
    r->hdr = (uproot_gpu_ring_hdr_t *)r->base;
    return 0;
}

int ugpu_ring_create_host(ugpu_ring_t *r, int sock_fd, uint32_t host_caps, uint32_t thread_id) {
    memset(r, 0, sizeof(*r));
    r->sock_fd = sock_fd;
    r->ring_fd = -1;
    r->kick_efd = -1;
    r->done_efd = -1;
    r->is_host = 1;

    r->ring_fd = ugpu_create_memfd("uproot_gpu_ring", UGPU_RING_TOTAL_SIZE);
    if (r->ring_fd < 0) goto fail;
    r->kick_efd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    if (r->kick_efd < 0) goto fail;
    r->done_efd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    if (r->done_efd < 0) goto fail;

    if (ugpu_ring_map(r, UGPU_RING_TOTAL_SIZE) != 0) goto fail;

    memset(r->hdr, 0, sizeof(*r->hdr));
    atomic_init(&r->hdr->c2h_head, 0U);
    atomic_init(&r->hdr->c2h_tail, 0U);
    atomic_init(&r->hdr->host_sleeping, 0U);
    atomic_init(&r->hdr->guest_waiting, 0U);
    atomic_init(&r->hdr->h2c_seq, 0U);
    atomic_init(&r->hdr->h2c_len, 0U);
    atomic_init(&r->hdr->h2c_status, 0);
    atomic_init(&r->hdr->h2c_nfds, 0U);

    r->hdr->magic = UPROOT_GPU_MAGIC;
    r->hdr->version = UPROOT_GPU_PROTO_VER;
    r->hdr->total_size = UGPU_RING_TOTAL_SIZE;
    r->hdr->c2h_off = UGPU_C2H_OFF;
    r->hdr->c2h_cap = UGPU_C2H_CAP;
    r->hdr->h2c_off = UGPU_H2C_OFF;
    r->hdr->h2c_cap = UGPU_H2C_CAP;
    r->hdr->bulk_off = UGPU_BULK_OFF;
    r->hdr->bulk_cap = UGPU_BULK_CAP;
    r->hdr->host_caps = host_caps;
    r->hdr->thread_id = thread_id;

    r->c2h_buf = r->base + r->hdr->c2h_off;
    r->c2h_cap = r->hdr->c2h_cap;
    r->h2c_buf = r->base + r->hdr->h2c_off;
    r->h2c_cap = r->hdr->h2c_cap;
    r->bulk_buf = r->base + r->hdr->bulk_off;
    r->bulk_cap = r->hdr->bulk_cap;

    atomic_thread_fence(memory_order_release);

    ugpu_handshake_t hs;
    memset(&hs, 0, sizeof(hs));
    hs.magic = UPROOT_GPU_MAGIC;
    hs.version = UPROOT_GPU_PROTO_VER;
    hs.total_size = UGPU_RING_TOTAL_SIZE;
    hs.host_caps = host_caps;
    hs.thread_id = thread_id;

    int fds[3] = { r->ring_fd, r->kick_efd, r->done_efd };
    if (ugpu_send_fds(sock_fd, &hs, sizeof(hs), fds, 3) != 0) goto fail;
    return 0;

fail:
    ugpu_ring_close(r);
    return -1;
}

int ugpu_ring_connect_guest(ugpu_ring_t *r, int sock_fd, ugpu_handshake_t *out_hs) {
    memset(r, 0, sizeof(*r));
    r->sock_fd = sock_fd;
    r->ring_fd = -1;
    r->kick_efd = -1;
    r->done_efd = -1;
    r->is_host = 0;

    ugpu_handshake_t hs;
    memset(&hs, 0, sizeof(hs));
    int fds[4] = { -1, -1, -1, -1 };
    int nfds = 0;
    if (ugpu_recv_fds(sock_fd, &hs, sizeof(hs), fds, 4, &nfds) != 0) goto fail;
    if (nfds < 3 || hs.magic != UPROOT_GPU_MAGIC || hs.version != UPROOT_GPU_PROTO_VER ||
        hs.total_size < UGPU_RING_HDR_SIZE) {
        for (int i = 0; i < nfds; i++) close(fds[i]);
        goto fail;
    }
    r->ring_fd = fds[0];
    r->kick_efd = fds[1];
    r->done_efd = fds[2];
    for (int i = 3; i < nfds; i++) close(fds[i]);

    if (ugpu_ring_map(r, hs.total_size) != 0) goto fail;
    atomic_thread_fence(memory_order_acquire);
    if (r->hdr->magic != UPROOT_GPU_MAGIC ||
        r->hdr->c2h_off + r->hdr->c2h_cap > hs.total_size ||
        r->hdr->h2c_off + r->hdr->h2c_cap > hs.total_size ||
        r->hdr->bulk_off + r->hdr->bulk_cap > hs.total_size) {
        goto fail;
    }

    r->c2h_buf = r->base + r->hdr->c2h_off;
    r->c2h_cap = r->hdr->c2h_cap;
    r->h2c_buf = r->base + r->hdr->h2c_off;
    r->h2c_cap = r->hdr->h2c_cap;
    r->bulk_buf = r->base + r->hdr->bulk_off;
    r->bulk_cap = r->hdr->bulk_cap;
    r->local_tail = atomic_load_explicit(&r->hdr->c2h_tail, memory_order_acquire);
    r->last_seq = atomic_load_explicit(&r->hdr->h2c_seq, memory_order_acquire);

    if (out_hs) *out_hs = hs;
    return 0;

fail:
    ugpu_ring_close(r);
    return -1;
}

void ugpu_ring_close(ugpu_ring_t *r) {
    if (!r) return;
    if (r->base && r->base != MAP_FAILED && r->map_size > 0) {
        munmap(r->base, r->map_size);
    }
    r->base = NULL;
    r->hdr = NULL;
    r->map_size = 0;
    if (r->ring_fd >= 0) { close(r->ring_fd); r->ring_fd = -1; }
    if (r->kick_efd >= 0) { close(r->kick_efd); r->kick_efd = -1; }
    if (r->done_efd >= 0) { close(r->done_efd); r->done_efd = -1; }
    if (r->sock_fd >= 0) { close(r->sock_fd); r->sock_fd = -1; }
}

static int ugpu_guest_wait_space(ugpu_ring_t *r, uint32_t need) {
    uint32_t cap = r->c2h_cap;
    uint32_t mask = cap - 1U;
    (void)mask;
    uint64_t spin_ns = ugpu_spin_ns();
    uint64_t t0 = 0;
    int kicks = 0;
    for (;;) {
        uint32_t head = atomic_load_explicit(&r->hdr->c2h_head, memory_order_acquire);
        uint32_t used = r->local_tail - head;
        if (cap - used >= need) return 0;

        /* Ensure host is awake to drain the ring */
        if (kicks == 0 || atomic_load_explicit(&r->hdr->host_sleeping, memory_order_acquire) != 0U) {
            ugpu_kick_efd(r->kick_efd);
            kicks++;
        }
        if (spin_ns > 0ULL) {
            if (t0 == 0) t0 = ugpu_now_ns();
            if (ugpu_now_ns() - t0 < spin_ns) {
                ugpu_cpu_relax();
                continue;
            }
        }
        /* Check if peer died while ring is full */
        struct pollfd pfd;
        pfd.fd = r->sock_fd;
        pfd.events = POLLHUP | POLLERR;
        pfd.revents = 0;
        int pr = poll(&pfd, 1, 1);
        if (pr > 0 && (pfd.revents & (POLLHUP | POLLERR | POLLNVAL))) {
            r->peer_dead = 1;
            return -1;
        }
        ugpu_kick_efd(r->kick_efd);
    }
}

void *ugpu_c2h_begin(ugpu_ring_t *r, uint32_t opcode, uint32_t payload_len,
                     uint32_t flags, uint32_t *out_new_tail) {
    if (!r || !r->hdr || r->peer_dead) return NULL;
    uint32_t aligned = UGPU_ALIGN8(payload_len);
    uint32_t pkt_bytes = (uint32_t)sizeof(uproot_gpu_pkt_t) + aligned;
    uint32_t cap = r->c2h_cap;
    if (pkt_bytes > cap / 2U) return NULL;

    uint32_t pos = r->local_tail & (cap - 1U);
    uint32_t rem = cap - pos;
    uint32_t need = pkt_bytes;
    int need_wrap = 0;
    if (rem < pkt_bytes) {
        need_wrap = 1;
        need = rem + pkt_bytes;
    }

    if (ugpu_guest_wait_space(r, need) != 0) return NULL;

    if (need_wrap) {
        /* Emit wrap sentinel filling remainder of ring so real packet starts at offset 0 */
        uproot_gpu_pkt_t *wp = (uproot_gpu_pkt_t *)(r->c2h_buf + pos);
        wp->opcode_flags = UGPU_OP_WRAP;
        wp->payload_len = rem - (uint32_t)sizeof(uproot_gpu_pkt_t);
        r->local_tail += rem;
        pos = 0;
    }

    uproot_gpu_pkt_t *pkt = (uproot_gpu_pkt_t *)(r->c2h_buf + pos);
    pkt->opcode_flags = (opcode & UGPU_OP_MASK) | flags;
    pkt->payload_len = payload_len;
    if (out_new_tail) *out_new_tail = r->local_tail + pkt_bytes;
    return (void *)(pkt + 1);
}

void ugpu_c2h_commit(ugpu_ring_t *r, uint32_t new_tail, int force_kick) {
    r->local_tail = new_tail;
    atomic_store_explicit(&r->hdr->c2h_tail, new_tail, memory_order_release);
    /* Store-load fence ensures we see host_sleeping=1 if host saw old c2h_tail */
    atomic_thread_fence(memory_order_seq_cst);
    if (force_kick || atomic_load_explicit(&r->hdr->host_sleeping, memory_order_acquire) != 0U) {
        ugpu_kick_efd(r->kick_efd);
        r->pending_async = 0;
    } else {
        r->pending_async++;
    }
}

int ugpu_guest_send_async(ugpu_ring_t *r, uint32_t opcode, uint32_t extra_flags,
                          const void *req, uint32_t req_len) {
    uint32_t new_tail = 0;
    void *dst = ugpu_c2h_begin(r, opcode, req_len, extra_flags, &new_tail);
    if (!dst) return -1;
    if (req && req_len > 0) memcpy(dst, req, req_len);
    ugpu_c2h_commit(r, new_tail, 0);
    return 0;
}

int ugpu_ring_check_peer_dead(ugpu_ring_t *r) {
    if (!r || !r->hdr) return 1;
    if (r->peer_dead) return 1;
    if (r->sock_fd < 0) {
        r->peer_dead = 1;
        return 1;
    }
    struct pollfd pfd;
    pfd.fd = r->sock_fd;
    pfd.events = POLLHUP | POLLERR;
    pfd.revents = 0;
    int pr = poll(&pfd, 1, 0);
    if (pr > 0 && (pfd.revents & (POLLHUP | POLLERR | POLLNVAL))) {
        r->peer_dead = 1;
        return 1;
    }
    return 0;
}

int ugpu_guest_call_sync(ugpu_ring_t *r, uint32_t opcode, uint32_t extra_flags,
                         const void *req, uint32_t req_len,
                         const int *send_fds, int send_nfds,
                         const void **out_rep, uint32_t *out_rep_len,
                         int *recv_fds, int max_recv_fds, int *out_recv_nfds) {
    if (out_rep) *out_rep = NULL;
    if (out_rep_len) *out_rep_len = 0;
    if (out_recv_nfds) *out_recv_nfds = 0;
    if (!r || !r->hdr || r->peer_dead) return -1;

    uint32_t flags = extra_flags | UGPU_FLAG_SYNC;
    if (send_nfds > 0 && send_fds) flags |= UGPU_FLAG_SEND_FDS;

    uint32_t expected_seq = r->last_seq + 1U;
    uint32_t new_tail = 0;
    void *dst = ugpu_c2h_begin(r, opcode, req_len, flags, &new_tail);
    if (!dst) return -1;
    if (req && req_len > 0) memcpy(dst, req, req_len);

    if (send_nfds > 0 && send_fds) {
        uint8_t tag = 0x5AU;
        if (ugpu_send_fds(r->sock_fd, &tag, 1, send_fds, send_nfds) != 0) {
            r->peer_dead = 1;
            return -1;
        }
    }

    ugpu_c2h_commit(r, new_tail, 0);

    /* Phase 1: Hybrid spin (default 40 us, tunable via UPROOT_GPU_SPIN_US) for sub-us roundtrip */
    uint64_t spin_ns = ugpu_spin_ns();
    if (spin_ns > 0ULL &&
        atomic_load_explicit(&r->hdr->h2c_seq, memory_order_acquire) != expected_seq) {
        uint64_t t0 = ugpu_now_ns();
        while (atomic_load_explicit(&r->hdr->h2c_seq, memory_order_acquire) != expected_seq) {
            if (ugpu_now_ns() - t0 >= spin_ns) break;
            ugpu_cpu_relax();
        }
    }

    /* Phase 2: Sleep on done_efd + monitor sock_fd for host death */
    while (atomic_load_explicit(&r->hdr->h2c_seq, memory_order_acquire) != expected_seq) {
        atomic_store_explicit(&r->hdr->guest_waiting, 1U, memory_order_relaxed);
        atomic_thread_fence(memory_order_seq_cst);
        if (atomic_load_explicit(&r->hdr->h2c_seq, memory_order_acquire) == expected_seq) {
            atomic_store_explicit(&r->hdr->guest_waiting, 0U, memory_order_relaxed);
            break;
        }
        /* Re-check host_sleeping just in case */
        if (atomic_load_explicit(&r->hdr->host_sleeping, memory_order_acquire) != 0U) {
            ugpu_kick_efd(r->kick_efd);
        }
        struct pollfd pfds[2];
        pfds[0].fd = r->done_efd;
        pfds[0].events = POLLIN;
        pfds[0].revents = 0;
        pfds[1].fd = r->sock_fd;
        pfds[1].events = POLLHUP | POLLERR;
        pfds[1].revents = 0;
        int pr = poll(pfds, 2, 1000);
        if (pr > 0 && (pfds[0].revents & POLLIN)) {
            ugpu_drain_efd(r->done_efd);
        }
        atomic_store_explicit(&r->hdr->guest_waiting, 0U, memory_order_relaxed);
        if (pr > 0 && (pfds[1].revents & (POLLHUP | POLLERR | POLLNVAL))) {
            /* Check one final time in case reply arrived before close */
            if (atomic_load_explicit(&r->hdr->h2c_seq, memory_order_acquire) == expected_seq)
                break;
            r->peer_dead = 1;
            return -1;
        }
    }

    r->last_seq = expected_seq;
    int32_t st = atomic_load_explicit(&r->hdr->h2c_status, memory_order_acquire);
    uint32_t rlen = atomic_load_explicit(&r->hdr->h2c_len, memory_order_acquire);
    uint32_t rnfds = atomic_load_explicit(&r->hdr->h2c_nfds, memory_order_acquire);
    if (rlen > r->h2c_cap) rlen = r->h2c_cap;

    if (rnfds > 0U) {
        uint8_t tag = 0;
        int got = 0;
        if (ugpu_recv_fds(r->sock_fd, &tag, 1, recv_fds, max_recv_fds, &got) != 0) {
            r->peer_dead = 1;
            return -1;
        }
        if (out_recv_nfds) *out_recv_nfds = got;
    }

    if (out_rep) *out_rep = r->h2c_buf;
    if (out_rep_len) *out_rep_len = rlen;
    return st;
}

static int ugpu_host_next_pkt_core(ugpu_ring_t *r, const uproot_gpu_pkt_t **out_pkt,
                                   uproot_gpu_pkt_t *out_hdr,
                                   const uint8_t **out_payload, uint32_t *out_next_head) {
    if (!r || !r->hdr || !r->c2h_buf ||
        r->c2h_cap < (uint32_t)sizeof(uproot_gpu_pkt_t) * 2U ||
        (r->c2h_cap & (r->c2h_cap - 1U)) != 0U) {
        return -EPROTO;
    }
    uint32_t mask = r->c2h_cap - 1U;
    for (;;) {
        uint32_t head = r->local_head;
        uint32_t tail = atomic_load_explicit(&r->hdr->c2h_tail, memory_order_acquire);

        if (head == tail) {
            /* Publish any batched head updates before spinning/sleeping */
            atomic_store_explicit(&r->hdr->c2h_head, head, memory_order_release);

            /* Phase 1: Hybrid spin (default 40 us, tunable via UPROOT_GPU_SPIN_US) — 0 syscall hotpath! */
            uint64_t spin_ns = ugpu_spin_ns();
            if (spin_ns > 0ULL) {
                uint64_t t0 = ugpu_now_ns();
                while (head == tail) {
                    if (ugpu_now_ns() - t0 >= spin_ns) break;
                    ugpu_cpu_relax();
                    tail = atomic_load_explicit(&r->hdr->c2h_tail, memory_order_acquire);
                }
            }
            if (head == tail) {
                /* Phase 2: Publish host_sleeping=1, fence, recheck c2h_tail, sleep on kick_efd */
                atomic_store_explicit(&r->hdr->host_sleeping, 1U, memory_order_relaxed);
                atomic_thread_fence(memory_order_seq_cst);
                tail = atomic_load_explicit(&r->hdr->c2h_tail, memory_order_acquire);
                if (head == tail) {
                    struct pollfd pfds[2];
                    pfds[0].fd = r->kick_efd;
                    pfds[0].events = POLLIN;
                    pfds[0].revents = 0;
                    pfds[1].fd = r->sock_fd;
                    pfds[1].events = POLLHUP | POLLERR;
                    pfds[1].revents = 0;
                    int pr;
                    do {
                        pr = poll(pfds, 2, -1);
                    } while (pr < 0 && errno == EINTR);
                    if (pr > 0 && (pfds[0].revents & POLLIN)) {
                        ugpu_drain_efd(r->kick_efd);
                    }
                    atomic_store_explicit(&r->hdr->host_sleeping, 0U, memory_order_relaxed);
                    if (pr > 0 && (pfds[1].revents & (POLLHUP | POLLERR | POLLNVAL))) {
                        tail = atomic_load_explicit(&r->hdr->c2h_tail, memory_order_acquire);
                        if (head == tail) return 0; /* Clean EOF */
                    }
                    continue;
                }
                atomic_store_explicit(&r->hdr->host_sleeping, 0U, memory_order_relaxed);
            }
        }

        /* Validate unread ring span and header alignment before reading shared memory */
        uint32_t avail = tail - head;
        if (avail < (uint32_t)sizeof(uproot_gpu_pkt_t) || avail > r->c2h_cap) {
            return -EPROTO;
        }
        uint32_t pos = head & mask;
        if ((pos & 7U) != 0U || (uint64_t)pos + sizeof(uproot_gpu_pkt_t) > (uint64_t)r->c2h_cap) {
            return -EPROTO;
        }

        /* Snapshot header fields once from shared memory to prevent TOCTOU double-fetch */
        const uproot_gpu_pkt_t *pkt = (const uproot_gpu_pkt_t *)(r->c2h_buf + pos);
        uint32_t op_flags = __atomic_load_n(&pkt->opcode_flags, __ATOMIC_RELAXED);
        uint32_t plen     = __atomic_load_n(&pkt->payload_len,  __ATOMIC_RELAXED);

        /* Overflow-safe 64-bit framing validation against ring capacity and unread bytes */
        if ((uint64_t)plen > (uint64_t)r->c2h_cap - sizeof(uproot_gpu_pkt_t)) {
            return -EPROTO;
        }
        uint64_t step64 = (uint64_t)sizeof(uproot_gpu_pkt_t) + (((uint64_t)plen + 7ULL) & ~7ULL);
        if (step64 == 0ULL || step64 > (uint64_t)avail ||
            (uint64_t)pos + step64 > (uint64_t)r->c2h_cap) {
            return -EPROTO;
        }
        uint32_t step = (uint32_t)step64;
        uint32_t op = op_flags & UGPU_OP_MASK;

        if (op == UGPU_OP_WRAP) {
            /* Wrap sentinel must consume the exact tail remainder up to c2h_cap */
            if ((uint64_t)pos + step64 != (uint64_t)r->c2h_cap) {
                return -EPROTO;
            }
            r->local_head = head + step;
            atomic_store_explicit(&r->hdr->c2h_head, r->local_head, memory_order_release);
            continue;
        }

        if (out_pkt) *out_pkt = pkt;
        if (out_hdr) {
            out_hdr->opcode_flags = op_flags;
            out_hdr->payload_len  = plen;
        }
        if (out_payload) *out_payload = (const uint8_t *)(pkt + 1);
        if (out_next_head) *out_next_head = head + step;
        return 1;
    }
}

int ugpu_host_next_pkt_snap(ugpu_ring_t *r, uproot_gpu_pkt_t *out_hdr,
                            const uint8_t **out_payload, uint32_t *out_next_head) {
    return ugpu_host_next_pkt_core(r, NULL, out_hdr, out_payload, out_next_head);
}

int ugpu_host_next_pkt(ugpu_ring_t *r, const uproot_gpu_pkt_t **out_pkt,
                       const uint8_t **out_payload, uint32_t *out_next_head) {
    return ugpu_host_next_pkt_core(r, out_pkt, NULL, out_payload, out_next_head);
}

void ugpu_host_consume(ugpu_ring_t *r, uint32_t next_head, int publish_now) {
    r->local_head = next_head;
    if (publish_now || ((next_head & 0x3FFFU) < 128U)) {
        atomic_store_explicit(&r->hdr->c2h_head, next_head, memory_order_release);
    }
}

int ugpu_host_reply(ugpu_ring_t *r, int32_t status, const void *data, uint32_t len,
                    const int *fds, int nfds) {
    if (len > r->h2c_cap) return -1;
    if (data && len > 0 && data != r->h2c_buf) {
        memcpy(r->h2c_buf, data, len);
    }
    atomic_store_explicit(&r->hdr->h2c_status, status, memory_order_relaxed);
    atomic_store_explicit(&r->hdr->h2c_len, len, memory_order_relaxed);
    atomic_store_explicit(&r->hdr->h2c_nfds, (uint32_t)(nfds > 0 ? nfds : 0), memory_order_relaxed);

    /* Ensure c2h_head is visible before publishing reply */
    atomic_store_explicit(&r->hdr->c2h_head, r->local_head, memory_order_release);

    uint32_t next_seq = atomic_load_explicit(&r->hdr->h2c_seq, memory_order_relaxed) + 1U;
    atomic_store_explicit(&r->hdr->h2c_seq, next_seq, memory_order_release);
    atomic_thread_fence(memory_order_seq_cst);

    if (atomic_load_explicit(&r->hdr->guest_waiting, memory_order_acquire) != 0U) {
        ugpu_kick_efd(r->done_efd);
    }

    if (nfds > 0 && fds) {
        uint8_t tag = 0xA5U;
        if (ugpu_send_fds(r->sock_fd, &tag, 1, fds, nfds) != 0) {
            return -1;
        }
    }
    return 0;
}
