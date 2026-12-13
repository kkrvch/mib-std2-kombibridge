/*
 * Which instrument cluster is fitted, from the stock cluster encoder's SPS. Included by dm_hook.c.
 *
 * The same head unit and firmware drive two kinds of Active Info Display, and DisplayManager
 * encodes the cluster map for each in its own size:
 *   1010x376  the 10.25" AID (…920790…): 1024x384 coded, cropped to 1010x376
 *   800x480   the older 12.3" AID (…920791…): 800x480, no cropping
 * (DisplayManager picks the cluster's Screen display from persistence NS 0x01b200e0 key 0x6a,
 * byte 2, at its start: native/README.md.)
 * The result goes to CLUSTER_RES_FILE on the flash, written only when it changes, so the libgal
 * knows the cluster at the next connection without waiting for the stock encoder: "800x480" or
 * "1010x376" and a newline. No file: the libgal assumes the 10.25" cluster.
 */
#include "sps_info.h"

#define CLUSTER_RES_FILE VAR_DIR "/cluster-res"
#define CLUSTER_RES_AID1 "800x480"
#define CLUSTER_RES_AID2 "1010x376"

static int cluster_res_known;          /* 0 not yet, 1 AID1 (800x480), 2 AID2 (1010x376) */

/* 1 AID1, 2 AID2, 0 unknown: what the file says */
static int cluster_res_read(void)
{
    char b[16];
    ssize_t n;
    int fd = open(CLUSTER_RES_FILE, O_RDONLY);
    if (fd < 0) return 0;
    n = read(fd, b, sizeof(b) - 1);
    close(fd);
    if (n < 7) return 0;
    if (b[0] == '8' && b[1] == '0' && b[2] == '0' && b[3] == 'x') return 1;
    if (b[0] == '1' && b[1] == '0' && b[2] == '1' && b[3] == '0') return 2;
    return 0;
}

/* the stock encoder's SPS/PPS: log its size once per change and keep the cluster kind */
static void cluster_res_from_sps(const uint8_t *p, uint32_t n)
{
    struct sps_info s;
    int kind;
    if (!sps_info_find(p, n, &s)) { LOG("stock SPS not readable"); return; }
    kind = s.coded_w == 800 && s.coded_h == 480 && s.width == 800 && s.height == 480 ? 1
         : s.coded_w == 1024 && s.coded_h == 384 && s.width == 1010 && s.height == 376 ? 2 : 0;
    if (kind && kind == cluster_res_known) return;
    {
        char b[160], *o = put(b, "stock stream ");
        o = put_u(o, s.coded_w); *o++ = 'x'; o = put_u(o, s.coded_h);
        o = put(o, " shown "); o = put_u(o, s.width); *o++ = 'x'; o = put_u(o, s.height);
        o = put(o, " profile "); o = put_u(o, s.profile); o = put(o, " level "); o = put_u(o, s.level);
        o = put(o, kind == 1 ? ": 12.3-inch AID (800x480)" : kind == 2 ? ": 10.25-inch AID (1010x376)" : ": unknown cluster, kept as it was");
        *o = 0;
        LOG(b);
    }
    if (!kind) return;
    cluster_res_known = kind;
    if (cluster_res_read() != kind) {
        int fd = open(CLUSTER_RES_FILE, O_WRONLY | O_CREAT | O_TRUNC, 0644);
        if (fd >= 0) {
            const char *t = kind == 1 ? CLUSTER_RES_AID1 "\n" : CLUSTER_RES_AID2 "\n";
            write(fd, t, strlen(t));
            close(fd);
            LOG(kind == 1 ? "cluster-res written: 800x480" : "cluster-res written: 1010x376");
        } else LOG("cluster-res not written");
    }
}

/* the cluster kind for the display choice: the encoder's when seen, else the file's */
static int cluster_res_kind(void)
{
    return cluster_res_known ? cluster_res_known : cluster_res_read();
}
