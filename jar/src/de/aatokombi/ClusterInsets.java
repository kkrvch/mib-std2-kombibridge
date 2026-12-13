package de.aatokombi;

/**
 * The insets template of Android Auto's map on the cluster (hide / narrow / medium / wide), chosen on the
 * wheel (Config.ClusterMap.INSETS_KEY), and the default insets table.
 *
 * The libgal reads both files: TEMPLATE_FILE in RAM (the template's word) and the table
 * /tsd/var/aatokombi/app-insets, and sends the phone the line for the app on the cluster, the
 * template and the guidance state (shim/src/app_insets.h). A change on the wheel goes to RAM only;
 * the flash copy SAVED_FILE is written by save(), when the ignition goes off (clamp 15; the unit
 * still runs then) or the AA session ends. The tables of the build (app-insets.txt next to
 * Config.java, and app-insets-800.txt for the 12.3" AID, which the libgal uses instead when
 * libkb_dm.so has found that cluster) are installed when the unit has none, or still has an
 * earlier build's default table (its first line is HEADER); the lines saved in the menu
 * (InsetsEditor.SAVED_MARK, at the end) are kept. Java 1.3 source; never throws.
 */
public final class ClusterInsets {
    private ClusterInsets() {}

    public static final int HIDE = 0;
    public static final int NARROW = 1;
    public static final int MEDIUM = 2;
    public static final int WIDE = 3;
    private static final String[] NAMES = {"hide", "narrow", "medium", "wide"};
    /**
     * The map scale sent to the cluster for each template while the AA map is on it. The cluster
     * shows a tenth of it in metres: hide nothing, narrow 50 m, medium 100 m, wide 200 m.
     */
    private static final int[] SCALES = {0, 500, 1000, 2000};

    /** The map scale the cluster shows for template t (metres). */
    public static int scale(int t) {
        return SCALES[clamp(t)];
    }

    /** The template now, read by the libgal (RAM). */
    static final String TEMPLATE_FILE = "/dev/shmem/aa_insets_template";
    /** The template kept for the next start (flash). */
    static final String SAVED_FILE = "/tsd/var/aatokombi/insets-template";
    static final String TABLE_FILE = "/tsd/var/aatokombi/app-insets";
    /** The 12.3" AID's table (pixels of the 800x480 frame). */
    static final String TABLE_FILE_800 = "/tsd/var/aatokombi/app-insets-800";
    /** The first line of a default table: a table that still starts with it is replaced by the build's. */
    static final String HEADER = "# AAtoKombi default table";

    private static int current = -1;
    private static boolean installed;
    /** The template in SAVED_FILE as last read or written; -1 none. */
    private static int saved = -2;

    /** The template's word, as the table and the template file have it. */
    public static String name(int t) {
        return t >= 0 && t < NAMES.length ? NAMES[t] : "?";
    }

