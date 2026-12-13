package de.aatokombi;

import de.adi961.miblogger.MIBLogger;

/**
 * The crash guard of libkb_dm.so (the DisplayManager hook that puts Android Auto's map on the
 * cluster): its state for the log and the Green Engineering Menu, and the menu's reset.
 *
 * libkb_dm writes STATE_FILE on every change: "dm_hook=&lt;on|off-file|off-sd|off-crashes|
 * off-decoder&gt; dm_strikes=&lt;n&gt; dm_dec_fails=&lt;n&gt;" (native/src/dm_hook.c). Two video sessions in a
 * row that did not end normally (the unit restarted or lost power while the phone's video was on
 * the cluster), or three failed decode runs in a row (mm-renderer's decoder broke), make it write
 * OFF_FILE: the hook then stays off at every start until that file is removed. Java 1.3 source;
 * never throws.
 */
public final class DmGuard {
    private DmGuard() {}

    static final String STATE_FILE = "/dev/shmem/aatokombi-dm-guard";
    static final String VAR = "/tsd/var/aatokombi/";
    static final String OFF_FILE = VAR + "video-off";
    static final String STRIKES_FILE = VAR + "dm-strikes";
    static final String BUSY_FILE = VAR + "dm-busy";
    static final String DEC_FAILS_FILE = VAR + "dm-dec-fails";
    static final String SD_FILE = "aatokombi-video-disable";
    private static final long CHECK_MS = 5000;

    private static long checkedMs;
    private static String lastText;

    /** One "name=value" of a state line, null if absent. */
    static String value(String line, String name) {
        if (line == null) return null;
        String k = " " + name + "=";
        String p = " " + line;
        int a = p.indexOf(k);
        if (a < 0) return null;
        a += k.length();
        int e = a;
        while (e < p.length() && p.charAt(e) > ' ') e++;
        return p.substring(a, e);
    }

    /** The state line as a short text (fits the menu's value column), "not loaded" without one. */
    static String describe(String line) {
        String st = value(line, "dm_hook");
        if (st == null || st.length() == 0 || "-".equals(st)) return "not loaded";
        int strikes = 0, fails = 0;
        try { strikes = Integer.parseInt(value(line, "dm_strikes")); } catch (Throwable t) {}
        try { fails = Integer.parseInt(value(line, "dm_dec_fails")); } catch (Throwable t) {}
        if ("on".equals(st)) {
            String s = "on";
            if (strikes > 0) s += ", " + strikes + " unfinished";
            if (fails > 0) s += ", " + fails + " decoder fail" + (fails > 1 ? "s" : "");
            return s;
        }
        if ("off-crashes".equals(st)) return "OFF after " + strikes + " crashes";
        if ("off-decoder".equals(st)) return "OFF after " + fails + " decoder failures";
        if ("off-sd".equals(st)) return "OFF: " + SD_FILE + " on SD";
        if ("off-file".equals(st)) return strikes >= 2 ? "OFF after " + strikes + " crashes" : "OFF: video-off file";
        return st;
    }

    /** The state now (for the menu). */
    public static String text() {
        return describe(Settings.read(STATE_FILE));
    }

    /** Whether the state line says the hook is off. */
    static boolean off(String line) {
        String st = value(line, "dm_hook");
        return st != null && st.startsWith("off");
    }

    /** Called on every cluster poll: logs the state when it changes (at most every CHECK_MS). */
    public static void poll() {
        long now = System.currentTimeMillis();
        if (now - checkedMs < CHECK_MS) return;
        checkedMs = now;
        try {
            String line = Settings.read(STATE_FILE);
            String t = describe(line);
            if (t.equals(lastText)) return;
            lastText = t;
            String hint = off(line) && !"off-sd".equals(value(line, "dm_hook"))
                    ? " - to turn it on: Green Engineering Menu, AAtoKombi -> Tools -> Re-enable the cluster video hook" : "";
            MIBLogger.getInstance().info("cluster video hook (libkb_dm): " + t + hint);
        } catch (Throwable t) {
            Quiet.note("DmGuard#1", t);
        }
    }

    /**
     * The menu's reset: removes OFF_FILE and STRIKES_FILE (and BUSY_FILE while the hook is off, when
     * no video session can be running). libkb_dm sees it within 2 s and runs again, without a
     * restart. Returns the text for the menu's "Last action".
     */
    public static String reset() {
        String line = Settings.read(STATE_FILE);
        boolean wasOff = off(line);
        int removed = delete(OFF_FILE) + delete(STRIKES_FILE) + delete(DEC_FAILS_FILE) + (wasOff ? delete(BUSY_FILE) : 0);
        String r;
        if ("off-sd".equals(value(line, "dm_hook"))) r = "SD card still has " + SD_FILE;
        else if (removed == 0) r = "Cluster video hook: nothing to reset";
        else r = "Cluster video hook re-enabled";
        MIBLogger.getInstance().info("cluster video hook reset: " + removed + " file(s) removed; " + r);
        checkedMs = 0;
        return r;
    }

    private static int delete(String path) {
        try {
            java.io.File f = new java.io.File(path);
            return f.exists() && f.delete() ? 1 : 0;
        } catch (Throwable t) {
            return 0;
        }
    }
}
