/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 7 Endgame — Freestanding Virtual /dev/dri/renderD128 (virtio-gpu DRM)
 * + Sysfs (/sys/class/drm/renderD128, /sys/dev/char/226:128, virtual PCI 1af4:1050).
 *
 * Active ONLY when (g_state.gpu_enabled & 4U) != 0U (--gpu=drm|virgl|venus).
 * Zero libc dependencies, zero ABI impact (sizeof(ulexec_config_t) == 19036),
 * zero extra BPF instructions when disabled, and zero custom guest .so required.
 */
#include "ulexec.h"
#include "../gpu/common/vdrm_proto.h"

#define VDRM_AF_UNIX         1L
#define VDRM_SOCK_STREAM     1L
#define VDRM_SOCK_CLOEXEC    02000000L
#define VDRM_SOL_SOCKET      1
#define VDRM_SCM_RIGHTS      1
#define VDRM_MSG_NOSIGNAL    0x4000L
#define VDRM_MSG_CMSG_CLOEXEC 0x40000000L
#define VDRM_O_NONBLOCK      04000L
#define VDRM_EPIPE           32
#define VDRM_ENOTTY          25
#define VDRM_R_OK            4
#define VDRM_W_OK            2
#define VDRM_X_OK            1
#define VDRM_S_IFMT          0170000U
#define VDRM_S_IFDIR         0040000U
#define VDRM_S_IFCHR         0020000U
#define VDRM_S_IFREG         0100000U
#define VDRM_S_IFLNK         0120000U

#define VDRM_MAX_SLOTS       16

/* Linux kernel uapi/drm/drm.h + virtgpu_drm.h structs (3-arch ABI exact) */
typedef struct {
    int     version_major;
    int     version_minor;
    int     version_patchlevel;
    size_t  name_len;
    char   *name;
    size_t  date_len;
    char   *date;
    size_t  desc_len;
    char   *desc;
} u_drm_version_t;

typedef struct {
    uint64_t capability;
    uint64_t value;
} u_drm_get_cap_t;

typedef struct {
    uint32_t handle;
    uint32_t pad;
} u_drm_gem_close_t;

typedef struct {
    uint32_t handle;
    uint32_t flags;
    int32_t  fd;
} u_drm_prime_handle_t;

typedef struct {
    uint64_t offset;
    uint32_t handle;
    uint32_t pad;
} u_drm_vg_map_t;

typedef struct {
    uint64_t param;
    uint64_t value;
} u_drm_vg_getparam_t;

typedef struct {
    uint32_t cap_set_id;
    uint32_t cap_set_ver;
    uint64_t addr;
    uint32_t size;
    uint32_t pad;
} u_drm_vg_get_caps_t;

typedef struct {
    uint32_t num_params;
    uint32_t pad;
    uint64_t ctx_set_params;
} u_drm_vg_ctx_init_t;

typedef struct {
    uint32_t blob_mem;
    uint32_t blob_flags;
    uint32_t bo_handle;
    uint32_t res_handle;
    uint64_t size;
    uint32_t pad;
    uint32_t cmd_size;
    uint64_t cmd;
    uint64_t blob_id;
} u_drm_vg_res_blob_t;

typedef struct {
    uint32_t flags;
    uint32_t size;
    uint64_t command;
    uint64_t bo_handles;
    uint32_t num_bo_handles;
    int32_t  fence_fd;
    uint32_t ring_idx;
    uint32_t syncobj_stride;
    uint32_t num_in_syncobjs;
    uint32_t num_out_syncobjs;
    uint64_t in_syncobjs;
    uint64_t out_syncobjs;
} u_drm_vg_execbuf_t;

typedef struct {
    uint32_t handle;
    uint32_t flags;
} u_drm_syncobj_create_t;

typedef struct {
    uint32_t handle;
    uint32_t pad;
} u_drm_syncobj_destroy_t;

typedef struct {
    uint32_t handle;
    uint32_t flags;
    int32_t  fd;
    uint32_t pad;
} u_drm_syncobj_handle_t;

typedef struct {
    uint64_t handles;
    int64_t  timeout_nsec;
    uint32_t count_handles;
    uint32_t flags;
    uint32_t first_signaled;
    uint32_t pad;
    uint64_t deadline_nsec;
} u_drm_syncobj_wait_t;

typedef struct {
    uint64_t handles;
    uint64_t points;
    int64_t  timeout_nsec;
    uint32_t count_handles;
    uint32_t flags;
    uint32_t first_signaled;
    uint32_t pad;
    uint64_t deadline_nsec;
} u_drm_syncobj_timeline_wait_t;

typedef struct {
    uint64_t handles;
    uint32_t count_handles;
    uint32_t pad;
} u_drm_syncobj_array_t;

typedef struct {
    uint64_t handles;
    uint64_t points;
    uint32_t count_handles;
    uint32_t flags;
} u_drm_syncobj_timeline_array_t;

typedef struct {
    uint32_t src_handle;
    uint32_t dst_handle;
    uint64_t src_point;
    uint64_t dst_point;
    uint32_t flags;
    uint32_t pad;
} u_drm_syncobj_transfer_t;

typedef struct {
    uint32_t handle;
    uint32_t flags;
    uint64_t point;
    int32_t  fd;
    uint32_t pad;
} u_drm_syncobj_eventfd_t;

typedef struct {
    void  *iov_base;
    size_t iov_len;
} vdrm_iovec_t;

typedef struct {
    void        *msg_name;
    uint32_t     msg_namelen;
#if defined(__aarch64__) || defined(__x86_64__)
    uint32_t     _pad0;
#endif
    vdrm_iovec_t *msg_iov;
    size_t       msg_iovlen;
    void        *msg_control;
    size_t       msg_controllen;
    int          msg_flags;
#if defined(__aarch64__) || defined(__x86_64__)
    int          _pad1;
#endif
} vdrm_msghdr_t;

typedef struct {
    size_t cmsg_len;
    int    cmsg_level;
    int    cmsg_type;
} vdrm_cmsghdr_t;

typedef struct {
    uint16_t sun_family;
    char     sun_path[108];
} vdrm_sockaddr_un_t;

/* Per-open-file-description context (shared across dup/F_DUPFD_CLOEXEC!) */
typedef struct {
    int               in_use;
    int               refcnt;
    int32_t           owner_pid;
    int               rpc_fd;       /* Internal AF_UNIX socket to uproot-gpud */
    uint32_t          ctx_id;
    uint32_t          capset_mask;
    volatile uint32_t rpc_lock;
} vdrm_ctx_t;

/* Per-guest-FD slot in [ULEXEC_VDRM_FD_BASE .. ULEXEC_VDRM_FD_END] */
typedef struct {
    int in_use;
    int fd;
    int ctx_idx;
} vdrm_fd_slot_t;

static volatile uint32_t g_vdrm_tab_lock = 0U;
static vdrm_ctx_t        g_vdrm_ctxs[VDRM_MAX_SLOTS];
static vdrm_fd_slot_t    g_vdrm_fds[VDRM_MAX_SLOTS];

/* =========================================================================
 * 1. Virtual /dev/dri & /sys PCI/DRM Path Taxonomy
 * ========================================================================= */

typedef enum {
    VDRM_P_NONE = 0,
    VDRM_P_DEV_DRI_DIR,
    VDRM_P_DEV_RENDER,
    VDRM_P_SYS_DEV_DIR,
    VDRM_P_SYS_DEV_CHAR_DIR,
    VDRM_P_SYS_DEV_CHAR_LINK,     /* /sys/dev/char/226:128 -> ../../devices/... */
    VDRM_P_SYS_CLASS_DRM_DIR,
    VDRM_P_SYS_CLASS_DRM_LINK,    /* /sys/class/drm/renderD128 -> ../../devices/... */
    VDRM_P_SYS_BUS_PCI_DEV_LINK,  /* /sys/bus/pci/devices/0000:00:02.0 -> ../../../devices/... */
    VDRM_P_SYS_PCI_ROOT_DIR,      /* /sys/devices/pci0000:00 */
    VDRM_P_SYS_PCI_DEV_DIR,       /* /sys/devices/pci0000:00/0000:00:02.0 */
    VDRM_P_SYS_PCI_SUBSYS_LINK,   /* .../0000:00:02.0/subsystem -> ../../../bus/pci */
    VDRM_P_SYS_PCI_DRM_DIR,       /* .../0000:00:02.0/drm */
    VDRM_P_SYS_PCI_REND_DIR,      /* .../0000:00:02.0/drm/renderD128 */
    VDRM_P_SYS_PCI_REND_DEV_LINK, /* .../renderD128/device -> ../../../0000:00:02.0 */
    VDRM_P_SYS_PCI_REND_SUB_LINK, /* .../renderD128/subsystem -> ../../../../../class/drm */
    VDRM_P_FILE_REND_DEV,         /* "226:128\n" */
    VDRM_P_FILE_REND_UEVENT,      /* "MAJOR=226\nMINOR=128\nDEVNAME=dri/renderD128\n..." */
    VDRM_P_FILE_PCI_VENDOR,       /* "0x1af4\n" */
    VDRM_P_FILE_PCI_DEVICE,       /* "0x1050\n" */
    VDRM_P_FILE_PCI_SUB_VENDOR,   /* "0x1af4\n" */
    VDRM_P_FILE_PCI_SUB_DEVICE,   /* "0x1100\n" */
    VDRM_P_FILE_PCI_REVISION,     /* "0x01\n" */
    VDRM_P_FILE_PCI_CLASS,        /* "0x038000\n" */
    VDRM_P_FILE_PCI_UEVENT,
    VDRM_P_FILE_PCI_CONFIG        /* 256-byte binary PCI config header */
} vdrm_path_kind_t;