    /** The template word -> index, -1 for anything else. */
    static int parse(String s) {
        if (s == null) return -1;
        s = s.trim();
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(s)) return i;
        }
        return -1;
    }

    /**
     * The template now: the RAM file (after an HMI restart), else the saved one, else
     * Config.ClusterMap.INSETS_TEMPLATE.
     */
    public static synchronized int current() {
        if (current < 0) {
            int t = parse(read(TEMPLATE_FILE));
            if (t < 0) t = savedTemplate();
            current = t >= 0 ? t : clamp(Config.ClusterMap.INSETS_TEMPLATE);
        }
        return current;
    }

    private static int savedTemplate() {
        if (saved == -2) saved = parse(read(SAVED_FILE));
        return saved;
    }

    /** Whether save() has to write: the template differs from the saved one. */
    static boolean needsSave(int now, int savedNow) {
        return now >= 0 && now != savedNow;
    }

    /** The template into flash, when it differs from the saved one; why = for the log. */
    public static synchronized void save(String why) {
        try {
            if (current < 0) return;                    // never chosen nor read: nothing to keep
            if (!needsSave(current, savedTemplate())) return;
            write(SAVED_FILE, name(current) + "\n");
            saved = current;
            ClusterVideo.log("insets template saved: " + name(current) + " (" + why + ")");
        } catch (Throwable t) {
            Quiet.note("ClusterInsets#2", t);
        }
    }

    /** One template wider (+1) or narrower (-1); stops at narrow and wide. */
    public static void step(int dir) {
        set(current() + (dir > 0 ? 1 : -1));
    }

    /** The next template, after wide narrow again. */
    public static void next() {
        set((current() + 1) % NAMES.length);
    }

    static synchronized void set(int t) {
        t = clamp(t);
        if (t == current()) {
            ClusterVideo.log("insets template stays " + name(t));
            return;
        }
        current = t;
        write(TEMPLATE_FILE, name(t) + "\n");
        ClusterVideo.log("insets template -> " + name(t));
        try { de.vw.mib.bap.mqbab2.navsd.functions.MapScale.poke(); } catch (Throwable x) { Quiet.note("ClusterInsets#3", x); }
    }

    private static int clamp(int t) {
        return t < HIDE ? HIDE : t > WIDE ? WIDE : t;
    }

    /**
     * Whether a table on the unit may be replaced by the build's: none, or a default one whose
     * default part (before the lines saved in the menu) differs.
     */
    static boolean replaceTable(String onUnit, String build) {
        if (onUnit == null) return true;
        String def = InsetsEditor.defaultPart(onUnit);
        return def.startsWith(HEADER) && !def.equals(build);
    }

    /** The table to install: the build's, and the lines saved in the menu from the unit's. */
    static String newTable(String onUnit, String build) {
        String saved = InsetsEditor.savedBlock(onUnit);
        if (saved.length() == 0) return build;
        return (build.endsWith("\n") ? build : build + "\n") + saved;
    }

    /**
     * Once per HMI start: the build's table onto the unit when replaceTable allows, and the RAM
     * template file when there is none.
     */
    public static synchronized void install() {
        hookIgnition();
        if (installed) return;
        installed = true;
        try {
            InsetsEditor.drop(null);                    // an edit of an earlier HMI run is not kept
            installTable(TABLE_FILE, AppInsetsDefault.TEXT, "insets table");
            installTable(TABLE_FILE_800, AppInsetsDefault.TEXT_800, "insets table 800x480");
            if (parse(read(TEMPLATE_FILE)) < 0) {
                write(TEMPLATE_FILE, name(current()) + "\n");   // RAM: the libgal needs a template
            }
        } catch (Throwable t) {
            Quiet.note("ClusterInsets#1", t);
        }
    }

    /** One table: the build's onto the unit when replaceTable allows; what = for the log. */
    private static void installTable(String file, String build, String what) {
        String unit = read(file);
        if (replaceTable(unit, build)) {
            write(file, newTable(unit, build));
            ClusterVideo.log(what + " " + (unit == null ? "installed" : "updated to the build's default"));
        } else if (unit != null && !unit.startsWith(HEADER)) {
            ClusterVideo.log(what + ": the unit's own (no default header), kept");
        }
    }

    private static boolean ignitionHooked;
    private static int ignitionTries;
    private static long ignitionTriedMs;

    /**
     * save() when the ignition goes off (the HMI's clamp 15 signal). The system API may not be up
     * yet at the first polls: tried every 5 s, at most 12 times. Logged; never throws.
     */
    private static void hookIgnition() {
        if (ignitionHooked || ignitionTries >= 12) return;
        long now = System.currentTimeMillis();
        if (ignitionTries > 0 && now - ignitionTriedMs < 5000L) return;
        ignitionTries++;
        ignitionTriedMs = now;
        try {
            de.vw.mib.asl.api.system.ASLSystemFactory.getSystemApi().getClampSignalService().addListener(
                new de.vw.mib.asl.api.system.powerstate.ClampSignalAdapter() {
                    public void onClamp15ValueChanged(boolean on) {
                        ClusterVideo.log("ignition (clamp 15) " + (on ? "on" : "off"));
                        if (!on) save("ignition off");
                    }
                });
            ignitionHooked = true;
            ClusterVideo.log("insets template: saved at ignition off");
        } catch (Throwable t) {
            if (ignitionTries >= 12) {
                ClusterVideo.log("insets template: no clamp 15 signal (" + t + "), saved only when the AA session ends");
            }
        }
    }

    /** The menu's "Restore the default insets table": the build's tables onto the unit (both clusters). */
    public static String restoreTable() {
        write(TABLE_FILE, AppInsetsDefault.TEXT);
        write(TABLE_FILE_800, AppInsetsDefault.TEXT_800);
        InsetsEditor.drop("default tables restored");
        ClusterVideo.log("insets tables: the build's defaults restored (GEM)");
        return "Default insets tables restored";
    }

    /** The whole file as text, null when it is missing or unreadable. */
    private static String read(String path) {
        java.io.FileInputStream in = null;
        try {
            java.io.File f = new java.io.File(path);
            if (!f.exists()) return null;
            in = new java.io.FileInputStream(f);
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[1024];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return new String(o.toByteArray(), "ISO-8859-1");
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable t) {}
        }
    }

    private static void write(String path, String text) {
        java.io.FileOutputStream o = null;
        try {
            o = new java.io.FileOutputStream(path);
            o.write(text.getBytes("ISO-8859-1"));
        } catch (Throwable t) {
            ClusterVideo.log("not written: " + path + ": " + t);
        } finally {
            try { if (o != null) o.close(); } catch (Throwable t) {}
        }
    }
}
