/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#ifndef UPROOT_GPU_MC_HOST_H
#define UPROOT_GPU_MC_HOST_H

#include "../common/uproot_gpu_ring.h"
#include "../common/mc_proto.h"

/* Probe available host AMediaCodec hardware decoders & encoders (pure lazy dlopen). */
int  ugpu_mc_probe_host(ugpu_mc_probe_rep_t *out);

/* Print CLI probe summary (--probe-codecs [--json]). Returns 0 if codecs available, 1 otherwise. */
int  ugpu_mc_print_probe(int json_mode);

/* Dispatch UGPU_OP_MC_* opcodes (0x6000..0x60FF) on uproot-gpud worker thread. */
void ugpu_host_mc_handle(ugpu_ring_t *r, uint64_t owner_conn, uint32_t op,
                         const void *payload, uint32_t plen);

/* Reclaim all AMediaCodec sessions & memfds owned by a disconnected worker connection
 * (covers both clean disconnect and SIGKILL without disturbing sibling sessions in the same PID). */
void ugpu_host_mc_gc_conn(uint64_t owner_conn);

#endif /* UPROOT_GPU_MC_HOST_H */
