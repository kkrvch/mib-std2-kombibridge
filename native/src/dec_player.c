/*
 * Decode mode (the default): full-screen AA map on the AID.
 * The libgal (mode 1 in the shared memory) asks the phone for 1280x720 and crops its SPS to the
 * 1010x376 middle. Here, in DisplayManager, the stream is played with mm-renderer - the way the SAL
 * plays Android Auto's main video - into a window that DisplayManager manages as the cluster map:
 * group "DisplayManagerWindowGroup", id "DispId[DISPLAYABLE_MAP]CloneN" (DisplayManager decodes
 * "DispId[X]" into displayable X and "CloneN" into its display N: index 1 = Screen display ID 6
 * (1024x384), index 2 = ID 7 (800x480); the Navi's own map windows are "DispId[DISPLAYABLE_MAP]" /
 * "...Clone1" / "...Clone2"). The cluster is display 6 on the 10.25" AID (Clone1) and display 7 on
 * the 12.3" AID (Clone2, the 800x480 stream). Ours takes the cluster map's place while it exists;
 * the stock map comes back when it closes.
 * DisplayManager's stock encoder encodes the whole composed cluster display, so the AID gets the
 * AA map in the stock stream: no pass-through, no key-frame trouble on the AID.
 * Optional /tsd/var/aatokombi/decode-window: "x y w h" of the window on the cluster display
 * (default 0 0 and the cropped size), "AVC1" (FourCC), "junction" (DISPLAYABLE_MAP_JUNCTION_VIEW),
 * "clone1" / "clone2" (the display, instead of the one that goes with the stream's size).
 *
 * Reverse engineered from the SAL (tsd.mibstd2.sal.main, tsd::sal::appconnect::video
 * H264VideoPlayer): mmr_connect("/pps/services/multimedia/renderer/control"), a context with
 * "prefetch_mode"="-1", output "screen:/?wingrp=..&winid=..&dstx..&dsth.." type "video", input
 * "mdevpush:/dev/name/local/mdev?fourcc=H264&video.frame_rate=..&video.depth=16&video.width=..
 * &video.height=..&video.duration=0" type "track" with "VideoDecoderLowLatencyMode"="1", then
 * name_open() of that mdev path and MsgSendv of: a 24-byte header {u16 0, u16 0, 12 x 0,
 * u32 kind, u32 size} + payload; kind 2 = format {mtype 2, FourCC 'H264' big-endian, w, h,
 * depth 16, fps, 0, 0}, kind 4 = decoder config (SPS+PPS), kind 3 = 8-byte timestamp + access
 * unit. Ours uses its own mdev name, so the SAL's player is not touched.
 */
#define DEC_WIN_FILE    VAR_DIR "/decode-window"
#define DEC_SRC_FILE    VAR_DIR "/decode-src"      /* "x y w h" source crop, re-read every second */
#define DEC_NO_SRC_FILE VAR_DIR "/no-src-crop"     /* exists: no output source crop (old behaviour) */
#define DEC_RUN_FILE    "/dev/shmem/aatokombi-decode.running"   /* RAM: a crash skips until reboot */
#define DEC_MDEV        "/dev/name/local/kbaa_cluster"
#define DEC_MMR_SERVICE "/pps/services/multimedia/renderer/control"

typedef void *(*mmr_connect_t)(const char *);
typedef void *(*mmr_create_t)(void *, const char *, unsigned, int);
typedef int (*mmr_attach_t)(void *, const char *, const char *);
typedef int (*mmr_ctx_fn_t)(void *);
typedef void (*mmr_disc_t)(void *);
typedef const unsigned *(*mmr_err_t)(void *);
typedef int (*mmr_parm_t)(void *, void *);
typedef int (*mmr_oparm_t)(void *, unsigned, void *);
typedef void *(*dict_new_t)(void);
typedef void *(*dict_set_t)(void *, const char *, const char *);

static struct {
    mmr_connect_t connect; mmr_create_t create; mmr_attach_t out, in;
    mmr_ctx_fn_t play, stop, destroy; mmr_disc_t disconnect; mmr_err_t err;
    mmr_parm_t ctxparm, inparm; mmr_oparm_t outparm; dict_new_t dnew; dict_set_t dset;
} M;
static int dec_coid = -1;
static uint8_t dec_au[KBCV_FRAME_MAX];