static const char k_lnk_to_rend[]      = "../../devices/pci0000:00/0000:00:02.0/drm/renderD128";
static const char k_lnk_to_pci_dev[]   = "../../../devices/pci0000:00/0000:00:02.0";
static const char k_lnk_pci_subsys[]   = "../../../bus/pci";
static const char k_lnk_rend_dev[]     = "../../../0000:00:02.0";
static const char k_lnk_rend_subsys[]  = "../../../../../class/drm";

static const char k_f_rend_dev[]       = "226:128\n";
static const char k_f_rend_uevent[]    = "MAJOR=226\nMINOR=128\nDEVNAME=dri/renderD128\nDEVTYPE=drm_minor\n";
static const char k_f_pci_vendor[]     = "0x1af4\n";
static const char k_f_pci_device[]     = "0x1050\n";
static const char k_f_pci_sub_vendor[] = "0x1af4\n";
static const char k_f_pci_sub_device[] = "0x1100\n";
static const char k_f_pci_revision[]   = "0x01\n";
static const char k_f_pci_class[]      = "0x038000\n";
static const char k_f_pci_uevent[]     =
    "DRIVER=virtio-pci\nPCI_CLASS=38000\nPCI_ID=1AF4:1050\nPCI_SUBSYS_ID=1AF4:1100\nPCI_SLOT_NAME=0000:00:02.0\n";

static void vdrm_build_pci_config(uint8_t cfg[256]) {
    u_memset(cfg, 0, 256U);
    /* 0x00: Vendor ID 0x1AF4 (Red Hat / VirtIO) */
    cfg[0x00] = 0xF4U; cfg[0x01] = 0x1AU;
    /* 0x02: Device ID 0x1050 (virtio-gpu PCI modern) */
    cfg[0x02] = 0x50U; cfg[0x03] = 0x10U;
    /* 0x04: Command = memory space + bus master */
    cfg[0x04] = 0x06U; cfg[0x05] = 0x00U;
    /* 0x08: Revision 0x01, ProgIF 0x00, Subclass 0x80 (Display), Class 0x03 (Display) */
    cfg[0x08] = 0x01U; cfg[0x09] = 0x00U; cfg[0x0A] = 0x80U; cfg[0x0B] = 0x03U;
    /* 0x2C: Subsystem Vendor 0x1AF4, Subsystem Device 0x1100 */
    cfg[0x2C] = 0xF4U; cfg[0x2D] = 0x1AU;
    cfg[0x2E] = 0x00U; cfg[0x2F] = 0x11U;
}

static const char *vdrm_strip_trailing_slash(const char *s, char *buf, size_t cap) {
    size_t n = u_strlen(s);
    while (n > 1U && s[n - 1U] == '/') n--;
    if (n + 1U > cap) return s;
    u_memcpy(buf, s, n);
    buf[n] = '\0';
    return buf;
}

/* Match leaf under PCI device directory (/sys/devices/pci0000:00/0000:00:02.0[/<rest>]) */
static vdrm_path_kind_t vdrm_match_pci_subpath(const char *rest) {
    if (!rest || rest[0] == '\0') return VDRM_P_SYS_PCI_DEV_DIR;
    if (u_strcmp(rest, "subsystem") == 0) return VDRM_P_SYS_PCI_SUBSYS_LINK;
    if (u_strcmp(rest, "vendor") == 0) return VDRM_P_FILE_PCI_VENDOR;
    if (u_strcmp(rest, "device") == 0) return VDRM_P_FILE_PCI_DEVICE;
    if (u_strcmp(rest, "subsystem_vendor") == 0) return VDRM_P_FILE_PCI_SUB_VENDOR;
    if (u_strcmp(rest, "subsystem_device") == 0) return VDRM_P_FILE_PCI_SUB_DEVICE;
    if (u_strcmp(rest, "revision") == 0) return VDRM_P_FILE_PCI_REVISION;
    if (u_strcmp(rest, "class") == 0) return VDRM_P_FILE_PCI_CLASS;
    if (u_strcmp(rest, "uevent") == 0) return VDRM_P_FILE_PCI_UEVENT;
    if (u_strcmp(rest, "config") == 0) return VDRM_P_FILE_PCI_CONFIG;
    if (u_strcmp(rest, "drm") == 0) return VDRM_P_SYS_PCI_DRM_DIR;
    if (u_strcmp(rest, "drm/renderD128") == 0) return VDRM_P_SYS_PCI_REND_DIR;
    if (u_strncmp(rest, "drm/renderD128/", 15U) == 0) {
        const char *r2 = rest + 15U;
        if (u_strcmp(r2, "dev") == 0) return VDRM_P_FILE_REND_DEV;
        if (u_strcmp(r2, "uevent") == 0) return VDRM_P_FILE_REND_UEVENT;
        if (u_strcmp(r2, "device") == 0) return VDRM_P_SYS_PCI_REND_DEV_LINK;
        if (u_strcmp(r2, "subsystem") == 0) return VDRM_P_SYS_PCI_REND_SUB_LINK;
        if (u_strncmp(r2, "device/", 7U) == 0) return vdrm_match_pci_subpath(r2 + 7U);
    }
    return VDRM_P_NONE;
}

static vdrm_path_kind_t vdrm_match_rend_subpath(const char *rest) {
    if (!rest || rest[0] == '\0') return VDRM_P_SYS_PCI_REND_DIR;
    if (u_strcmp(rest, "dev") == 0) return VDRM_P_FILE_REND_DEV;
    if (u_strcmp(rest, "uevent") == 0) return VDRM_P_FILE_REND_UEVENT;
    if (u_strcmp(rest, "device") == 0) return VDRM_P_SYS_PCI_REND_DEV_LINK;
    if (u_strcmp(rest, "subsystem") == 0) return VDRM_P_SYS_PCI_REND_SUB_LINK;
    if (u_strncmp(rest, "device/", 7U) == 0) return vdrm_match_pci_subpath(rest + 7U);
    return VDRM_P_NONE;
}

static vdrm_path_kind_t vdrm_classify_path(const char *vpath) {
    if ((g_state.gpu_enabled & 12U) == 0U || !vpath || vpath[0] != '/') {
        return VDRM_P_NONE;
    }
    char nb[256];
    const char *p = vdrm_strip_trailing_slash(vpath, nb, sizeof(nb));

    if (p[1] == 'd') {
        if (u_strcmp(p, "/dev/dri") == 0) return VDRM_P_DEV_DRI_DIR;
        if (u_strcmp(p, "/dev/dri/renderD128") == 0) return VDRM_P_DEV_RENDER;
        return VDRM_P_NONE;
    }
    if (p[1] != 's' || u_strncmp(p, "/sys/", 5U) != 0) {
        return VDRM_P_NONE;
    }
    const char *s = p + 5U;
    if (u_strcmp(s, "dev") == 0) return VDRM_P_SYS_DEV_DIR;
    if (u_strcmp(s, "dev/char") == 0) return VDRM_P_SYS_DEV_CHAR_DIR;
    if (u_strcmp(s, "dev/char/226:128") == 0) return VDRM_P_SYS_DEV_CHAR_LINK;
    if (u_strncmp(s, "dev/char/226:128/", 17U) == 0) {
        return vdrm_match_rend_subpath(s + 17U);
    }
    if (u_strcmp(s, "class/drm") == 0) return VDRM_P_SYS_CLASS_DRM_DIR;
    if (u_strcmp(s, "class/drm/renderD128") == 0) return VDRM_P_SYS_CLASS_DRM_LINK;
    if (u_strncmp(s, "class/drm/renderD128/", 21U) == 0) {
        return vdrm_match_rend_subpath(s + 21U);
    }
    if (u_strcmp(s, "bus/pci/devices/0000:00:02.0") == 0) return VDRM_P_SYS_BUS_PCI_DEV_LINK;
    if (u_strncmp(s, "bus/pci/devices/0000:00:02.0/", 29U) == 0) {
        return vdrm_match_pci_subpath(s + 29U);
    }
    if (u_strcmp(s, "devices/pci0000:00") == 0) return VDRM_P_SYS_PCI_ROOT_DIR;
    if (u_strcmp(s, "devices/pci0000:00/0000:00:02.0") == 0) return VDRM_P_SYS_PCI_DEV_DIR;
    if (u_strncmp(s, "devices/pci0000:00/0000:00:02.0/", 32U) == 0) {
        return vdrm_match_pci_subpath(s + 32U);
    }
    return VDRM_P_NONE;
}

static const char *vdrm_symlink_target(vdrm_path_kind_t k) {
    switch (k) {
    case VDRM_P_SYS_DEV_CHAR_LINK:
    case VDRM_P_SYS_CLASS_DRM_LINK:   return k_lnk_to_rend;
    case VDRM_P_SYS_BUS_PCI_DEV_LINK: return k_lnk_to_pci_dev;
    case VDRM_P_SYS_PCI_SUBSYS_LINK:  return k_lnk_pci_subsys;
    case VDRM_P_SYS_PCI_REND_DEV_LINK:return k_lnk_rend_dev;
    case VDRM_P_SYS_PCI_REND_SUB_LINK:return k_lnk_rend_subsys;
    default: return NULL;
    }
}

