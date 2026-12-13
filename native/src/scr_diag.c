/*
 * Screen diagnostics (debug log level only): where DisplayManager's windows are, on which display.
 * Included by dm_hook.c after px_probe.c.
 *
 * Written for the 12.3" AID (800x480 cluster stream, cluster_res.c): which Screen display is the
 * cluster there, and where the stock map windows "DispId[DISPLAYABLE_MAP]CloneN" lie, decide
 * where the phone's picture has to go.
 *
 * DisplayManager learns each window's name from screen_get_window_property_cv(win, ID_STRING) when
 * the window is created (its "screen window title [..] successfully decoded" log). Exported here,
 * the call comes to us first: the real function answers, and the handles of the "DispId[" windows
 * are kept (up to SCR_WINS). screen_destroy_window is passed through the same way and drops the
 * handle, so a window is never asked about after DisplayManager let it go. Nothing else changes.
 *
 * A dump, when Advanced.LOG_LEVEL in the settings file is debug (2 or lower): every Screen display
 * (index, ID, type, size) and every kept window (display ID, position, size, source position and
 * size, visible, z-order). Taken SCR_DELAY_MS after the stock encoder's first SPS and after each
 * start of the decode mode, once each.
 * Property numbers: from DisplayManager's own calls (932efd26): ID_STRING 0x14, DISPLAY 0xb,
 * POSITION 0x23, SIZE 0x28, SOURCE_POSITION 0x29, SOURCE_SIZE 0x2a, VISIBLE 0x33, ZORDER 0x36;
 * display ID 0x57, TYPE 0x2f (screenshot).
 * Crash guard: the RAM marker SCR_RUN_FILE exists while a dump runs; found at start, no dumps until
 * the next reboot.
 */
#define SCR_RUN_FILE      "/dev/shmem/aatokombi-scr.running"
#define SCR_SETTINGS_FILE VAR_DIR "/settings"
#define SCR_WINS          32
#define SCR_P_ID_STRING   0x14
#define SCR_P_DISPLAY     0x0b
#define SCR_P_POSITION    0x23
#define SCR_P_SIZE        0x28
#define SCR_P_SRC_POS     0x29
#define SCR_P_SRC_SIZE    0x2a
#define SCR_P_VISIBLE     0x33
#define SCR_P_ZORDER      0x36

typedef int (*scr_get_cv_t)(void *, int, int, char *);
typedef int (*scr_win_iv_t)(void *, int, int *);
typedef int (*scr_win_pv_t)(void *, int, void **);
typedef int (*scr_win_destroy_t)(void *);

static struct {
    scr_get_cv_t get_cv; scr_win_iv_t win_iv; scr_win_pv_t win_pv; scr_win_destroy_t destroy;
    int tried;
} W;
static struct { void *win; char title[48]; } scr_win[SCR_WINS];
static volatile int scr_lock_word;
static volatile unsigned scr_due;           /* when the next dump is due (0: none) */
static int scr_off;                          /* a dump crashed before: none until the reboot */

EXPORT int screen_get_window_property_cv(void *win, int prop, int len, char *buf);
EXPORT int screen_destroy_window(void *win);

static void scr_lock(void) { while (__sync_lock_test_and_set(&scr_lock_word, 1)) usleep(1000); }
static void scr_unlock(void) { __sync_lock_release(&scr_lock_word); }

static void scr_resolve(void)
{
    void *h;
    if (W.tried) return;
    W.tried = 1;
    h = dlopen("libscreen.so.1", RTLD_LAZY);
    if (!h) return;
    W.get_cv = (scr_get_cv_t)dlsym(h, "screen_get_window_property_cv");
    W.win_iv = (scr_win_iv_t)dlsym(h, "screen_get_window_property_iv");
    W.win_pv = (scr_win_pv_t)dlsym(h, "screen_get_window_property_pv");
    W.destroy = (scr_win_destroy_t)dlsym(h, "screen_destroy_window");
    /* the loader must have given libscreen's own functions, not these exports again */
    if ((void *)W.get_cv == (void *)screen_get_window_property_cv || (void *)W.destroy == (void *)screen_destroy_window) {
        LOG("scr: libscreen functions resolve to this library: window names and destroy pass nowhere");
        W.get_cv = NULL; W.destroy = NULL;
    }
}

static int scr_is_dispid(const char *t)
{
    return t[0] == 'D' && t[1] == 'i' && t[2] == 's' && t[3] == 'p' && t[4] == 'I' && t[5] == 'd' && t[6] == '[';
}

EXPORT int screen_get_window_property_cv(void *win, int prop, int len, char *buf)
{
    int r;
    scr_resolve();
    if (!W.get_cv) return -1;
    r = W.get_cv(win, prop, len, buf);
    if (r == 0 && prop == SCR_P_ID_STRING && buf && len > 7 && scr_is_dispid(buf)) {
        int k, free_k = -1;
        scr_lock();
        for (k = 0; k < SCR_WINS; k++) {
            if (scr_win[k].win == win) break;
            if (!scr_win[k].win && free_k < 0) free_k = k;
        }
        if (k == SCR_WINS) k = free_k;
        if (k >= 0) {
            int i;
            scr_win[k].win = win;
            for (i = 0; i + 1 < (int)sizeof(scr_win[k].title) && i < len && buf[i]; i++) scr_win[k].title[i] = buf[i];
            scr_win[k].title[i] = 0;
        }
        scr_unlock();
    }
    return r;
}