static int dec_resolve(void)
{
    void *h, *hs;
    if (M.connect) return 1;
    h = dlopen("libmmrndclient.so.1", RTLD_LAZY);
    hs = dlopen("libstrm.so.1", RTLD_LAZY);
    if (!h) { LOG("dec: libmmrndclient.so.1 not loaded"); return 0; }
    M.create = (mmr_create_t)dlsym(h, "mmr_context_create");
    M.out = (mmr_attach_t)dlsym(h, "mmr_output_attach");
    M.in = (mmr_attach_t)dlsym(h, "mmr_input_attach");
    M.play = (mmr_ctx_fn_t)dlsym(h, "mmr_play");
    M.stop = (mmr_ctx_fn_t)dlsym(h, "mmr_stop");
    M.destroy = (mmr_ctx_fn_t)dlsym(h, "mmr_context_destroy");
    M.disconnect = (mmr_disc_t)dlsym(h, "mmr_disconnect");
    M.err = (mmr_err_t)dlsym(h, "mmr_error_info");
    M.ctxparm = (mmr_parm_t)dlsym(h, "mmr_context_parameters");
    M.inparm = (mmr_parm_t)dlsym(h, "mmr_input_parameters");
    M.outparm = (mmr_oparm_t)dlsym(h, "mmr_output_parameters");
    if (hs) { M.dnew = (dict_new_t)dlsym(hs, "strm_dict_new"); M.dset = (dict_set_t)dlsym(hs, "strm_dict_set"); }
    if (!M.create || !M.out || !M.in || !M.play || !M.stop || !M.destroy || !M.disconnect) {
        LOG("dec: mm-renderer client functions missing");
        return 0;
    }
    M.connect = (mmr_connect_t)dlsym(h, "mmr_connect");
    return M.connect != NULL;
}

static void dec_log_err(const char *what, void *ctx)
{
    const unsigned *e = (ctx && M.err) ? M.err(ctx) : NULL;
    LOGV(what, e ? e[0] : 0xffffffffu);
}

static void *dec_dict1(const char *k, const char *v)
{
    void *d;
    if (!M.dnew || !M.dset) return NULL;
    d = M.dnew();
    return d ? M.dset(d, k, v) : NULL;
}

/* QNX TimerTimeout(): unblock a MsgSendv that the mdev does not answer (without it the
 * first data packet can block the thread for good). _NTO_TIMEOUT_SEND | _NTO_TIMEOUT_REPLY. */
typedef int (*timer_timeout_t)(int, int, const void *, const unsigned long long *, unsigned long long *);
static timer_timeout_t dec_tt;
static unsigned dec_timeouts;

/*
 * Decoder health. Seen on the unit: mm-renderer's i.MX6 decoder of our context broke
 * ("fill_bitstream_buffer:Error:space=(..)<=0", then "Video plays to End" / EOF); about 2 s later
 * the SAL's own Android Auto player could no longer send ("H264VideoPlayer processVideoData() -
 * Failed to send data packet" every 2 s) and 50-80 s later the SAL died. A decode run therefore
 * ends as failed (and the context is destroyed, which frees the decoder) when
 *  - mm-renderer reports an error or leaves the playing state (dec_events),
 *  - DEC_SEND_FAILS sends in a row are refused or time out,
 * and the hung check (dec_check_hung, from DisplayManager's encoder thread) counts a decode thread
 * that has been stuck for DEC_HUNG_MS in one mm-renderer call. Failed runs are counted on the flash
 * (guard_dec_fail): DEC_FAILS_MAX in a row switch the hook off; a run of DEC_GOOD_MS or more that
 * ends with the stream clears the count.
 */
#define DEC_SEND_FAILS   6u          /* sends refused / timed out in a row (each waits up to 0.5 s) */
#define DEC_HUNG_MS      10000u
#define DEC_GOOD_MS      60000u
#define DEC_EVENT_MS     200u        /* mm-renderer events read this often */
#define DEC_EVENT_LOGS   24u         /* events logged per run (to check the enum values below) */
typedef const int *(*mmr_event_get_t)(void *);
static mmr_event_get_t dec_event_get;
static volatile unsigned dec_beat_ms;    /* last sign of life of a decode run, 0 = none running */
static unsigned dec_send_errs, dec_evpoll, dec_ev_logged, dec_playing_seen;
static const char *dec_why;              /* why the run failed, NULL = it did not */
static int dec_hung_noted;