static int vdrm_is_dir_kind(vdrm_path_kind_t k) {
    return (k == VDRM_P_DEV_DRI_DIR ||
            k == VDRM_P_SYS_DEV_DIR ||
            k == VDRM_P_SYS_DEV_CHAR_DIR ||
            k == VDRM_P_SYS_CLASS_DRM_DIR ||
            k == VDRM_P_SYS_PCI_ROOT_DIR ||
            k == VDRM_P_SYS_PCI_DEV_DIR ||
            k == VDRM_P_SYS_PCI_DRM_DIR ||
            k == VDRM_P_SYS_PCI_REND_DIR);
}

static int vdrm_file_bytes(vdrm_path_kind_t k, const uint8_t **out_ptr, size_t *out_len, uint8_t cfg_buf[256]) {
    switch (k) {
    case VDRM_P_FILE_REND_DEV:        *out_ptr = (const uint8_t *)k_f_rend_dev; *out_len = sizeof(k_f_rend_dev) - 1U; return 1;
    case VDRM_P_FILE_REND_UEVENT:     *out_ptr = (const uint8_t *)k_f_rend_uevent; *out_len = sizeof(k_f_rend_uevent) - 1U; return 1;
    case VDRM_P_FILE_PCI_VENDOR:      *out_ptr = (const uint8_t *)k_f_pci_vendor; *out_len = sizeof(k_f_pci_vendor) - 1U; return 1;
    case VDRM_P_FILE_PCI_DEVICE:      *out_ptr = (const uint8_t *)k_f_pci_device; *out_len = sizeof(k_f_pci_device) - 1U; return 1;
    case VDRM_P_FILE_PCI_SUB_VENDOR:  *out_ptr = (const uint8_t *)k_f_pci_sub_vendor; *out_len = sizeof(k_f_pci_sub_vendor) - 1U; return 1;
    case VDRM_P_FILE_PCI_SUB_DEVICE:  *out_ptr = (const uint8_t *)k_f_pci_sub_device; *out_len = sizeof(k_f_pci_sub_device) - 1U; return 1;
    case VDRM_P_FILE_PCI_REVISION:    *out_ptr = (const uint8_t *)k_f_pci_revision; *out_len = sizeof(k_f_pci_revision) - 1U; return 1;
    case VDRM_P_FILE_PCI_CLASS:       *out_ptr = (const uint8_t *)k_f_pci_class; *out_len = sizeof(k_f_pci_class) - 1U; return 1;
    case VDRM_P_FILE_PCI_UEVENT:      *out_ptr = (const uint8_t *)k_f_pci_uevent; *out_len = sizeof(k_f_pci_uevent) - 1U; return 1;
    case VDRM_P_FILE_PCI_CONFIG:      vdrm_build_pci_config(cfg_buf); *out_ptr = cfg_buf; *out_len = 256U; return 1;
    default: return 0;
    }
}

/* =========================================================================
 * 2. Low-Level Freestanding RPC Transport to uproot-gpud
 * ========================================================================= */

static size_t vdrm_cmsg_align(size_t n) {
    size_t a = sizeof(size_t);
    return (n + a - 1U) & ~(a - 1U);
}

static long vdrm_send_msg(int fd, const void *hdr, size_t hlen, const void *pay, size_t plen, int send_fd) {
    vdrm_iovec_t iov[2];
    size_t iovcnt = 1U;
    iov[0].iov_base = (void *)(uintptr_t)hdr;
    iov[0].iov_len = hlen;
    if (plen > 0U && pay) {
        iov[1].iov_base = (void *)(uintptr_t)pay;
        iov[1].iov_len = plen;
        iovcnt = 2U;
    }
    uint8_t cbuf[64];
    u_memset(cbuf, 0, sizeof(cbuf));
    vdrm_msghdr_t msg;
    u_memset(&msg, 0, sizeof(msg));
    msg.msg_iov = iov;
    msg.msg_iovlen = iovcnt;
    if (send_fd >= 0) {
        size_t hdr_al = vdrm_cmsg_align(sizeof(vdrm_cmsghdr_t));
        size_t clen = hdr_al + sizeof(int);
        msg.msg_control = cbuf;
        msg.msg_controllen = vdrm_cmsg_align(clen);
        vdrm_cmsghdr_t *cm = (vdrm_cmsghdr_t *)(void *)cbuf;
        cm->cmsg_len = clen;
        cm->cmsg_level = VDRM_SOL_SOCKET;
        cm->cmsg_type = VDRM_SCM_RIGHTS;
        u_memcpy(cbuf + hdr_al, &send_fd, sizeof(int));
    }

    size_t total = hlen + plen;
    size_t sent = 0U;
    while (sent < total) {
        long n = raw_syscall(U_NR_sendmsg, fd, (long)(uintptr_t)&msg, VDRM_MSG_NOSIGNAL, 0, 0, 0);
        if (n == -U_EINTR) continue;
        if (n <= 0) return (n < 0) ? n : -VDRM_EPIPE;
        sent += (size_t)n;
        msg.msg_control = NULL;
        msg.msg_controllen = 0U;
        if (sent < total) {
            if (sent < hlen) {
                iov[0].iov_base = (uint8_t *)(uintptr_t)hdr + sent;
                iov[0].iov_len = hlen - sent;
            } else {
                size_t po = sent - hlen;
                iov[0].iov_base = (uint8_t *)(uintptr_t)pay + po;
                iov[0].iov_len = plen - po;
                msg.msg_iovlen = 1U;
            }
        }
    }
    return 0;
}

static long vdrm_recv_exact(int fd, void *buf, size_t len, int *out_fd) {
    if (out_fd) *out_fd = -1;
    uint8_t *p = (uint8_t *)buf;
    size_t got = 0U;
    int first = 1;
    while (got < len) {
        vdrm_iovec_t iov = { p + got, len - got };
        uint8_t cbuf[64];
        vdrm_msghdr_t msg;
        u_memset(&msg, 0, sizeof(msg));
        msg.msg_iov = &iov;
        msg.msg_iovlen = 1U;
        if (first && out_fd) {
            msg.msg_control = cbuf;
            msg.msg_controllen = sizeof(cbuf);
        }
        long n = raw_syscall(U_NR_recvmsg, fd, (long)(uintptr_t)&msg, VDRM_MSG_CMSG_CLOEXEC, 0, 0, 0);
        if (n == -U_EINTR) continue;
        if (n <= 0) return (n < 0) ? n : -VDRM_EPIPE;
        if (first && out_fd) {
            first = 0;
            size_t hdr_al = vdrm_cmsg_align(sizeof(vdrm_cmsghdr_t));
            size_t pos = 0U;
            while (pos + sizeof(vdrm_cmsghdr_t) <= msg.msg_controllen) {
                vdrm_cmsghdr_t *cm = (vdrm_cmsghdr_t *)(void *)(cbuf + pos);
                if (cm->cmsg_len < sizeof(vdrm_cmsghdr_t) || pos + cm->cmsg_len > msg.msg_controllen) break;
                if (cm->cmsg_level == VDRM_SOL_SOCKET && cm->cmsg_type == VDRM_SCM_RIGHTS &&
                    cm->cmsg_len >= hdr_al + sizeof(int)) {
                    size_t cnt = (cm->cmsg_len - hdr_al) / sizeof(int);
                    for (size_t i = 0; i < cnt; i++) {
                        int rfd = -1;
                        u_memcpy(&rfd, cbuf + pos + hdr_al + i * sizeof(int), sizeof(int));
                        if (*out_fd < 0) *out_fd = rfd;
                        else if (rfd >= 0) raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
                    }
                }
                pos += vdrm_cmsg_align(cm->cmsg_len);
            }
        }
        got += (size_t)n;
    }
    return 0;
}

static long vdrm_rpc(
    vdrm_ctx_t *ctx,
    uint32_t    op,
    uint32_t    arg0,
    const void *req_pay,
    uint32_t    req_len,
    int         send_fd,
    void       *rep_pay,
    uint32_t    rep_cap,
    uint32_t   *out_rep_len,
    int        *out_recv_fd
) {
    if (out_rep_len) *out_rep_len = 0U;
    if (out_recv_fd) *out_recv_fd = -1;
    if (!ctx || !ctx->in_use || ctx->rpc_fd < 0) return -U_EBADF;

    uint64_t saved_mask = 0ULL;
    u_pid_spin_lock_sig(&ctx->rpc_lock, &saved_mask);

    vdrm_req_hdr_t req;
    req.op = op;
    req.flags = (send_fd >= 0) ? VDRM_MSG_HAS_FD : 0U;
    req.payload_len = req_len;
    req.arg0 = arg0;

    long sr = vdrm_send_msg(ctx->rpc_fd, &req, sizeof(req), req_pay, req_len, send_fd);
    if (sr < 0) {
        u_pid_spin_unlock_sig(&ctx->rpc_lock, saved_mask);
        return sr;
    }

    vdrm_rep_hdr_t rep;
    int rfd = -1;
    long rr = vdrm_recv_exact(ctx->rpc_fd, &rep, sizeof(rep), &rfd);
    if (rr < 0) {
        if (rfd >= 0) raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
        u_pid_spin_unlock_sig(&ctx->rpc_lock, saved_mask);
        return rr;
    }

    if (rep.payload_len > 0U) {
        if (rep_pay && rep.payload_len <= rep_cap) {
            rr = vdrm_recv_exact(ctx->rpc_fd, rep_pay, rep.payload_len, NULL);
            if (rr < 0) {
                if (rfd >= 0) raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
                u_pid_spin_unlock_sig(&ctx->rpc_lock, saved_mask);
                return rr;
            }
            if (out_rep_len) *out_rep_len = rep.payload_len;
        } else {
            /* Drain excess reply bytes safely to keep stream framed */
            uint8_t drain[256];
            uint32_t left = rep.payload_len;
            while (left > 0U) {
                uint32_t chunk = (left > sizeof(drain)) ? (uint32_t)sizeof(drain) : left;
                if (vdrm_recv_exact(ctx->rpc_fd, drain, chunk, NULL) < 0) break;
                left -= chunk;
            }
            if (rep.err == 0) rep.err = -U_EINVAL;
        }
    }

    u_pid_spin_unlock_sig(&ctx->rpc_lock, saved_mask);
    if (out_recv_fd) *out_recv_fd = rfd;
    else if (rfd >= 0) raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
    return (long)rep.err;
}

