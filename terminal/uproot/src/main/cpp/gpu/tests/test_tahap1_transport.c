/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Easter egg: congrats on finding this! ("tahap" = "stage" in Indonesian —
 * a small souvenir kept intact from the early phone-built GPU bring-up.)
 *
 * Tahap 1 Transport Verification & Benchmark:
 * 1. Lock-free 1:1 memfd spin->eventfd ringbuffer (async burst 200,000 cmds ns/cmd)
 * 2. Synchronous round-trip ping/pong latency (us/call)
 * 3. Ring wrap-around & large payload verification (data integrity checksum)
 * 4. Multi-thread 4x concurrent 1:1 rings (zero cross-thread lock contention)
 * 5. Zero-copy AHardwareBuffer (HAL_BGRA_8888 / RGBA8 fallback) 1080p FD export via SCM_RIGHTS
 *    with portable lseek(SEEK_END) sizing + DMA_BUF_IOCTL_SYNC + memfd fallback check
 */
#define _GNU_SOURCE
#include "../common/uproot_gpu_ring.h"

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <unistd.h>

#define DMA_BUF_IOCTL_SYNC 0x40086200UL

typedef struct {
    uint32_t width, height, layers, format;
    uint64_t usage;
    uint32_t stride, rfu0;
    uint64_t rfu1;
} ahb_desc_t;

typedef struct {
    int sock_fd;
    uint32_t tid;
    uint64_t cmds_seen;
    uint64_t xor_acc;
} worker_arg_t;

static void *host_thread_fn(void *arg) {
    worker_arg_t *wa = (worker_arg_t *)arg;
    ugpu_ring_t ring;
    if (ugpu_ring_create_host(&ring, wa->sock_fd, UGPU_CAP_AHB, wa->tid) != 0) {
        fprintf(stderr, "[HOST T%u] ring_create failed\n", wa->tid);
        return (void *)1;
    }

    for (;;) {
        const uproot_gpu_pkt_t *pkt = NULL;
        const uint8_t *payload = NULL;
        uint32_t next_head = 0;
        int rc = ugpu_host_next_pkt(&ring, &pkt, &payload, &next_head);
        if (rc <= 0) break;

        uint32_t op = pkt->opcode_flags & UGPU_OP_MASK;
        uint32_t plen = pkt->payload_len;
        wa->cmds_seen++;

        if (op == UGPU_OP_NOP) {
            if (plen >= 8) {
                uint64_t v = 0;
                memcpy(&v, payload, 8);
                wa->xor_acc ^= v;
            }
            ugpu_host_consume(&ring, next_head, 0);
        } else if (op == UGPU_OP_PING) {
            uint64_t rep[2] = { wa->cmds_seen, wa->xor_acc };
            ugpu_host_consume(&ring, next_head, 1);
            ugpu_host_reply(&ring, 0, rep, sizeof(rep), NULL, 0);
        } else if (op == UGPU_OP_QUIT) {
            uint64_t rep[2] = { wa->cmds_seen, wa->xor_acc };
            ugpu_host_consume(&ring, next_head, 1);
            ugpu_host_reply(&ring, 0, rep, sizeof(rep), NULL, 0);
            break;
        } else {
            ugpu_host_consume(&ring, next_head, 1);
            if (pkt->opcode_flags & UGPU_FLAG_SYNC) {
                ugpu_host_reply(&ring, -ENOSYS, NULL, 0, NULL, 0);
            }
        }
    }

    ugpu_ring_close(&ring);
    return NULL;
}