static void dec_beat(void) { dec_beat_ms = now_ms() | 1u; dec_hung_noted = 0; }

/* at the start of a run (dec_run) */
static void dec_health_reset(void)
{
    dec_beat();
    dec_send_errs = 0; dec_evpoll = 0; dec_ev_logged = 0; dec_playing_seen = 0; dec_why = NULL;
    if (!dec_event_get) {
        void *h = dlopen("libmmrndclient.so.1", RTLD_LAZY);
        if (h) dec_event_get = (mmr_event_get_t)dlsym(h, "mmr_event_get");
        if (!dec_event_get) LOG("dec: mmr_event_get not found, decoder errors are seen only by refused sends");
    }
}

/*
 * mm-renderer's events of our context. mmr_event_get() does not wait; mmr_event_t begins with
 * {int type; int state}. The values are those of the QNX headers (MMR_EVENT_NONE 0, ERROR 1,
 * STATE 2; MMR_STATE_STOPPED 2, PLAYING 3). They are only acted on once this run has seen a STATE
 * event with PLAYING - so a build whose values differ never stops a good run; the first
 * DEC_EVENT_LOGS events of each run are logged (type * 100 + state) to check them.
 * Returns why the run has to end, NULL to go on.
 */
static const char *dec_events(void *ctx)
{
    unsigned k;
    if (!dec_event_get) return NULL;
    for (k = 0; k < 8; k++) {
        const int *e = dec_event_get(ctx);
        int type, state;
        if (!e) return NULL;
        type = e[0]; state = e[1];
        if (type == 0) return NULL;
        if (dec_ev_logged < DEC_EVENT_LOGS) { dec_ev_logged++; LOGV("dec: mm-renderer event (type*100+state)", (unsigned)(type * 100 + state)); }
        if (type == 2 && state == 3) dec_playing_seen = 1;
        else if (dec_playing_seen && type == 1) return "dec: mm-renderer reports an error: decoder failure";
        else if (dec_playing_seen && type == 2) return "dec: mm-renderer left the playing state: decoder failure";
    }
    return NULL;
}

/* DisplayManager's encoder reader thread, at every buffer request: the decode thread stuck */
static void dec_check_hung(void)
{
    unsigned b = dec_beat_ms;
    /* kbcv_fresh: the decode thread may write its stamp just after this thread took now_ms(); a
     * stamp ahead of now counts as fresh (the unsigned difference wrapped and read as "stuck") */
    if (!b || dec_hung_noted || kbcv_fresh(now_ms(), b, DEC_HUNG_MS)) return;
    dec_hung_noted = 1;
    guard_dec_fail("dec: the decode thread is stuck in mm-renderer for 10 s: decoder failure");
}

static int mdev_send(unsigned kind, const void *a, unsigned an, const void *b, unsigned bn)
{
    int rc;
    uint32_t hdr[6];
    iov_t iov[3];
    int n = 0;
    hdr[0] = 0; hdr[1] = 0; hdr[2] = 0; hdr[3] = 0; hdr[4] = kind; hdr[5] = an + bn;
    iov[n].base = hdr; iov[n].len = sizeof(hdr); n++;
    if (an) { iov[n].base = (void *)a; iov[n].len = an; n++; }
    if (bn) { iov[n].base = (void *)b; iov[n].len = bn; n++; }
    if (dec_tt) { unsigned long long ns = 500000000ull; dec_tt(CLOCK_MONOTONIC, (1 << 4) | (1 << 6), NULL, &ns, NULL); }
    dec_beat();
    rc = MsgSendv(dec_coid, iov, n, NULL, 0);
    if (rc < 0) { dec_timeouts++; dec_send_errs++; } else dec_send_errs = 0;
    dec_beat();
    return rc;
}

/* bytes before the first slice NAL: the SPS+PPS in front of an IDR (libgal puts them there) */
static unsigned dec_config_len(const uint8_t *p, unsigned n)
{
    unsigned i;
    for (i = 0; i + 4 < n; i++)
        if (p[i] == 0 && p[i + 1] == 0 && p[i + 2] == 1) {
            unsigned t = p[i + 3] & 0x1f;
            if (t == 1 || t == 5) return (i > 0 && p[i - 1] == 0) ? i - 1 : i;
            i += 2;
        }
    return 0;
}