/* =========================================================================
 * 3. FD Band Management (Guest FDs [VDRM_FD_BASE..END], Internal RPC FDs)
 * ========================================================================= */

int vdrm_is_fd(int fd) {
    if ((g_state.gpu_enabled & 12U) == 0U) return 0;
    return (fd >= ULEXEC_VDRM_FD_BASE && fd <= ULEXEC_VDRM_FD_END) ? 1 : 0;
}

int vdrm_is_internal_fd(int fd) {
    if ((g_state.gpu_enabled & 4U) == 0U) return 0;
    return (fd >= ULEXEC_VDRM_RPC_BASE && fd <= ULEXEC_VDRM_RPC_END) ? 1 : 0;
}

static int32_t vdrm_cur_pid(void) {
    return (int32_t)raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
}

static vdrm_ctx_t *vdrm_lookup_ctx(int fd) {
    if (!vdrm_is_fd(fd)) return NULL;
    int idx = fd - ULEXEC_VDRM_FD_BASE;
    if (idx < 0 || idx >= VDRM_MAX_SLOTS) return NULL;
    if (!g_vdrm_fds[idx].in_use || g_vdrm_fds[idx].fd != fd) return NULL;
    int cidx = g_vdrm_fds[idx].ctx_idx;
    if (cidx < 0 || cidx >= VDRM_MAX_SLOTS || !g_vdrm_ctxs[cidx].in_use) return NULL;
    if (g_vdrm_ctxs[cidx].owner_pid != vdrm_cur_pid()) return NULL;
    return &g_vdrm_ctxs[cidx];
}

static long vdrm_open_render_node(int flags) {
    int vaapi_only = ((g_state.gpu_enabled & 4U) == 0U) ? 1 : 0;
    long sfd = -1;
    vdrm_hello_rep_t hrep;
    u_memset(&hrep, 0, sizeof(hrep));

    int pfd[2] = { -1, -1 };
    long pflags = ((flags & U_O_CLOEXEC) ? U_O_CLOEXEC : 0L) |
                  ((flags & VDRM_O_NONBLOCK) ? VDRM_O_NONBLOCK : 0L);

    if (!vaapi_only) {
        if (g_state.gpu_sock[0] != '/') return -U_ENODEV;

        /* Connect dedicated AF_UNIX RPC channel to uproot-gpud */
        sfd = raw_syscall(U_NR_socket, VDRM_AF_UNIX, VDRM_SOCK_STREAM | VDRM_SOCK_CLOEXEC, 0, 0, 0, 0);
        if (sfd < 0) return sfd;

        vdrm_sockaddr_un_t sa;
        u_memset(&sa, 0, sizeof(sa));
        sa.sun_family = (uint16_t)VDRM_AF_UNIX;
        size_t slen = u_strlen(g_state.gpu_sock);
        if (slen >= sizeof(sa.sun_path)) {
            raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
            return -U_ENAMETOOLONG;
        }
        u_memcpy(sa.sun_path, g_state.gpu_sock, slen + 1U);
        long cr = raw_syscall(U_NR_connect, sfd, (long)(uintptr_t)&sa,
                              (long)(sizeof(sa.sun_family) + slen + 1U), 0, 0, 0);
        if (cr < 0) {
            raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
            return -U_ENODEV;
        }
    }

    /* Create event pipe: guest holds read-end in [VDRM_FD_BASE..END]. */
    if (raw_syscall(U_NR_pipe2, (long)(uintptr_t)pfd, pflags, 0, 0, 0, 0) < 0) {
        if (sfd >= 0) raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }

    if (!vaapi_only) {
        /* Send VDRM_OP_HELLO with pipe write-end */
        vdrm_hello_req_t hreq;
        hreq.magic = UGPU_VDRM_MAGIC;
        hreq.proto_ver = UGPU_VDRM_PROTO_VER;
        hreq.guest_pid = (int32_t)raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        hreq.flags = 1U;
        long sr = vdrm_send_msg((int)sfd, &hreq, sizeof(hreq), NULL, 0U, pfd[1]);
        raw_syscall(U_NR_close, pfd[1], 0, 0, 0, 0, 0);
        if (sr < 0) {
            raw_syscall(U_NR_close, pfd[0], 0, 0, 0, 0, 0);
            raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
            return -U_EIO;
        }

        vdrm_rep_hdr_t rep;
        long rr = vdrm_recv_exact((int)sfd, &rep, sizeof(rep), NULL);
        if (rr == 0 && rep.payload_len == sizeof(hrep)) {
            rr = vdrm_recv_exact((int)sfd, &hrep, sizeof(hrep), NULL);
        }
        if (rr < 0 || rep.err != 0) {
            raw_syscall(U_NR_close, pfd[0], 0, 0, 0, 0, 0);
            raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
            return (rep.err < 0) ? (long)rep.err : -U_ENODEV;
        }
    } else {
        /* VA-API-only render node: close write end immediately (0 host vdrm RPC). */
        raw_syscall(U_NR_close, pfd[1], 0, 0, 0, 0, 0);
    }

    /* Allocate paired guest FD slot + internal RPC slot */
    int max_s = ULEXEC_VDRM_FD_END - ULEXEC_VDRM_FD_BASE + 1;
    if (max_s > VDRM_MAX_SLOTS) max_s = VDRM_MAX_SLOTS;

    int32_t my_pid = vdrm_cur_pid();
    uint64_t saved_mask = 0ULL;
    u_pid_spin_lock_sig(&g_vdrm_tab_lock, &saved_mask);
    /* Reap stale slots inherited across a plain kernel fork() */
    for (int i = 0; i < max_s; i++) {
        if (g_vdrm_ctxs[i].in_use && g_vdrm_ctxs[i].owner_pid != my_pid) {
            if (g_vdrm_ctxs[i].rpc_fd >= 0) {
                raw_syscall(U_NR_close, g_vdrm_ctxs[i].rpc_fd, 0, 0, 0, 0, 0);
            }
            g_vdrm_ctxs[i].in_use = 0;
            g_vdrm_ctxs[i].rpc_fd = -1;
            g_vdrm_ctxs[i].rpc_lock = 0U;
            for (int j = 0; j < max_s; j++) {
                if (g_vdrm_fds[j].in_use && g_vdrm_fds[j].ctx_idx == i) {
                    g_vdrm_fds[j].in_use = 0;
                }
            }
        }
    }
    int fidx = -1, cidx = -1;
    for (int i = 0; i < max_s; i++) {
        if (!g_vdrm_fds[i].in_use) { fidx = i; break; }
    }
    for (int i = 0; i < max_s; i++) {
        if (!g_vdrm_ctxs[i].in_use) { cidx = i; break; }
    }
    if (fidx < 0 || cidx < 0) {
        u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
        raw_syscall(U_NR_close, pfd[0], 0, 0, 0, 0, 0);
        if (sfd >= 0) raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }

    int target_fd = ULEXEC_VDRM_FD_BASE + fidx;
    int target_rpc = vaapi_only ? -1 : (ULEXEC_VDRM_RPC_BASE + cidx);

    long dr1 = raw_syscall(U_NR_dup3, pfd[0], target_fd, (flags & U_O_CLOEXEC) ? U_O_CLOEXEC : 0L, 0, 0, 0);
    raw_syscall(U_NR_close, pfd[0], 0, 0, 0, 0, 0);
    long dr2 = 0;
    if (!vaapi_only) {
        dr2 = raw_syscall(U_NR_dup3, sfd, target_rpc, U_O_CLOEXEC, 0, 0, 0);
        raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
    }

    if (dr1 < 0 || dr2 < 0) {
        if (dr1 >= 0) raw_syscall(U_NR_close, target_fd, 0, 0, 0, 0, 0);
        if (!vaapi_only && dr2 >= 0) raw_syscall(U_NR_close, target_rpc, 0, 0, 0, 0, 0);
        u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
        return -U_EMFILE;
    }

    g_vdrm_ctxs[cidx].in_use = 1;
    g_vdrm_ctxs[cidx].refcnt = 1;
    g_vdrm_ctxs[cidx].owner_pid = my_pid;
    g_vdrm_ctxs[cidx].rpc_fd = target_rpc;
    g_vdrm_ctxs[cidx].ctx_id = hrep.ctx_id;
    g_vdrm_ctxs[cidx].capset_mask = hrep.capset_mask;
    g_vdrm_ctxs[cidx].rpc_lock = 0U;

    g_vdrm_fds[fidx].in_use = 1;
    g_vdrm_fds[fidx].fd = target_fd;
    g_vdrm_fds[fidx].ctx_idx = cidx;
    u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);

    return (long)target_fd;
}

static long vdrm_create_ro_memfd(const uint8_t *data, size_t len, int open_flags) {
    long mfd = raw_syscall(U_NR_memfd_create, (long)(uintptr_t)"vdrm_sys",
                           (open_flags & U_O_CLOEXEC) ? 1L /* MFD_CLOEXEC */ : 0L, 0, 0, 0, 0);
    if (mfd < 0) return mfd;
    size_t off = 0U;
    while (off < len) {
        long wn = raw_syscall(U_NR_write, mfd, (long)(uintptr_t)(data + off), (long)(len - off), 0, 0, 0);
        if (wn == -U_EINTR) continue;
        if (wn <= 0) break;
        off += (size_t)wn;
    }
    raw_syscall(U_NR_lseek, mfd, 0, 0, 0, 0, 0);
    return mfd;
}