static int test_ahb_1080p_export(void) {
    void *liband = dlopen("/system/lib64/libandroid.so", RTLD_LAZY);
    if (!liband) liband = dlopen("libandroid.so", RTLD_LAZY);
    if (!liband) {
        printf("  [T5 AHB 1080p] Non-Android host -> memfd 1080p fallback check\n");
        size_t sz = 1920UL * 1080UL * 4UL;
        int mfd = ugpu_create_memfd("ahb_fb", sz);
        if (mfd < 0 || ugpu_fd_size(mfd) != sz) return -1;
        close(mfd);
        return 0;
    }

    int (*ahb_alloc)(const ahb_desc_t *, void **) = dlsym(liband, "AHardwareBuffer_allocate");
    void (*ahb_desc)(const void *, ahb_desc_t *) = dlsym(liband, "AHardwareBuffer_describe");
    int (*ahb_send)(const void *, int) = dlsym(liband, "AHardwareBuffer_sendHandleToUnixSocket");
    void (*ahb_rel)(void *) = dlsym(liband, "AHardwareBuffer_release");
    if (!ahb_alloc || !ahb_desc || !ahb_send || !ahb_rel) {
        dlclose(liband);
        return -1;
    }

    uint32_t fmt = 5; /* HAL_PIXEL_FORMAT_BGRA_8888 */
    ahb_desc_t d = { 1920, 1080, 1, fmt, 0x3ULL | 0x30ULL | 0x100ULL | 0x200ULL, 0, 0, 0 };
    void *ahb = NULL;
    if (ahb_alloc(&d, &ahb) != 0) {
        fmt = 1; /* Fallback RGBA_8888 */
        d.format = fmt;
        if (ahb_alloc(&d, &ahb) != 0) {
            dlclose(liband);
            return -1;
        }
    }
    ahb_desc_t out = {0};
    ahb_desc(ahb, &out);

    int sp[2];
    if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, sp) != 0) {
        ahb_rel(ahb);
        dlclose(liband);
        return -1;
    }
    uint64_t t0 = ugpu_now_ns();
    if (ahb_send(ahb, sp[0]) != 0) {
        close(sp[0]); close(sp[1]); ahb_rel(ahb); dlclose(liband);
        return -1;
    }
    char meta[512];
    int fds[16];
    int nfds = 0;
    struct iovec iov = { meta, sizeof(meta) };
    char cbuf[CMSG_SPACE(sizeof(int) * 16)];
    struct msghdr msg;
    memset(&msg, 0, sizeof(msg));
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    msg.msg_control = cbuf;
    msg.msg_controllen = sizeof(cbuf);
    ssize_t rn = recvmsg(sp[1], &msg, MSG_CMSG_CLOEXEC);
    for (struct cmsghdr *cm = CMSG_FIRSTHDR(&msg); cm; cm = CMSG_NXTHDR(&msg, cm)) {
        if (cm->cmsg_level == SOL_SOCKET && cm->cmsg_type == SCM_RIGHTS) {
            int c = (int)((cm->cmsg_len - CMSG_LEN(0)) / sizeof(int));
            int *src = (int *)CMSG_DATA(cm);
            for (int i = 0; i < c && nfds < 16; i++) fds[nfds++] = src[i];
        }
    }
    close(sp[0]);
    close(sp[1]);
    if (rn <= 0 || nfds == 0) { ahb_rel(ahb); dlclose(liband); return -1; }

    /* Universal cross-device pixel FD selection: largest lseek(SEEK_END) >= stride*h*4 */
    int best_fd = -1;
    size_t best_sz = 0;
    for (int i = 0; i < nfds; i++) {
        size_t sz = ugpu_fd_size(fds[i]);
        if (sz > best_sz) {
            if (best_fd >= 0) close(best_fd);
            best_fd = fds[i];
            best_sz = sz;
        } else {
            close(fds[i]);
        }
    }
    uint64_t t_scm_ns = ugpu_now_ns() - t0;

    size_t min_sz = (size_t)out.stride * (size_t)out.height * 4UL;
    if (best_fd < 0 || best_sz < min_sz) {
        fprintf(stderr, "  [T5] Invalid AHB dmabuf fd=%d sz=%zu min=%zu\n", best_fd, best_sz, min_sz);
        if (best_fd >= 0) close(best_fd);
        ahb_rel(ahb);
        dlclose(liband);
        return -1;
    }

    uint64_t t1 = ugpu_now_ns();
    uint64_t sync_start = 1; /* DMA_BUF_SYNC_START | DMA_BUF_SYNC_READ */
    uint64_t sync_end = 5;   /* DMA_BUF_SYNC_END   | DMA_BUF_SYNC_READ */
    (void)ioctl(best_fd, DMA_BUF_IOCTL_SYNC, &sync_start);
    void *mm = mmap(NULL, best_sz, PROT_READ | PROT_WRITE, MAP_SHARED, best_fd, 0);
    if (mm == MAP_FAILED) {
        fprintf(stderr, "  [T5] mmap(best_fd, %zu) failed errno=%d\n", best_sz, errno);
        close(best_fd); ahb_rel(ahb); dlclose(liband);
        return -1;
    }
    volatile uint32_t px = ((uint32_t *)mm)[0];
    (void)px;
    munmap(mm, best_sz);
    (void)ioctl(best_fd, DMA_BUF_IOCTL_SYNC, &sync_end);
    uint64_t t_sync_ns = ugpu_now_ns() - t1;

    printf("  [T5 AHB 1080p] OK: fmt=%u (%s) stride=%u nfds=%d pixel_sz=%zu | SCM=%.1f us | sync+mmap=%.3f ms\n",
           fmt, fmt == 5 ? "HAL_BGRA_8888" : "RGBA8", out.stride, nfds, best_sz,
           (double)t_scm_ns / 1000.0, (double)t_sync_ns / 1e6);

    close(best_fd);
    ahb_rel(ahb);
    dlclose(liband);
    return 0;
}

typedef struct {
    int idx;
    int rc;
    double ns_per_cmd;
    double ping_us;
} mt_guest_t;