static unsigned dec_parse(const char *b, unsigned *v, unsigned max)
{
    unsigned k = 0;
    while (*b && k < max) {
        while (*b && (*b < '0' || *b > '9')) b++;
        if (!*b) break;
        v[k] = 0;
        while (*b >= '0' && *b <= '9') { v[k] = v[k] * 10 + (unsigned)(*b - '0'); b++; }
        k++;
    }
    return k;
}

static int dec_has_word(const char *b, const char *w)
{
    for (; *b; b++) {
        const char *p = b, *q = w;
        while (*q && *p == *q) { p++; q++; }
        if (!*q) return 1;
    }
    return 0;
}

static int dec_has_avc1(const char *b)
{
    for (; *b; b++) if (b[0] == 'A' && b[1] == 'V' && b[2] == 'C' && b[3] == '1') return 1;
    return 0;
}

static int dec_stream_alive(void)
{
    unsigned a = kv->alive_ms;
    return kv->mode == 1 && a && kv->write_seq && now_ms() - a < KBCV_ALIVE_MS;
}

/* newest IDR still in the ring of the current stream, 0 = none */
static unsigned dec_newest_idr(void)
{
    return kbcv_newest_idr(kv);
}

/* no libgcc here (freestanding link): unsigned division by shift and subtract */
static unsigned dec_udiv(unsigned n, unsigned d)
{
    unsigned q = 0, bit = 1;
    if (!d) return 0;
    while (d < n && !(d & 0x80000000u)) { d <<= 1; bit <<= 1; }
    while (bit) { if (n >= d) { n -= d; q |= bit; } d >>= 1; bit >>= 1; }
    return q;
}

/*
 * The i.MX6 decoder ignores the SPS frame cropping and outputs the whole coded picture
 * (1280x720 squashed into 1010x376). mm-renderer's video output takes a source
 * rectangle instead: output parameters video_src_x/y/w/h (mmr-mmf-routing -> screen_writer
 * VideoWriterSrcX/Y/W/H -> SCREEN_PROPERTY_SOURCE_POSITION/SIZE). Whether it also applies while
 * playing is what the decode-src file tests.
 */
static int dec_set_src(void *ctx, int out, const unsigned *v)
{
    static const char *const key[4] = { "video_src_x", "video_src_y", "video_src_w", "video_src_h" };
    char num[4][12];
    void *d;
    unsigned k;
    if (!M.outparm || !M.dnew || !M.dset) { LOG("dec: mmr_output_parameters not found"); return -1; }
    d = M.dnew();
    for (k = 0; d && k < 4; k++) { *put_u(num[k], v[k]) = 0; d = M.dset(d, key[k], num[k]); }
    if (!d) { LOG("dec: source crop dictionary failed"); return -1; }
    if (M.outparm(ctx, (unsigned)out, d) < 0) { dec_log_err("dec: source crop rejected, error", ctx); return -1; }
    LOGV("dec: source crop x", v[0]); LOGV("dec: source crop y", v[1]);
    LOGV("dec: source crop w", v[2]); LOGV("dec: source crop h", v[3]);
    return 0;
}

/* decode-src file: 1 = new valid rectangle in v, 0 = unchanged / absent / invalid */
static int dec_read_src(unsigned *v, char *last, unsigned lastsz)
{
    char b[64];
    unsigned k;
    ssize_t n;
    int fd = open(DEC_SRC_FILE, O_RDONLY);
    if (fd < 0) { last[0] = 0; return 0; }
    n = read(fd, b, sizeof(b) - 1);
    close(fd);
    if (n <= 0) return 0;
    b[n] = 0;
    for (k = 0; k < lastsz && b[k] == last[k] && b[k]; k++) ;
    if (k < lastsz && b[k] == last[k]) return 0;          /* same text as last time */
    for (k = 0; k + 1 < lastsz && b[k]; k++) last[k] = b[k];
    last[k] = 0;
    return dec_parse(b, v, 4) == 4 && v[2] && v[3];
}