__attribute__((noinline))
long vdrm_try_open(const char *vpath, int flags) {
    vdrm_path_kind_t k = vdrm_classify_path(vpath);
    if (k == VDRM_P_NONE) return -U_ENOENT;
    if (k == VDRM_P_DEV_RENDER) {
        if (flags & U_O_DIRECTORY) return -U_ENOTDIR;
        return vdrm_open_render_node(flags);
    }
    if (vdrm_is_dir_kind(k) || vdrm_symlink_target(k) != NULL) {
        /* Handled by vproc virtual dirfd when followed (see vproc.c) */
        return -U_ENOENT;
    }
    uint8_t cfg[256];
    const uint8_t *ptr = NULL;
    size_t len = 0U;
    if (vdrm_file_bytes(k, &ptr, &len, cfg)) {
        if (flags & U_O_DIRECTORY) return -U_ENOTDIR;
        return vdrm_create_ro_memfd(ptr, len, flags);
    }
    return -U_ENOENT;
}

static void vdrm_fill_u_stat(struct u_stat *st, vdrm_path_kind_t k, int nofollow) {
    u_memset(st, 0, sizeof(*st));
    uint64_t ino = 0x71000000ULL + (uint64_t)k;
    st->st_dev = 0x0005U;
    st->st_ino = ino;
#if defined(__arm__)
    st->__st_ino = (uint32_t)ino;
#endif
    st->st_blksize = 4096;

    if (k == VDRM_P_DEV_RENDER) {
        st->st_mode = VDRM_S_IFCHR | 0666U;
        st->st_nlink = 1U;
        st->st_rdev = ((uint64_t)UGPU_VDRM_MAJOR << 8) | (uint64_t)UGPU_VDRM_MINOR;
        return;
    }
    const char *lnk = vdrm_symlink_target(k);
    if (lnk != NULL) {
        if (nofollow) {
            st->st_mode = VDRM_S_IFLNK | 0777U;
            st->st_nlink = 1U;
            st->st_size = (int64_t)u_strlen(lnk);
            return;
        }
        /* Followed symlink targets are all directories */
        st->st_mode = VDRM_S_IFDIR | 0555U;
        st->st_nlink = 2U;
        return;
    }
    if (vdrm_is_dir_kind(k)) {
        st->st_mode = VDRM_S_IFDIR | 0555U;
        st->st_nlink = 2U;
        return;
    }
    uint8_t cfg[256];
    const uint8_t *ptr = NULL;
    size_t len = 0U;
    if (vdrm_file_bytes(k, &ptr, &len, cfg)) {
        st->st_mode = VDRM_S_IFREG | 0444U;
        st->st_nlink = 1U;
        st->st_size = (int64_t)len;
        st->st_blocks = (int64_t)((len + 511U) / 512U);
    }
}

__attribute__((noinline))
long vdrm_try_stat(const char *vpath, int nofollow, void *statbuf) {
    vdrm_path_kind_t k = vdrm_classify_path(vpath);
    if (k == VDRM_P_NONE) return -U_ENOENT;
    if (!statbuf) return -U_EFAULT;
    vdrm_fill_u_stat((struct u_stat *)statbuf, k, nofollow);
    return 0;
}

__attribute__((noinline))
long vdrm_try_statx(const char *vpath, int nofollow, unsigned int mask, void *statxbuf) {
    (void)mask;
    vdrm_path_kind_t k = vdrm_classify_path(vpath);
    if (k == VDRM_P_NONE) return -U_ENOENT;
    if (!statxbuf) return -U_EFAULT;
    struct u_stat st;
    vdrm_fill_u_stat(&st, k, nofollow);
    u_stat_to_statx(&st, (u_statx_t *)statxbuf);
    return 0;
}

__attribute__((noinline))
int vdrm_try_readlink(const char *vpath, long buf_ptr, long bufsz, long *out_ret) {
    vdrm_path_kind_t k = vdrm_classify_path(vpath);
    if (k == VDRM_P_NONE) return 0;
    const char *lnk = vdrm_symlink_target(k);
    if (!lnk) {
        *out_ret = -U_EINVAL;
        return 1;
    }
    if (buf_ptr == 0) { *out_ret = -U_EFAULT; return 1; }
    if (bufsz <= 0)   { *out_ret = -U_EINVAL; return 1; }
    size_t llen = u_strlen(lnk);
    size_t cp = (llen < (size_t)bufsz) ? llen : (size_t)bufsz;
    u_memcpy((void *)(uintptr_t)buf_ptr, lnk, cp);
    *out_ret = (long)cp;
    return 1;
}

__attribute__((noinline))
long vdrm_try_access(const char *vpath, int mode) {
    vdrm_path_kind_t k = vdrm_classify_path(vpath);
    if (k == VDRM_P_NONE) return -U_ENOENT;
    if ((mode & ~(VDRM_R_OK | VDRM_W_OK | VDRM_X_OK)) != 0) return -U_EINVAL;
    if (k == VDRM_P_DEV_RENDER) return ((mode & VDRM_X_OK) != 0) ? -U_EACCES : 0;
    if (vdrm_is_dir_kind(k) || vdrm_symlink_target(k) != NULL) {
        return ((mode & VDRM_W_OK) != 0) ? -U_EACCES : 0;
    }
    return ((mode & (VDRM_W_OK | VDRM_X_OK)) != 0) ? -U_EACCES : 0;
}

__attribute__((noinline))
long vdrm_try_fstat(int fd, void *statbuf) {
    if (!vdrm_lookup_ctx(fd)) return -U_ENOENT;
    if (!statbuf) return -U_EFAULT;
    vdrm_fill_u_stat((struct u_stat *)statbuf, VDRM_P_DEV_RENDER, 0);
    return 0;
}

__attribute__((noinline))
long vdrm_try_fstatx(int fd, unsigned int mask, void *statxbuf) {
    (void)mask;
    if (!vdrm_lookup_ctx(fd)) return -U_ENOENT;
    if (!statxbuf) return -U_EFAULT;
    struct u_stat st;
    vdrm_fill_u_stat(&st, VDRM_P_DEV_RENDER, 0);
    u_stat_to_statx(&st, (u_statx_t *)statxbuf);
    return 0;
}

__attribute__((noinline))
long vdrm_dup_fd(int oldfd, int cloexec) {
    int max_s = ULEXEC_VDRM_FD_END - ULEXEC_VDRM_FD_BASE + 1;
    if (max_s > VDRM_MAX_SLOTS) max_s = VDRM_MAX_SLOTS;

    uint64_t saved_mask = 0ULL;
    u_pid_spin_lock_sig(&g_vdrm_tab_lock, &saved_mask);
    int old_idx = oldfd - ULEXEC_VDRM_FD_BASE;
    if (old_idx < 0 || old_idx >= max_s || !g_vdrm_fds[old_idx].in_use) {
        u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
        return -U_EBADF;
    }
    int cidx = g_vdrm_fds[old_idx].ctx_idx;
    if (cidx < 0 || cidx >= max_s || !g_vdrm_ctxs[cidx].in_use) {
        u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
        return -U_EBADF;
    }
    int nidx = -1;
    for (int i = 0; i < max_s; i++) {
        if (!g_vdrm_fds[i].in_use) { nidx = i; break; }
    }
    if (nidx < 0) {
        u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
        return -U_EMFILE;
    }
    int new_fd = ULEXEC_VDRM_FD_BASE + nidx;
    long dr = raw_syscall(U_NR_dup3, oldfd, new_fd, cloexec ? U_O_CLOEXEC : 0L, 0, 0, 0);
    if (dr < 0) {
        u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
        return dr;
    }
    g_vdrm_fds[nidx].in_use = 1;
    g_vdrm_fds[nidx].fd = new_fd;
    g_vdrm_fds[nidx].ctx_idx = cidx;
    g_vdrm_ctxs[cidx].refcnt++;
    u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
    return (long)new_fd;
}

__attribute__((noinline))
int vdrm_try_close_fd(int fd, long *out_ret) {
    if (!vdrm_is_fd(fd)) return 0;
    int max_s = ULEXEC_VDRM_FD_END - ULEXEC_VDRM_FD_BASE + 1;
    if (max_s > VDRM_MAX_SLOTS) max_s = VDRM_MAX_SLOTS;
    int idx = fd - ULEXEC_VDRM_FD_BASE;
    if (idx < 0 || idx >= max_s) return 0;

    uint64_t saved_mask = 0ULL;
    u_pid_spin_lock_sig(&g_vdrm_tab_lock, &saved_mask);
    if (!g_vdrm_fds[idx].in_use) {
        u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
        return 0;
    }
    int cidx = g_vdrm_fds[idx].ctx_idx;
    g_vdrm_fds[idx].in_use = 0;
    g_vdrm_fds[idx].fd = -1;
    g_vdrm_fds[idx].ctx_idx = -1;
    long cr = raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (cidx >= 0 && cidx < max_s && g_vdrm_ctxs[cidx].in_use) {
        if (g_vdrm_ctxs[cidx].owner_pid != vdrm_cur_pid()) {
            /* Plain fork() child: close child's own rpc_fd copy without affecting parent */
            int rfd = g_vdrm_ctxs[cidx].rpc_fd;
            g_vdrm_ctxs[cidx].in_use = 0;
            g_vdrm_ctxs[cidx].rpc_fd = -1;
            if (rfd >= 0) raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
        } else {
            g_vdrm_ctxs[cidx].refcnt--;
            if (g_vdrm_ctxs[cidx].refcnt <= 0) {
                int rfd = g_vdrm_ctxs[cidx].rpc_fd;
                g_vdrm_ctxs[cidx].in_use = 0;
                g_vdrm_ctxs[cidx].rpc_fd = -1;
                if (rfd >= 0) raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
            }
        }
    }
    u_pid_spin_unlock_sig(&g_vdrm_tab_lock, saved_mask);
    if (out_ret) *out_ret = cr;
    return 1;
}

