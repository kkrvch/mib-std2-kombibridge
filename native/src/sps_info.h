/*
 * The picture size of an H.264 stream from its SPS: coded size and frame cropping. Pure functions,
 * no libc: used by dm_hook.c (the stock cluster encoder's SPS tells which cluster is fitted, see
 * cluster_res.c) and the host test tests/sps.
 *
 * Covers what the stock encoder and the phones send: profiles 66/77/88 (no chroma_format_idc and
 * no scaling lists in the SPS); High profile and above are parsed as far as the size when their
 * SPS carries no scaling matrices. Returns 0 for anything it cannot read.
 */
#ifndef SPS_INFO_H
#define SPS_INFO_H

struct sps_info {
    unsigned profile, level;
    unsigned coded_w, coded_h;                 /* macroblocks * 16 */
    unsigned crop_l, crop_r, crop_t, crop_b;   /* in pixels (4:2:0: 2 per unit) */
    unsigned width, height;                    /* the cropped picture */
};

struct sps_bits { const unsigned char *p; unsigned n, pos, bad; };

static unsigned sps_bit(struct sps_bits *b)
{
    unsigned v;
    if (b->pos >= b->n * 8u) { b->bad = 1; return 0; }
    v = (b->p[b->pos >> 3] >> (7u - (b->pos & 7u))) & 1u;
    b->pos++;
    return v;
}
static unsigned sps_u(struct sps_bits *b, unsigned n)
{
    unsigned v = 0;
    while (n--) v = (v << 1) | sps_bit(b);
    return v;
}
static unsigned sps_ue(struct sps_bits *b)
{
    unsigned z = 0;
    while (!sps_bit(b)) { if (b->bad || ++z > 31u) { b->bad = 1; return 0; } }
    return z ? ((1u << z) - 1u) + sps_u(b, z) : 0;
}
static void sps_se(struct sps_bits *b) { (void)sps_ue(b); }

/*
 * The first SPS NAL (type 7) in an Annex-B buffer -> *out. 1 = read.
 * The emulation prevention bytes (00 00 03) are removed into a small buffer first.
 */
static int sps_info_find(const unsigned char *p, unsigned n, struct sps_info *out)
{
    unsigned char rb[96];
    unsigned i, s = 0, rn = 0, z = 0;
    struct sps_bits b;
    unsigned poc, fmo;
    for (i = 0; i + 3 < n; i++)
        if (p[i] == 0 && p[i + 1] == 0 && p[i + 2] == 1 && (p[i + 3] & 0x1fu) == 7u) { s = i + 4; break; }
    if (!s) return 0;
    for (i = s; i < n && rn < sizeof(rb); i++) {
        if (z >= 2 && p[i] == 3) { z = 0; continue; }          /* emulation prevention byte */
        if (z >= 2 && p[i] <= 1) break;                        /* the next start code */
        rb[rn++] = p[i];
        z = p[i] == 0 ? z + 1 : 0;
    }
    b.p = rb; b.n = rn; b.pos = 0; b.bad = 0;
    out->profile = sps_u(&b, 8);
    (void)sps_u(&b, 8);                                        /* constraint flags */
    out->level = sps_u(&b, 8);
    (void)sps_ue(&b);                                          /* seq_parameter_set_id */
    if (out->profile == 100 || out->profile == 110 || out->profile == 122 || out->profile == 244 ||
        out->profile == 44 || out->profile == 83 || out->profile == 86 || out->profile == 118 ||
        out->profile == 128 || out->profile == 138 || out->profile == 139 || out->profile == 134) {
        unsigned cf = sps_ue(&b);
        if (cf == 3) (void)sps_bit(&b);
        (void)sps_ue(&b); (void)sps_ue(&b); (void)sps_bit(&b);  /* bit depths, transform bypass */
        if (sps_bit(&b)) return 0;                             /* scaling matrices: not needed here */
        if (cf != 1) return 0;                                 /* only 4:2:0 */
    }
    (void)sps_ue(&b);                                          /* log2_max_frame_num_minus4 */
    poc = sps_ue(&b);
    if (poc == 0) (void)sps_ue(&b);
    else if (poc == 1) {
        unsigned k, cyc;
        (void)sps_bit(&b); sps_se(&b); sps_se(&b);
        cyc = sps_ue(&b);
        if (cyc > 255u) return 0;
        for (k = 0; k < cyc; k++) sps_se(&b);
    }
    (void)sps_ue(&b);                                          /* max_num_ref_frames */
    (void)sps_bit(&b);                                         /* gaps_in_frame_num_allowed */
    out->coded_w = (sps_ue(&b) + 1u) * 16u;
    out->coded_h = sps_ue(&b) + 1u;
    fmo = sps_bit(&b);
    out->coded_h *= (2u - fmo) * 16u;
    if (!fmo) (void)sps_bit(&b);                               /* mb_adaptive_frame_field */
    (void)sps_bit(&b);                                         /* direct_8x8_inference */
    out->crop_l = out->crop_r = out->crop_t = out->crop_b = 0;
    if (sps_bit(&b)) {
        unsigned ty = 2u * (2u - fmo);
        out->crop_l = sps_ue(&b) * 2u; out->crop_r = sps_ue(&b) * 2u;
        out->crop_t = sps_ue(&b) * ty; out->crop_b = sps_ue(&b) * ty;
    }
    if (b.bad || out->coded_w > 4096u || out->coded_h > 4096u ||
        out->crop_l + out->crop_r >= out->coded_w || out->crop_t + out->crop_b >= out->coded_h)
        return 0;
    out->width = out->coded_w - out->crop_l - out->crop_r;
    out->height = out->coded_h - out->crop_t - out->crop_b;
    return 1;
}

#endif