/*
 * Frame capture for offline analysis (notes: nav app detection), only while the trip-dump flag
 * of DEBUG builds exists: the first AU_CAP_MAX_AUS access units of each decode run, from the key
 * frame on (SPS+PPS+IDR first), as an Annex-B file /dev/shmem/aa_cluster_au_<n>.h264 (ring of
 * AU_CAP_FILES, RAM only). On a PC: ffmpeg -i aa_cluster_au_0.h264 -frames:v 1 f.png
 * (-flags2 +ignorecrop for the whole coded picture instead of the SPS crop).
 */
#define AU_CAP_FLAG      "/dev/shmem/aa_debug"
#define AU_CAP_PATH      "/dev/shmem/aa_cluster_au_"
#define AU_CAP_FILES     4u
#define AU_CAP_MAX_AUS   90u
#define AU_CAP_MAX_BYTES (4u * 1024u * 1024u)
static int cap_fd = -1;
static unsigned cap_aus, cap_bytes, cap_runs;

static void cap_begin(void)
{
    char name[48], *o;
    if (cap_fd >= 0 || !exists(AU_CAP_FLAG)) return;
    o = put(name, AU_CAP_PATH); o = put_u(o, cap_runs & (AU_CAP_FILES - 1u)); o = put(o, ".h264"); *o = 0;
    cap_runs++;
    cap_fd = open(name, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    cap_aus = 0; cap_bytes = 0;
    if (cap_fd < 0) LOG("dec: capture file not opened");
}

static void cap_end(void)
{
    if (cap_fd < 0) return;
    close(cap_fd);
    cap_fd = -1;
    LOGV("dec: captured access units", cap_aus);
}

static void cap_add(const uint8_t *au, unsigned size)
{
    if (cap_fd < 0) return;
    if (cap_aus >= AU_CAP_MAX_AUS || cap_bytes + size > AU_CAP_MAX_BYTES) { cap_end(); return; }
    if (write(cap_fd, au, size) != (ssize_t)size) { cap_end(); return; }
    cap_aus++; cap_bytes += size;
}

/* the AA window on the cluster display (x y w h) while dec_run plays: what nav_app.c samples */
static volatile unsigned dec_win[4];

static void dec_run(void)
{
    char cfg[64], url[360], *o;

    unsigned r[4], next, sent = 0, report = now_ms(), cfg_sent = 0, i, start = now_ms(), asked = 0;
    unsigned cw = kv->coded_w ? kv->coded_w : 800, ch = kv->coded_h ? kv->coded_h : 480;
    int fd, avc1 = 0, junction = 0, clone = 0, out, in, tries;
    unsigned src[4], srcpoll = now_ms();
    char srctxt[64];
    ssize_t n;
    void *conn, *ctx;
    /* the cluster's map window: 1010x376 on the 10.25" AID; the whole 800x480 picture on the 12.3"
     * AID, for which the libgal asks the phone for exactly 800x480 (cluster_res.c) */
    unsigned mw = 1010, mh = 376;
    if (cw == 800 && ch == 480 && kv->width == 800 && kv->height == 480) { mw = 800; mh = 480; }
    srctxt[0] = 0;
    r[0] = 0; r[1] = 0; r[2] = kv->width ? kv->width : mw; r[3] = kv->height ? kv->height : mh;
    if (r[2] > mw || r[3] > mh) {                /* uncropped (full-frame check): fit, keep the aspect */
        unsigned w = r[2], h = r[3];
        if (w * mh > h * mw) { r[3] = dec_udiv(h * mw, w); r[2] = mw; }
        else { r[2] = dec_udiv(w * mh, h); r[3] = mh; }
        r[2] &= ~1u; r[3] &= ~1u; r[0] = (mw - r[2]) >> 1;
    }
    fd = open(DEC_WIN_FILE, O_RDONLY);
    if (fd >= 0) {
        n = read(fd, cfg, sizeof(cfg) - 1);
        close(fd);
        if (n > 0) {
            unsigned v[4];
            cfg[n] = 0;
            if (dec_parse(cfg, v, 4) == 4) { r[0] = v[0]; r[1] = v[1]; r[2] = v[2]; r[3] = v[3]; }
            avc1 = dec_has_avc1(cfg); junction = dec_has_word(cfg, "junction");
            clone = dec_has_word(cfg, "clone1") ? 1 : dec_has_word(cfg, "clone2") ? 2 : 0;
        }
    }
    dec_win[0] = r[0]; dec_win[1] = r[1]; dec_win[2] = r[2]; dec_win[3] = r[3];
    dec_health_reset();
    if (!dec_resolve()) return;
    if (!dec_tt) { void *hc = dlopen("libc.so.3", RTLD_LAZY); if (hc) dec_tt = (timer_timeout_t)dlsym(hc, "TimerTimeout"); }
    if (!dec_tt) LOG("dec: TimerTimeout not found, sends may block");
    conn = M.connect(DEC_MMR_SERVICE);
    if (!conn) { LOG("dec: mmr_connect failed"); return; }
    ctx = M.create(conn, "kbaa_cluster", 0, 0x140);
    if (!ctx) { LOG("dec: mmr_context_create failed"); M.disconnect(conn); return; }
    if (M.ctxparm) { void *d = dec_dict1("prefetch_mode", "-1"); if (d && M.ctxparm(ctx, d) < 0) dec_log_err("dec: context parameters failed, error", ctx); }
    o = put(url, "screen:/?wingrp=DisplayManagerWindowGroup&winid=DispId[");
    o = put(o, junction ? "DISPLAYABLE_MAP_JUNCTION_VIEW" : "DISPLAYABLE_MAP"); if (!clone) clone = mw == 800 ? 2 : 1;
    o = put(o, clone == 2 ? "]Clone2&dstx=" : "]Clone1&dstx="); o = put_u(o, r[0]);
    o = put(o, "&dsty="); o = put_u(o, r[1]); o = put(o, "&dstw="); o = put_u(o, r[2]);
    o = put(o, "&dsth="); o = put_u(o, r[3]); *o = 0;
    out = M.out(ctx, url, "video");
    if (out < 0) { dec_log_err("dec: output attach failed, error", ctx); goto done; }
    o = put(url, "mdevpush:" DEC_MDEV "?fourcc="); o = put(o, avc1 ? "AVC1" : "H264");
    o = put(o, "&video.frame_rate=30&video.depth=16&video.width="); o = put_u(o, cw);
    o = put(o, "&video.height="); o = put_u(o, ch); o = put(o, "&video.duration=0"); *o = 0;
    {
        unsigned w = kv->width, h = kv->height;
        if (w && h && (w < cw || h < ch) && kv->crop_x + w <= cw && kv->crop_y + h <= ch && !exists(DEC_NO_SRC_FILE)) {
            src[0] = kv->crop_x; src[1] = kv->crop_y; src[2] = w; src[3] = h;
            dec_set_src(ctx, out, src);
        }
        if (dec_read_src(src, srctxt, sizeof(srctxt))) dec_set_src(ctx, out, src);
    }
    in = M.in(ctx, url, "track");
    if (in < 0) { dec_log_err("dec: input attach failed, error", ctx); goto done; }
    if (M.inparm) { void *d = dec_dict1("VideoDecoderLowLatencyMode", "1"); if (d && M.inparm(ctx, d) < 0) dec_log_err("dec: input parameters failed, error", ctx); }
    for (tries = 0; tries < 20 && dec_coid < 0; tries++) { dec_coid = name_open(DEC_MDEV, 0); if (dec_coid < 0) usleep(100000); }
    if (dec_coid < 0) { LOG("dec: name_open of the mdev failed"); goto done; }
    dec_beat();
    if (M.play(ctx) < 0) { dec_log_err("dec: play failed, error", ctx); goto done; }
    {
        uint32_t f[8];
        f[0] = 2; f[1] = avc1 ? 0x41564331u : 0x48323634u; f[2] = cw; f[3] = ch; f[4] = 16; f[5] = 30; f[6] = 0; f[7] = 0;
        if (mdev_send(2, f, sizeof(f), NULL, 0) < 0) LOG("dec: format packet failed");
    }
    cap_begin();
    LOGV("dec: playing, coded width", cw); LOGV("dec: window on Clone", (unsigned)clone); LOGV("dec: window width", r[2]); LOGV("dec: window height", r[3]);
    scr_dump_later(SCR_DELAY_MS);                      /* debug: where the window went */
    i = dec_newest_idr();
    next = i ? i - 1 : kv->write_seq;                 /* start at the newest key frame still in the ring */
    while (dec_stream_alive() && !switched_off()) {
        unsigned head = kv->write_seq;
        kv->rd_alive_ms = now_ms() | 1u;              /* the HMI hides its own cluster map meanwhile */
        dec_beat();
        if (head - next >= KBCV_INDEX) { next = head - 1; cfg_sent = 0; }
        if (head == next) usleep(5000);
        while (next != head) {
            unsigned seq = ++next, size = 0, flags = 0;
            unsigned long long ts;
            int got = kbcv_get(kv, seq, dec_au, sizeof(dec_au), &size, &flags);
            if (got == KBCV_GONE) {
                /* fell so far behind that the writer has overwritten it: on to the newest key
                 * frame, rather than feed the decoder frames whose references are missing */
                unsigned idr = dec_newest_idr();
                if (idr && (int)(idr - seq) > 0) { next = idr - 1; kv->rd_skipped++; }
                continue;
            }
            if (got != KBCV_OK) continue;
            if (!cfg_sent) {
                unsigned cl;
                if (!(flags & KBCV_FLAG_IDR)) continue;
                cl = dec_config_len(dec_au, size);
                if (cl) mdev_send(4, dec_au, cl, NULL, 0);
                cfg_sent = 1;
                LOGV("dec: first key frame after ms", now_ms() - start);
            }
            cap_add(dec_au, size);
            ts = (unsigned long long)now_ms() * 1000ull;
            if (mdev_send(3, &ts, 8, dec_au, size) >= 0) sent++;
        }
        i = now_ms();
        if (i - srcpoll >= 1000u) { srcpoll = i; if (dec_read_src(src, srctxt, sizeof(srctxt))) dec_set_src(ctx, out, src); }
        if (!cfg_sent && !asked && i - start >= 2000u) { asked = 1; kv->want_idr = 1; LOG("dec: no key frame for 2 s, asking for one"); }
        if (i - report >= 60000u) { report = i; LOGV("dec: frames sent", sent); if (dec_timeouts) LOGV("dec: send errors/timeouts", dec_timeouts); }
        if (dec_send_errs >= DEC_SEND_FAILS) { dec_why = "dec: the decoder takes no data (sends refused or timed out): decoder failure"; break; }
        if (i - dec_evpoll >= DEC_EVENT_MS) { dec_evpoll = i; if ((dec_why = dec_events(ctx)) != NULL) break; }
    }
    LOGV("dec: stopping, frames sent", sent);
    if (dec_timeouts) LOGV("dec: send errors/timeouts", dec_timeouts);
    M.stop(ctx);
done:
    cap_end();
    kv->rd_alive_ms = 0;
    if (dec_coid >= 0) { name_close(dec_coid); dec_coid = -1; }
    M.destroy(ctx);
    M.disconnect(conn);
}

static void *dec_thread(void *arg)
{
    (void)arg;
    if (exists(DEC_RUN_FILE)) {                  /* the last run never ended: DisplayManager died in it */
        LOG("dec: last decode run did not end, decode mode off until the next reboot");
        return NULL;
    }
    for (;;) {
        usleep(200000);
        if (!kv || !dec_stream_alive() || switched_off()) {
            guard_busy(GUARD_DEC, 0);           /* the stream ended: the session ended normally */
            continue;
        }
        /* Crash guard on the flash (survives a reset of the unit, which the RAM file above does
         * not): set once per stream, however often dec_run is tried again while it lasts. */
        guard_busy(GUARD_DEC, 1);
        { int fd = open(DEC_RUN_FILE, O_WRONLY | O_CREAT | O_TRUNC, 0666); if (fd >= 0) close(fd); }
        dec_timeouts = 0;
        LOG("dec: decode mode starts");
        {
            unsigned t0 = now_ms();
            dec_run();
            dec_beat_ms = 0;
            if (dec_why) guard_dec_fail(dec_why);
            else if (now_ms() - t0 >= DEC_GOOD_MS && !switched_off()) guard_dec_ok();
        }
        unlink(DEC_RUN_FILE);
        usleep(dec_why ? 2000000 : 1000000);   /* no tight retry loop after a failure */
    }
    return NULL;
}

static void dec_start(void)
{
    int t;
    if (pthread_create(&t, NULL, dec_thread, NULL) != 0) LOG("dec: thread not started"); else thread_name(t, "kb_dec");
}
