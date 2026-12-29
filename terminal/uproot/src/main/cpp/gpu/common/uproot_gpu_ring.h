/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#ifndef UPROOT_GPU_RING_H
#define UPROOT_GPU_RING_H

#include <stddef.h>
#include <stdint.h>
#include <sys/types.h>
#include "uproot_gpu_proto.h"

#define UGPU_SPIN_NS_DEFAULT 40000ULL /* 40 us hybrid spin before eventfd sleep */

typedef struct {
    int                   sock_fd;
    int                   ring_fd;
    int                   kick_efd;   /* Guest -> Host wake */
    int                   done_efd;   /* Host  -> Guest wake */
    uint8_t              *base;
    size_t                map_size;
    uproot_gpu_ring_hdr_t *hdr;
    uint8_t              *c2h_buf;
    uint32_t              c2h_cap;
    uint8_t              *h2c_buf;
    uint32_t              h2c_cap;
    uint8_t              *bulk_buf;
    uint32_t              bulk_cap;
    uint32_t              local_tail; /* Guest shadow of c2h_tail */
    uint32_t              local_head; /* Host shadow of c2h_head */
    uint32_t              last_seq;   /* Guest last observed h2c_seq */
    uint32_t              pending_async; /* Batched async count since last wake check */
    int                   is_host;
    int                   peer_dead;
} ugpu_ring_t;

/* Socket FD passing (SCM_RIGHTS) with EINTR safety */
int ugpu_send_fds(int sock_fd, const void *data, size_t len, const int *fds, int nfds);
int ugpu_recv_fds(int sock_fd, void *data, size_t len, int *fds, int max_fds, int *out_nfds);

/* Portable memfd creation (with MFD_ALLOW_SEALING + unlink-tmp fallback for kernels < 3.17) */
int ugpu_create_memfd(const char *name, size_t size);
int ugpu_seal_memfd(int fd);

/* Portable DMA-BUF / file FD byte-size query (lseek SEEK_END first for 4.14 ION!) */
size_t ugpu_fd_size(int fd);

/* Monotonic nanoseconds helper & runtime-tunable hybrid spin window (UPROOT_GPU_SPIN_US) */
uint64_t ugpu_now_ns(void);
uint64_t ugpu_spin_ns(void);

/* Lifecycle */
int  ugpu_ring_create_host(ugpu_ring_t *r, int sock_fd, uint32_t host_caps, uint32_t thread_id);
int  ugpu_ring_connect_guest(ugpu_ring_t *r, int sock_fd, ugpu_handshake_t *out_hs);
void ugpu_ring_close(ugpu_ring_t *r);

/* Guest producer API (C2H) */
void *ugpu_c2h_begin(ugpu_ring_t *r, uint32_t opcode, uint32_t payload_len,
                     uint32_t flags, uint32_t *out_new_tail);
void  ugpu_c2h_commit(ugpu_ring_t *r, uint32_t new_tail, int force_kick);

/* Guest synchronous RPC helper (writes packet, kicks if needed, waits for H2C reply + optional FDs) */
int ugpu_guest_call_sync(ugpu_ring_t *r, uint32_t opcode, uint32_t extra_flags,
                         const void *req, uint32_t req_len,
                         const int *send_fds, int send_nfds,
                         const void **out_rep, uint32_t *out_rep_len,
                         int *recv_fds, int max_recv_fds, int *out_recv_nfds);

/* Guest async fire-and-forget packet helper */
int ugpu_guest_send_async(ugpu_ring_t *r, uint32_t opcode, uint32_t extra_flags,
                          const void *req, uint32_t req_len);

/* Non-blocking peer-death probe (returns 1 if daemon socket closed/HUP, 0 if alive) */
int ugpu_ring_check_peer_dead(ugpu_ring_t *r);

/* Host consumer API (C2H -> H2C) */
/* Returns 1 if packet ready, 0 if peer disconnected / EOF, -EPROTO on framing error, -1 on error */
int  ugpu_host_next_pkt(ugpu_ring_t *r, const uproot_gpu_pkt_t **out_pkt,
                        const uint8_t **out_payload, uint32_t *out_next_head);
int  ugpu_host_next_pkt_snap(ugpu_ring_t *r, uproot_gpu_pkt_t *out_hdr,
                             const uint8_t **out_payload, uint32_t *out_next_head);
void ugpu_host_consume(ugpu_ring_t *r, uint32_t next_head, int publish_now);
int  ugpu_host_reply(ugpu_ring_t *r, int32_t status, const void *data, uint32_t len,
                     const int *fds, int nfds);

#endif /* UPROOT_GPU_RING_H */