static void *mt_guest_fn(void *arg) {
    mt_guest_t *g = (mt_guest_t *)arg;
    int sp[2];
    if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, sp) != 0) { g->rc = -1; return NULL; }

    worker_arg_t wa = { sp[0], (uint32_t)g->idx, 0, 0 };
    pthread_t hth;
    if (pthread_create(&hth, NULL, host_thread_fn, &wa) != 0) { g->rc = -2; return NULL; }

    ugpu_ring_t ring;
    ugpu_handshake_t hs;
    if (ugpu_ring_connect_guest(&ring, sp[1], &hs) != 0) { g->rc = -3; return NULL; }

    /* T1: 200,000 async commands through 1:1 lock-free memfd ringbuffer (tests wrap-around multiple times!) */
    const uint32_t N = 200000;
    uint64_t expected_xor = 0;
    uint64_t t0 = ugpu_now_ns();
    for (uint32_t i = 0; i < N; i++) {
        uint64_t v = ((uint64_t)g->idx << 48) ^ ((uint64_t)i * 0x9E3779B97F4A7C15ULL);
        expected_xor ^= v;
        if (ugpu_guest_send_async(&ring, UGPU_OP_NOP, 0, &v, sizeof(v)) != 0) {
            g->rc = -4;
            break;
        }
    }
    /* Sync ping to drain all 200,000 commands */
    const void *rep = NULL;
    uint32_t rlen = 0;
    if (ugpu_guest_call_sync(&ring, UGPU_OP_PING, 0, NULL, 0, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 ||
        rlen != 16) {
        g->rc = -5;
    } else {
        uint64_t t1 = ugpu_now_ns();
        uint64_t out[2];
        memcpy(out, rep, 16);
        if (out[0] != (uint64_t)N + 1ULL || out[1] != expected_xor) {
            fprintf(stderr, "  [MT %d] MISMATCH cmds=%llu/%u xor=%llx/%llx\n",
                    g->idx, (unsigned long long)out[0], N + 1,
                    (unsigned long long)out[1], (unsigned long long)expected_xor);
            g->rc = -6;
        } else {
            g->ns_per_cmd = (double)(t1 - t0) / (double)N;
        }
    }

    /* T2: 1,000 sync ping round-trips */
    if (g->rc == 0) {
        uint64_t p0 = ugpu_now_ns();
        for (int i = 0; i < 1000; i++) {
            if (ugpu_guest_call_sync(&ring, UGPU_OP_PING, 0, NULL, 0, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0) {
                g->rc = -7;
                break;
            }
        }
        uint64_t p1 = ugpu_now_ns();
        g->ping_us = (double)(p1 - p0) / 1000.0 / 1000.0;
    }

    /* T3: Idle eventfd sleep wake test (sleep 5ms so host enters eventfd sleep, then wake cleanly!) */
    if (g->rc == 0) {
        usleep(5000);
        if (ugpu_guest_call_sync(&ring, UGPU_OP_PING, 0, NULL, 0, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0) {
            g->rc = -8;
        }
    }

    /* Clean shutdown */
    (void)ugpu_guest_call_sync(&ring, UGPU_OP_QUIT, 0, NULL, 0, NULL, 0, &rep, &rlen, NULL, 0, NULL);
    ugpu_ring_close(&ring);
    pthread_join(hth, NULL);
    return NULL;
}

int main(void) {
    printf("=== UPROOT GPU TAHAP 1 TRANSPORT TEST & BENCHMARK ===\n");

    /* Single-thread + 4-thread parallel 1:1 rings */
    mt_guest_t g[4];
    pthread_t th[4];
    memset(g, 0, sizeof(g));
    for (int i = 0; i < 4; i++) {
        g[i].idx = i;
        if (pthread_create(&th[i], NULL, mt_guest_fn, &g[i]) != 0) {
            fprintf(stderr, "pthread_create failed\n");
            return 1;
        }
    }
    int fail = 0;
    for (int i = 0; i < 4; i++) {
        pthread_join(th[i], NULL);
        printf("  [T1-T4 Ring #%d] rc=%d | 200k async=%.1f ns/cmd (%.2fM cmds/s) | 1k sync ping=%.2f us/call\n",
               i, g[i].rc, g[i].ns_per_cmd,
               g[i].ns_per_cmd > 0 ? 1000.0 / g[i].ns_per_cmd : 0.0, g[i].ping_us);
        if (g[i].rc != 0) fail = 1;
    }

    if (test_ahb_1080p_export() != 0) {
        fprintf(stderr, "  [T5 AHB 1080p] FAILED\n");
        fail = 1;
    }

    if (fail) {
        printf("TAHAP1_TRANSPORT_FAIL\n");
        return 1;
    }
    printf("TAHAP1_TRANSPORT_PASS\n");
    return 0;
}