__attribute__((noinline))
void vdrm_on_fork_child(void) {
    g_vdrm_tab_lock = 0U;
    for (int i = 0; i < VDRM_MAX_SLOTS; i++) {
        if (g_vdrm_ctxs[i].in_use) {
            g_vdrm_ctxs[i].rpc_lock = 0U;
            if (g_vdrm_ctxs[i].rpc_fd >= 0) {
                raw_syscall(U_NR_close, g_vdrm_ctxs[i].rpc_fd, 0, 0, 0, 0, 0);
                g_vdrm_ctxs[i].rpc_fd = -1;
            }
            g_vdrm_ctxs[i].in_use = 0;
        }
        g_vdrm_fds[i].in_use = 0;
    }
}

/* =========================================================================
 * 4. Virtual mmap(vdrm_fd, fake_mmap_offset) -> Zero-Copy Native BO mmap
 * ========================================================================= */

__attribute__((noinline))
long vdrm_mmap(long addr, size_t len, long prot, long flags, int fd, uint64_t offset_bytes) {
    vdrm_ctx_t *ctx = vdrm_lookup_ctx(fd);
    if (!ctx) return -U_EBADF;

    vdrm_get_bo_fd_req_t req = { offset_bytes };
    vdrm_get_bo_fd_rep_t rep;
    u_memset(&rep, 0, sizeof(rep));
    int bo_fd = -1;
    long r = vdrm_rpc(ctx, VDRM_OP_GET_BO_FD, 0U, &req, sizeof(req), -1,
                      &rep, sizeof(rep), NULL, &bo_fd);
    if (r < 0 || bo_fd < 0) {
        if (bo_fd >= 0) raw_syscall(U_NR_close, bo_fd, 0, 0, 0, 0, 0);
        return (r < 0) ? r : -U_EINVAL;
    }

    uint64_t rel_off = (offset_bytes >= rep.bo_base_offset) ? (offset_bytes - rep.bo_base_offset) : 0ULL;
#if defined(__arm__)
    long mr = raw_syscall(U_NR_mmap2, addr, (long)len, prot, flags, bo_fd, (long)(rel_off >> 12));
#else
    long mr = raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, bo_fd, (long)rel_off);
#endif
    /* Linux mmap retains inode reference even after closing bo_fd -> 0 guest FD growth! */
    raw_syscall(U_NR_close, bo_fd, 0, 0, 0, 0, 0);
    return mr;
}

/* =========================================================================
 * 5. Complete Linux DRM + VirtIO-GPU ioctl Dispatcher
 * ========================================================================= */