EXPORT int screen_destroy_window(void *win)
{
    int k;
    scr_resolve();
    scr_lock();
    for (k = 0; k < SCR_WINS; k++) if (scr_win[k].win == win) scr_win[k].win = NULL;
    scr_unlock();
    return W.destroy ? W.destroy(win) : -1;
}

/* Advanced.LOG_LEVEL of the settings file (the jar's MIBLogger levels: 2 = debug) */
static int scr_debug_on(void)
{
    char t[1024];
    ssize_t n;
    int fd = open(SCR_SETTINGS_FILE, O_RDONLY);
    if (fd < 0) return 0;
    n = read(fd, t, sizeof(t) - 1);
    close(fd);
    if (n <= 0) return 0;
    t[n] = 0;
    return sf_get(t, "Advanced.LOG_LEVEL", 3u) <= 2u;
}

/* in delay_ms, if the debug log is on (decided when the dump runs) */
static void scr_dump_later(unsigned delay_ms)
{
    if (!scr_off) scr_due = (now_ms() + delay_ms) | 1u;
}

static void scr_dump(const char *why)
{
    void *ctx = NULL, *list[32];
    int iv[16], n, k;
    LOG(why);
    if (!px_resolve()) { LOG("scr: Screen functions missing"); return; }
    if (S.ctx_create(&ctx, SCR_DISPLAY_MANAGER_CONTEXT) == 0 && ctx) {
        for (k = 0; k < 16; k++) iv[k] = -1;
        if (S.ctx_iv(ctx, SCR_PROP_DISPLAY_COUNT, iv) == 0 && iv[0] >= 1 && iv[0] <= PX_MAX_DISPLAYS) {
            n = iv[0];
            for (k = 0; k < 32; k++) list[k] = NULL;
            if (S.ctx_pv(ctx, SCR_PROP_DISPLAYS, list) == 0)
                for (k = 0; k < n; k++) {
                    int v[5], w = -1, h = -1;
                    px_size(list[k], &w, &h);
                    v[0] = k; v[1] = px_disp_iv(list[k], SCR_PROP_ID); v[2] = px_disp_iv(list[k], SCR_PROP_TYPE); v[3] = w; v[4] = h;
                    px_logn("scr: display (index id type w h)", v, 5);
                }
        }
        S.ctx_destroy(ctx);
    } else LOG("scr: no display manager context");
    scr_resolve();
    if (!W.win_iv || !W.win_pv) { LOG("scr: window functions missing"); return; }
    scr_lock();
    for (k = 0; k < SCR_WINS; k++) {
        void *disp = NULL;
        int v[10], j, p[2];
        char b[256], *o;                       /* title 47 + text 60 + 11 numbers of up to 12 */
        if (!scr_win[k].win) continue;
        for (j = 0; j < 10; j++) v[j] = -1;
        if (W.win_pv(scr_win[k].win, SCR_P_DISPLAY, &disp) == 0 && disp) v[0] = px_disp_iv(disp, SCR_PROP_ID);
        p[0] = p[1] = -1; if (W.win_iv(scr_win[k].win, SCR_P_POSITION, p) == 0) { v[1] = p[0]; v[2] = p[1]; }
        p[0] = p[1] = -1; if (W.win_iv(scr_win[k].win, SCR_P_SIZE, p) == 0) { v[3] = p[0]; v[4] = p[1]; }
        p[0] = p[1] = -1; if (W.win_iv(scr_win[k].win, SCR_P_SRC_POS, p) == 0) { v[5] = p[0]; v[6] = p[1]; }
        p[0] = p[1] = -1; if (W.win_iv(scr_win[k].win, SCR_P_SRC_SIZE, p) == 0) { v[7] = p[0]; v[8] = p[1]; }
        p[0] = -1; if (W.win_iv(scr_win[k].win, SCR_P_VISIBLE, p) == 0) v[9] = p[0];
        p[0] = -1; W.win_iv(scr_win[k].win, SCR_P_ZORDER, p);
        o = put(b, "scr: window "); o = put(o, scr_win[k].title);
        o = put(o, " display x y w h src x y w h visible z:");
        for (j = 0; j < 11; j++) {
            int x = j < 10 ? v[j] : p[0];
            *o++ = ' ';
            if (x < 0) { *o++ = '-'; x = x == -2147483647 - 1 ? 0 : -x; }
            o = put_u(o, (unsigned)x);
        }
        *o = 0;
        LOG(b);
    }
    scr_unlock();
}

static void *scr_thread(void *arg)
{
    (void)arg;
    if (exists(SCR_RUN_FILE)) { scr_off = 1; LOG("scr: last dump did not end, dumps off until the next reboot"); return NULL; }
    for (;;) {
        unsigned due;
        usleep(250000);
        due = scr_due;
        if (!due || (int)(now_ms() - due) < 0) continue;
        scr_due = 0;
        if (!scr_debug_on()) continue;
        { int fd = open(SCR_RUN_FILE, O_WRONLY | O_CREAT | O_TRUNC, 0666); if (fd >= 0) close(fd); }
        scr_dump("scr: windows and displays");
        unlink(SCR_RUN_FILE);
    }
    return NULL;
}

static void scr_start(void)
{
    int t;
    if (pthread_create(&t, NULL, scr_thread, NULL) != 0) LOG("scr: thread not started"); else thread_name(t, "kb_scr");
}