static void *vdrm_tmp_alloc(size_t sz, ulexec_scratch_t **out_sc, int *out_is_mmap) {
    *out_sc = NULL;
    *out_is_mmap = 0;
    if (sz <= 12288U) {
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (sc) {
            *out_sc = sc;
            return (void *)sc->path_a; /* path_a + path_b + misc = >12 KiB contiguous */
        }
    }
    size_t asz = (sz + 4095U) & ~4095ULL;
    if (asz == 0U) asz = 4096U;
#if defined(__arm__)
    long p = raw_syscall(U_NR_mmap2, 0, (long)asz, U_PROT_READ | U_PROT_WRITE,
                         U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
#else
    long p = raw_syscall(U_NR_mmap, 0, (long)asz, U_PROT_READ | U_PROT_WRITE,
                         U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
#endif
    if (p < 0 && p > -4096L) return NULL;
    *out_is_mmap = 1;
    return (void *)(uintptr_t)p;
}

static void vdrm_tmp_free(void *ptr, size_t sz, ulexec_scratch_t *sc, int is_mmap) {
    if (sc) {
        ulexec_release_scratch(sc);
    } else if (is_mmap && ptr) {
        size_t asz = (sz + 4095U) & ~4095ULL;
        if (asz == 0U) asz = 4096U;
        raw_syscall(U_NR_munmap, (long)(uintptr_t)ptr, (long)asz, 0, 0, 0, 0);
    }
}

__attribute__((noinline))
long vdrm_ioctl(int fd, unsigned long cmd, unsigned long arg) {
    vdrm_ctx_t *ctx = vdrm_lookup_ctx(fd);
    if (!ctx) return -U_EBADF;

    uint32_t ioc_type = (uint32_t)((cmd >> 8) & 0xFFUL);
    uint32_t ioc_nr   = (uint32_t)(cmd & 0xFFUL);
    if (ioc_type != (uint32_t)'d') return -VDRM_ENOTTY;
    if (arg == 0UL) return -U_EFAULT;
    if (ctx->rpc_fd < 0 && ioc_nr != 0x00U && ioc_nr != 0x0CU) {
        return -VDRM_ENOTTY;
    }

    switch (ioc_nr) {
    case 0x00U: { /* DRM_IOCTL_VERSION */
        const char *k_name = (ctx->rpc_fd < 0) ? "uproot" : "virtio_gpu";
        const char *k_date = (ctx->rpc_fd < 0) ? "20260401" : "0";
        const char *k_desc = (ctx->rpc_fd < 0) ? "Uproot VA-API AMediaCodec" : "virtio GPU";
        size_t n_len = u_strlen(k_name);
        size_t d_len = u_strlen(k_date);
        size_t s_len = u_strlen(k_desc);
        u_drm_version_t *v = (u_drm_version_t *)(uintptr_t)arg;
        v->version_major = (ctx->rpc_fd < 0) ? 1 : 0;
        v->version_minor = (ctx->rpc_fd < 0) ? 0 : 1;
        v->version_patchlevel = 0;
        if (v->name && v->name_len > 0U) {
            size_t c = (v->name_len < n_len) ? v->name_len : n_len;
            u_memcpy(v->name, k_name, c);
        }
        v->name_len = n_len;
        if (v->date && v->date_len > 0U) {
            size_t c = (v->date_len < d_len) ? v->date_len : d_len;
            u_memcpy(v->date, k_date, c);
        }
        v->date_len = d_len;
        if (v->desc && v->desc_len > 0U) {
            size_t c = (v->desc_len < s_len) ? v->desc_len : s_len;
            u_memcpy(v->desc, k_desc, c);
        }
        v->desc_len = s_len;
        return 0;
    }

    case 0x0CU: { /* DRM_IOCTL_GET_CAP */
        u_drm_get_cap_t *c = (u_drm_get_cap_t *)(uintptr_t)arg;
        switch (c->capability) {
        case 1ULL:    c->value = 0ULL; break; /* DRM_CAP_DUMB_BUFFER */
        case 5ULL:    c->value = 3ULL; break; /* DRM_CAP_PRIME (IMPORT|EXPORT) */
        case 6ULL:    c->value = 1ULL; break; /* DRM_CAP_TIMESTAMP_MONOTONIC */
        case 0x10ULL: c->value = (ctx->rpc_fd < 0) ? 0ULL : 1ULL; break; /* DRM_CAP_ADDFB2_MODIFIERS */
        case 0x13ULL: c->value = (ctx->rpc_fd < 0) ? 0ULL : 1ULL; break; /* DRM_CAP_SYNCOBJ */
        case 0x14ULL: c->value = (ctx->rpc_fd < 0) ? 0ULL : 1ULL; break; /* DRM_CAP_SYNCOBJ_TIMELINE */
        default:      c->value = 0ULL; break;
        }
        return 0;
    }

    case 0x09U: { /* DRM_IOCTL_GEM_CLOSE */
        if (ctx->rpc_fd < 0) return -VDRM_ENOTTY;
        u_drm_gem_close_t *g = (u_drm_gem_close_t *)(uintptr_t)arg;
        return vdrm_rpc(ctx, VDRM_OP_GEM_CLOSE, g->handle, NULL, 0U, -1, NULL, 0U, NULL, NULL);
    }

    case 0x2DU: { /* DRM_IOCTL_PRIME_HANDLE_TO_FD */
        if (ctx->rpc_fd < 0) return -VDRM_ENOTTY;
        u_drm_prime_handle_t *ph = (u_drm_prime_handle_t *)(uintptr_t)arg;
        int pfd = -1;
        long r = vdrm_rpc(ctx, VDRM_OP_PRIME_HANDLE_TO_FD, ph->handle, NULL, 0U, -1, NULL, 0U, NULL, &pfd);
        if (r < 0 || pfd < 0) return (r < 0) ? r : -U_ENOENT;
        /* Respect DRM_CLOEXEC (O_CLOEXEC = 02000000) */
        if (!(ph->flags & (uint32_t)U_O_CLOEXEC)) {
            raw_syscall(U_NR_fcntl, pfd, U_F_SETFD, 0, 0, 0, 0);
        }
        ph->fd = pfd;
        return 0;
    }

    case 0x2EU: { /* DRM_IOCTL_PRIME_FD_TO_HANDLE */
        if (ctx->rpc_fd < 0) return -VDRM_ENOTTY;
        u_drm_prime_handle_t *ph = (u_drm_prime_handle_t *)(uintptr_t)arg;
        if (ph->fd < 0) return -U_EBADF;
        vdrm_prime_rep_t pr;
        u_memset(&pr, 0, sizeof(pr));
        long r = vdrm_rpc(ctx, VDRM_OP_PRIME_FD_TO_HANDLE, ph->flags, NULL, 0U, ph->fd,
                          &pr, sizeof(pr), NULL, NULL);
        if (r < 0) return r;
        ph->handle = pr.handle;
        return 0;
    }

    case 0x41U: { /* DRM_IOCTL_VIRTGPU_MAP */
        if (ctx->rpc_fd < 0) return -VDRM_ENOTTY;
        u_drm_vg_map_t *m = (u_drm_vg_map_t *)(uintptr_t)arg;
        uint64_t off = 0ULL;
        long r = vdrm_rpc(ctx, VDRM_OP_MAP, m->handle, NULL, 0U, -1, &off, sizeof(off), NULL, NULL);
        if (r < 0) return r;
        m->offset = off;
        return 0;
    }

    case 0x42U: { /* DRM_IOCTL_VIRTGPU_EXECBUFFER */
        if (ctx->rpc_fd < 0) return -VDRM_ENOTTY;
        u_drm_vg_execbuf_t *eb = (u_drm_vg_execbuf_t *)(uintptr_t)arg;
        if (eb->size > VDRM_MAX_PAYLOAD - 4096U || eb->num_bo_handles > 1024U ||
            eb->num_in_syncobjs > 64U || eb->num_out_syncobjs > 64U) {
            return -U_EINVAL;
        }
        size_t bo_bytes = (size_t)eb->num_bo_handles * sizeof(uint32_t);
        size_t in_bytes = (size_t)eb->num_in_syncobjs * sizeof(vdrm_execbuf_syncobj_t);
        size_t out_bytes = (size_t)eb->num_out_syncobjs * sizeof(vdrm_execbuf_syncobj_t);
        size_t tot = sizeof(vdrm_execbuf_req_t) + bo_bytes + in_bytes + out_bytes + (size_t)eb->size;

        ulexec_scratch_t *sc = NULL;
        int is_mm = 0;
        uint8_t *buf = (uint8_t *)vdrm_tmp_alloc(tot, &sc, &is_mm);
        if (!buf) return -U_ENOMEM;

        vdrm_execbuf_req_t hdr;
        hdr.flags = eb->flags;
        hdr.cmd_size = eb->size;
        hdr.ring_idx = eb->ring_idx;
        hdr.num_bo_handles = eb->num_bo_handles;
        hdr.num_in_syncobjs = eb->num_in_syncobjs;
        hdr.num_out_syncobjs = eb->num_out_syncobjs;

        size_t pos = 0U;
        u_memcpy(buf + pos, &hdr, sizeof(hdr)); pos += sizeof(hdr);
        if (bo_bytes > 0U && eb->bo_handles) {
            u_memcpy(buf + pos, (const void *)(uintptr_t)eb->bo_handles, bo_bytes);
            pos += bo_bytes;
        }
        uint32_t sstride = eb->syncobj_stride ? eb->syncobj_stride : (uint32_t)sizeof(vdrm_execbuf_syncobj_t);
        for (uint32_t i = 0U; i < eb->num_in_syncobjs; i++) {
            vdrm_execbuf_syncobj_t s;
            u_memset(&s, 0, sizeof(s));
            size_t cp = (sstride < sizeof(s)) ? sstride : sizeof(s);
            if (eb->in_syncobjs) u_memcpy(&s, (const uint8_t *)(uintptr_t)eb->in_syncobjs + (size_t)i * sstride, cp);
            u_memcpy(buf + pos, &s, sizeof(s)); pos += sizeof(s);
        }
        for (uint32_t i = 0U; i < eb->num_out_syncobjs; i++) {
            vdrm_execbuf_syncobj_t s;
            u_memset(&s, 0, sizeof(s));
            size_t cp = (sstride < sizeof(s)) ? sstride : sizeof(s);
            if (eb->out_syncobjs) u_memcpy(&s, (const uint8_t *)(uintptr_t)eb->out_syncobjs + (size_t)i * sstride, cp);
            u_memcpy(buf + pos, &s, sizeof(s)); pos += sizeof(s);
        }
        if (eb->size > 0U && eb->command) {
            u_memcpy(buf + pos, (const void *)(uintptr_t)eb->command, eb->size);
            pos += eb->size;
        }

        int in_ffd = ((eb->flags & 0x01U /* FENCE_FD_IN */) && eb->fence_fd >= 0) ? eb->fence_fd : -1;
        int out_ffd = -1;
        long r = vdrm_rpc(ctx, VDRM_OP_EXECBUFFER, 0U, buf, (uint32_t)pos, in_ffd,
                          NULL, 0U, NULL, (eb->flags & 0x02U /* FENCE_FD_OUT */) ? &out_ffd : NULL);
        vdrm_tmp_free(buf, tot, sc, is_mm);
        if (r == 0 && (eb->flags & 0x02U)) {
            eb->fence_fd = out_ffd;
        }
        return r;
    }

    case 0x43U: { /* DRM_IOCTL_VIRTGPU_GETPARAM */
        u_drm_vg_getparam_t *gp = (u_drm_vg_getparam_t *)(uintptr_t)arg;
        uint64_t val = 0ULL;
        long r = vdrm_rpc(ctx, VDRM_OP_GETPARAM, 0U, &gp->param, sizeof(gp->param), -1,
                          &val, sizeof(val), NULL, NULL);
        if (r < 0) return r;
        if (gp->value) u_memcpy((void *)(uintptr_t)gp->value, &val, sizeof(val));
        return 0;
    }

    case 0x44U: { /* DRM_IOCTL_VIRTGPU_RESOURCE_CREATE */
        vdrm_res_create_t *rc = (vdrm_res_create_t *)(uintptr_t)arg;
        vdrm_res_create_rep_t rep;
        u_memset(&rep, 0, sizeof(rep));
        long r = vdrm_rpc(ctx, VDRM_OP_RESOURCE_CREATE, 0U, rc, sizeof(*rc), -1,
                          &rep, sizeof(rep), NULL, NULL);
        if (r < 0) return r;
        *rc = rep.rc;
        return 0;
    }

    case 0x45U: { /* DRM_IOCTL_VIRTGPU_RESOURCE_INFO */
        vdrm_res_info_t *ri = (vdrm_res_info_t *)(uintptr_t)arg;
        vdrm_res_info_t out;
        u_memset(&out, 0, sizeof(out));
        long r = vdrm_rpc(ctx, VDRM_OP_RESOURCE_INFO, ri->bo_handle, NULL, 0U, -1,
                          &out, sizeof(out), NULL, NULL);
        if (r < 0) return r;
        *ri = out;
        return 0;
    }

    case 0x46U: /* DRM_IOCTL_VIRTGPU_TRANSFER_FROM_HOST */
    case 0x47U: { /* DRM_IOCTL_VIRTGPU_TRANSFER_TO_HOST */
        vdrm_transfer_req_t *tr = (vdrm_transfer_req_t *)(uintptr_t)arg;
        uint32_t op = (ioc_nr == 0x47U) ? VDRM_OP_TRANSFER_TO_HOST : VDRM_OP_TRANSFER_FROM_HOST;
        return vdrm_rpc(ctx, op, 0U, tr, sizeof(*tr), -1, NULL, 0U, NULL, NULL);
    }

    case 0x48U: { /* DRM_IOCTL_VIRTGPU_WAIT */
        vdrm_wait_req_t *wr = (vdrm_wait_req_t *)(uintptr_t)arg;
        return vdrm_rpc(ctx, VDRM_OP_WAIT, 0U, wr, sizeof(*wr), -1, NULL, 0U, NULL, NULL);
    }

    case 0x49U: { /* DRM_IOCTL_VIRTGPU_GET_CAPS */
        u_drm_vg_get_caps_t *gc = (u_drm_vg_get_caps_t *)(uintptr_t)arg;
        if (gc->size == 0U || gc->size > 65536U || !gc->addr) return -U_EINVAL;
        vdrm_get_caps_req_t req = { gc->cap_set_id, gc->cap_set_ver, gc->size, 0U };
        return vdrm_rpc(ctx, VDRM_OP_GET_CAPS, 0U, &req, sizeof(req), -1,
                        (void *)(uintptr_t)gc->addr, gc->size, NULL, NULL);
    }

    case 0x4AU: { /* DRM_IOCTL_VIRTGPU_RESOURCE_CREATE_BLOB */
        u_drm_vg_res_blob_t *rb = (u_drm_vg_res_blob_t *)(uintptr_t)arg;
        if (rb->cmd_size > VDRM_MAX_PAYLOAD - 256U) return -U_EINVAL;
        size_t tot = sizeof(vdrm_res_create_blob_req_t) + (size_t)rb->cmd_size;
        ulexec_scratch_t *sc = NULL;
        int is_mm = 0;
        uint8_t *buf = (uint8_t *)vdrm_tmp_alloc(tot, &sc, &is_mm);
        if (!buf) return -U_ENOMEM;
        vdrm_res_create_blob_req_t req;
        req.blob_mem = rb->blob_mem;
        req.blob_flags = rb->blob_flags;
        req.cmd_size = rb->cmd_size;
        req.pad = 0U;
        req.size = rb->size;
        req.blob_id = rb->blob_id;
        u_memcpy(buf, &req, sizeof(req));
        if (rb->cmd_size > 0U && rb->cmd) {
            u_memcpy(buf + sizeof(req), (const void *)(uintptr_t)rb->cmd, rb->cmd_size);
        }
        vdrm_res_create_blob_rep_t rep;
        u_memset(&rep, 0, sizeof(rep));
        long r = vdrm_rpc(ctx, VDRM_OP_RESOURCE_CREATE_BLOB, 0U, buf, (uint32_t)tot, -1,
                          &rep, sizeof(rep), NULL, NULL);
        vdrm_tmp_free(buf, tot, sc, is_mm);
        if (r < 0) return r;
        rb->bo_handle = rep.bo_handle;
        rb->res_handle = rep.res_handle;
        return 0;
    }

    case 0x4BU: { /* DRM_IOCTL_VIRTGPU_CONTEXT_INIT */
        u_drm_vg_ctx_init_t *ci = (u_drm_vg_ctx_init_t *)(uintptr_t)arg;
        if (ci->num_params > 32U) return -U_EINVAL;
        vdrm_ctx_param_t params[32];
        uint32_t plen = ci->num_params * (uint32_t)sizeof(vdrm_ctx_param_t);
        if (plen > 0U) {
            if (!ci->ctx_set_params) return -U_EFAULT;
            u_memcpy(params, (const void *)(uintptr_t)ci->ctx_set_params, plen);
        }
        return vdrm_rpc(ctx, VDRM_OP_CONTEXT_INIT, ci->num_params, params, plen, -1, NULL, 0U, NULL, NULL);
    }

    case 0xBFU: { /* DRM_IOCTL_SYNCOBJ_CREATE */
        u_drm_syncobj_create_t *sc = (u_drm_syncobj_create_t *)(uintptr_t)arg;
        uint32_t h = 0U;
        long r = vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_CREATE, sc->flags, NULL, 0U, -1, &h, sizeof(h), NULL, NULL);
        if (r == 0) sc->handle = h;
        return r;
    }

    case 0xC0U: { /* DRM_IOCTL_SYNCOBJ_DESTROY */
        u_drm_syncobj_destroy_t *sd = (u_drm_syncobj_destroy_t *)(uintptr_t)arg;
        return vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_DESTROY, sd->handle, NULL, 0U, -1, NULL, 0U, NULL, NULL);
    }

    case 0xC1U: { /* DRM_IOCTL_SYNCOBJ_HANDLE_TO_FD */
        u_drm_syncobj_handle_t *sh = (u_drm_syncobj_handle_t *)(uintptr_t)arg;
        int efd = -1;
        long r = vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_HANDLE_TO_FD, sh->handle, NULL, 0U, -1, NULL, 0U, NULL, &efd);
        if (r == 0) sh->fd = efd;
        return r;
    }

    case 0xC2U: { /* DRM_IOCTL_SYNCOBJ_FD_TO_HANDLE */
        u_drm_syncobj_handle_t *sh = (u_drm_syncobj_handle_t *)(uintptr_t)arg;
        if (sh->fd < 0) return -U_EBADF;
        uint32_t h = 0U;
        long r = vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_FD_TO_HANDLE, sh->handle, NULL, 0U, sh->fd, &h, sizeof(h), NULL, NULL);
        if (r == 0) sh->handle = h;
        return r;
    }

    case 0xC3U: { /* DRM_IOCTL_SYNCOBJ_WAIT */
        u_drm_syncobj_wait_t *sw = (u_drm_syncobj_wait_t *)(uintptr_t)arg;
        if (sw->count_handles > 64U) return -U_EINVAL;
        uint8_t buf[sizeof(vdrm_syncobj_wait_req_t) + 64U * sizeof(uint32_t)];
        vdrm_syncobj_wait_req_t wr = { sw->timeout_nsec, sw->count_handles, sw->flags, 0U, 0U };
        u_memcpy(buf, &wr, sizeof(wr));
        if (sw->count_handles > 0U && sw->handles) {
            u_memcpy(buf + sizeof(wr), (const void *)(uintptr_t)sw->handles, sw->count_handles * sizeof(uint32_t));
        }
        vdrm_syncobj_wait_rep_t rep = { 0U, 0U };
        long r = vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_WAIT, 0U, buf,
                          (uint32_t)(sizeof(wr) + sw->count_handles * sizeof(uint32_t)), -1,
                          &rep, sizeof(rep), NULL, NULL);
        if (r == 0) sw->first_signaled = rep.first_signaled;
        return r;
    }

    case 0xC4U: /* DRM_IOCTL_SYNCOBJ_RESET */
    case 0xC5U: { /* DRM_IOCTL_SYNCOBJ_SIGNAL */
        u_drm_syncobj_array_t *sa = (u_drm_syncobj_array_t *)(uintptr_t)arg;
        if (sa->count_handles > 64U) return -U_EINVAL;
        uint32_t hs[64];
        if (sa->count_handles > 0U && sa->handles) {
            u_memcpy(hs, (const void *)(uintptr_t)sa->handles, sa->count_handles * sizeof(uint32_t));
        }
        return vdrm_rpc(ctx, (ioc_nr == 0xC4U) ? VDRM_OP_SYNCOBJ_RESET : VDRM_OP_SYNCOBJ_SIGNAL,
                        sa->count_handles, hs, sa->count_handles * (uint32_t)sizeof(uint32_t), -1,
                        NULL, 0U, NULL, NULL);
    }

    case 0xCAU: { /* DRM_IOCTL_SYNCOBJ_TIMELINE_WAIT */
        u_drm_syncobj_timeline_wait_t *sw = (u_drm_syncobj_timeline_wait_t *)(uintptr_t)arg;
        if (sw->count_handles > 64U) return -U_EINVAL;
        uint8_t buf[sizeof(vdrm_syncobj_wait_req_t) + 64U * (sizeof(uint32_t) + sizeof(uint64_t))];
        vdrm_syncobj_wait_req_t wr = { sw->timeout_nsec, sw->count_handles, sw->flags, 0U, 0U };
        size_t pos = 0U;
        u_memcpy(buf + pos, &wr, sizeof(wr)); pos += sizeof(wr);
        if (sw->count_handles > 0U && sw->handles) {
            u_memcpy(buf + pos, (const void *)(uintptr_t)sw->handles, sw->count_handles * sizeof(uint32_t));
            pos += sw->count_handles * sizeof(uint32_t);
        }
        if (sw->count_handles > 0U && sw->points) {
            u_memcpy(buf + pos, (const void *)(uintptr_t)sw->points, sw->count_handles * sizeof(uint64_t));
            pos += sw->count_handles * sizeof(uint64_t);
        }
        vdrm_syncobj_wait_rep_t rep = { 0U, 0U };
        long r = vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_TIMELINE_WAIT, 0U, buf, (uint32_t)pos, -1,
                          &rep, sizeof(rep), NULL, NULL);
        if (r == 0) sw->first_signaled = rep.first_signaled;
        return r;
    }

    case 0xCBU: /* DRM_IOCTL_SYNCOBJ_QUERY */
    case 0xCDU: { /* DRM_IOCTL_SYNCOBJ_TIMELINE_SIGNAL */
        u_drm_syncobj_timeline_array_t *ta = (u_drm_syncobj_timeline_array_t *)(uintptr_t)arg;
        if (ta->count_handles > 64U) return -U_EINVAL;
        uint8_t buf[64U * (sizeof(uint32_t) + sizeof(uint64_t))];
        size_t hbytes = ta->count_handles * sizeof(uint32_t);
        size_t pbytes = ta->count_handles * sizeof(uint64_t);
        u_memset(buf, 0, hbytes + pbytes);
        if (hbytes > 0U && ta->handles) u_memcpy(buf, (const void *)(uintptr_t)ta->handles, hbytes);
        if (ioc_nr == 0xCDU && pbytes > 0U && ta->points) {
            u_memcpy(buf + hbytes, (const void *)(uintptr_t)ta->points, pbytes);
        }
        if (ioc_nr == 0xCBU) {
            uint64_t out_pts[64];
            long r = vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_QUERY, ta->count_handles, buf,
                              (uint32_t)(hbytes + pbytes), -1, out_pts, (uint32_t)pbytes, NULL, NULL);
            if (r == 0 && pbytes > 0U && ta->points) {
                u_memcpy((void *)(uintptr_t)ta->points, out_pts, pbytes);
            }
            return r;
        }
        return vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_TIMELINE_SIGNAL, ta->count_handles, buf,
                        (uint32_t)(hbytes + pbytes), -1, NULL, 0U, NULL, NULL);
    }

    case 0xCCU: { /* DRM_IOCTL_SYNCOBJ_TRANSFER */
        u_drm_syncobj_transfer_t *tr = (u_drm_syncobj_transfer_t *)(uintptr_t)arg;
        vdrm_syncobj_transfer_t req = {
            tr->src_handle, tr->dst_handle, tr->src_point, tr->dst_point, tr->flags, 0U
        };
        return vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_TRANSFER, 0U, &req, sizeof(req), -1, NULL, 0U, NULL, NULL);
    }

    case 0xCFU: { /* DRM_IOCTL_SYNCOBJ_EVENTFD */
        u_drm_syncobj_eventfd_t *ef = (u_drm_syncobj_eventfd_t *)(uintptr_t)arg;
        if (ef->fd < 0) return -U_EBADF;
        vdrm_syncobj_eventfd_req_t req = { ef->handle, ef->flags, ef->point };
        return vdrm_rpc(ctx, VDRM_OP_SYNCOBJ_EVENTFD, 0U, &req, sizeof(req), ef->fd, NULL, 0U, NULL, NULL);
    }

    default:
        return -VDRM_ENOTTY;
    }
}
