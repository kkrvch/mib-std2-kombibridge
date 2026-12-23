package de.aatokombi;

import de.adi961.miblogger.MIBLogger;

/**
 * The settings of the AAtoKombi screens in the Green Engineering Menu (gem/aatokombi.esd).
 *
 * Every entry is a key of the HMI's own GEM namespace (NS, served by the GEMExchange shadow) and,
 * for most, one of the non-final values of Config, which this class overwrites: the values in
 * Config are the defaults, the ones changed in the menu are kept in FILE ("Group.NAME=value" per
 * line) and win from the next HMI start on. A few entries are read only by the libgal (the
 * densities, the Desktop Head Unit identity): it reads FILE at every connection of the phone.
 * Status lines (STATUS_*) and actions (ACTION_*, buttons) are keys too. Java 1.3 source; never throws.
 */
public final class Settings {
    private Settings() {}

    /** NamespaceHMI.NAMESPACE: the GEM namespace the HMI answers itself ("hmi 0x01be00df"). */
    public static final int NS = 0x01be00df;
    static final String FILE = "/tsd/var/aatokombi/settings";

    // kinds
    private static final int BOOL = 0;      // Config boolean, 0 / 1 in the menu
    private static final int INT = 1;       // Config int
    private static final int FILE_INT = 2;  // only in FILE (the libgal's); default from the final Config value
    private static final int FILE_BOOL = 3;

    /** key, kind, group, name, min, max */
    private static final Object[][] ENTRIES = {
        // cluster map
        {new Integer(9001), new Integer(BOOL), "ClusterMap", "MODE_CYCLE", null, null},
        {new Integer(9002), new Integer(INT), "ClusterMap", "MODE_KEY", new Integer(0), new Integer(10)},
        {new Integer(9003), new Integer(BOOL), "ClusterMap", "START_ON_MAP", null, null},
        {new Integer(9004), new Integer(BOOL), "ClusterMap", "AA_MAP_ONLY_DURING_GUIDANCE", null, null},
        {new Integer(9005), new Integer(BOOL), "ClusterMap", "HIDE_PLATE_ON_AA_MAP", null, null},
        // insets (9012 = the template, kept by ClusterInsets)
        {new Integer(9011), new Integer(INT), "ClusterMap", "INSETS_KEY", new Integer(0), new Integer(2)},
        // manoeuvre stages
        {new Integer(9021), new Integer(BOOL), "ManeuverStages", "FOLLOW_STREET", null, null},
        {new Integer(9022), new Integer(BOOL), "ManeuverStages", "PREPARE", null, null},
        {new Integer(9023), new Integer(INT), "ManeuverStages", "NEAR_METERS", new Integer(0), new Integer(3000)},
        {new Integer(9024), new Integer(INT), "ManeuverStages", "NEAR_SECONDS", new Integer(0), new Integer(300)},
        {new Integer(9025), new Integer(INT), "ManeuverStages", "PREPARE_METERS", new Integer(0), new Integer(5000)},
        {new Integer(9026), new Integer(INT), "ManeuverStages", "PREPARE_SECONDS", new Integer(0), new Integer(600)},
        // navigation on the cluster
        {new Integer(9031), new Integer(BOOL), "Navigation", "ENABLED", null, null},
        {new Integer(9032), new Integer(BOOL), "Navigation", "SHOW_NEXT_MANEUVER", null, null},
        {new Integer(9033), new Integer(BOOL), "Navigation", "SHOW_DOUBLE_TURN", null, null},
        {new Integer(9034), new Integer(BOOL), "Navigation", "SHOW_JUNCTION_SCHEMATIC", null, null},
        {new Integer(9035), new Integer(BOOL), "Advanced", "SUPPRESS_NAV_ACTIVE_PLACEHOLDER", null, null},
        // media
        {new Integer(9041), new Integer(BOOL), "Media", "ENABLED", null, null},
        {new Integer(9042), new Integer(BOOL), "Media", "SHOW_PROGRESS", null, null},
        {new Integer(9043), new Integer(BOOL), "Media", "SHOW_COVER_ART", null, null},
        // connection (the libgal reads these at every connection)
        {new Integer(9051), new Integer(FILE_INT), "ClusterMap", "DPI", new Integer(60), new Integer(320)},
        {new Integer(9052), new Integer(FILE_INT), "Advanced", "HEAD_UNIT_DPI", new Integer(0), new Integer(400)},
        {new Integer(9053), new Integer(FILE_BOOL), "Advanced", "DESKTOP_HEAD_UNIT", null, null},
        // the log level (the menu's "Debug log" choice, KEY_DEBUG_LOG, sets it to DEBUG or INFO)
        {new Integer(9062), new Integer(INT), "Advanced", "LOG_LEVEL", new Integer(1), new Integer(5)},
    };
    static final int KEY_TEMPLATE = 9012;
    static final int KEY_DEBUG_LOG = 9061;
    static final int ACTION_RECONNECT = 9059;
    static final int ACTION_COPY_LOGS = 9071;
    static final int ACTION_RESET = 9072;
    static final int ACTION_TABLE = 9073;
    static final int ACTION_DM_GUARD = 9074;
    static final int ACTION_SAVE_INSETS = 9075;
    /** The insets editor's sliders: top, bottom, left, right (InsetsEditor). */
    static final int KEY_INSET_FIRST = 9013;
    static final int KEY_INSET_LAST = 9016;
    static final int STATUS_FIRST = 9101;
    static final int STATUS_LAST = 9109;

    /**
     * The current values and the defaults (Config's values when its group was initialised), by
     * entry. Guarded by LOCK. LOCK is never held while a class is initialised or while another
     * class of the mod is called: a thread that holds it only touches these arrays, FILE and fields
     * of Config groups that are already initialised (see ready()).
     */
    private static final int[] values = new int[ENTRIES.length];
    private static final int[] defaults = new int[ENTRIES.length];
    private static final Object LOCK = new Object();
    private static String lastAction = "";

    private static int key(int i) { return ((Integer) ENTRIES[i][0]).intValue(); }
    private static int kind(int i) { return ((Integer) ENTRIES[i][1]).intValue(); }
    static String name(int i) { return ENTRIES[i][2] + "." + ENTRIES[i][3]; }

    static int index(int key) {
        for (int i = 0; i < ENTRIES.length; i++) {
            if (key(i) == key) return i;
        }
        return -1;
    }

    private static int clampValue(int i, int v) {
        int k = kind(i);
        if (k == BOOL || k == FILE_BOOL) return v != 0 ? 1 : 0;
        int min = ((Integer) ENTRIES[i][4]).intValue(), max = ((Integer) ENTRIES[i][5]).intValue();
        return v < min ? min : v > max ? max : v;
    }

    private static java.lang.reflect.Field field(int i) throws Exception {
        return Class.forName("de.aatokombi.Config$" + ENTRIES[i][2]).getField((String) ENTRIES[i][3]);
    }

    private static int readField(int i) {
        try {
            java.lang.reflect.Field f = field(i);
            if (kind(i) == BOOL || kind(i) == FILE_BOOL) return f.getBoolean(null) ? 1 : 0;
            return f.getInt(null);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void writeField(int i, int v) {
        if (kind(i) != BOOL && kind(i) != INT) return;            // the libgal's: only in FILE
        try {
            java.lang.reflect.Field f = field(i);
            if (kind(i) == BOOL) f.setBoolean(null, v != 0);
            else f.setInt(null, v);
        } catch (Throwable t) {
            Quiet.note("Settings#1", t);
        }
    }

    /** A value FILE does not set. */
    static final int ABSENT = Integer.MIN_VALUE;

    /**
     * FILE, read once when the first Config group is initialised. Touches neither Config nor
     * MIBLogger (whose instance reads Config.Advanced), so its initialisation cannot wait for a
     * Config group.
     */
    private static final class Stored {
        private Stored() {}
        static final int[] VALUES = fileValues(read(FILE));
    }

    /** FILE's text by entry: the value it sets, clamped, or ABSENT. */
    static int[] fileValues(String text) {
        int[] v = new int[ENTRIES.length];
        for (int i = 0; i < v.length; i++) v[i] = ABSENT;
        if (text != null) parseInto(text, v);
        for (int i = 0; i < v.length; i++) if (v[i] != ABSENT) v[i] = clampValue(i, v[i]);
        return v;
    }

    /**
     * From the static initialiser of the Config group named group, on the thread that initialises
     * it: records that group's defaults and puts FILE's values over them. Touches no other group,
     * so two threads that initialise two groups at the same time cannot wait for each other (the
     * old Settings.load() read every group from inside the first one's initialiser, under the
     * Settings monitor, and deadlocked when another group was initialised at the same moment).
     */
    static void apply(String group) {
        try {
            int[] file = Stored.VALUES;
            for (int i = 0; i < ENTRIES.length; i++) {
                if (!group.equals(ENTRIES[i][2])) continue;
                int d = readField(i);       // this group: it is being initialised on this thread
                int v = file[i] != ABSENT ? file[i] : d;
                synchronized (LOCK) {
                    defaults[i] = d;
                    values[i] = v;
                }
                if (v != d) writeField(i, v);
            }
            if ("Advanced".equals(group)) {
                // No setLogLevel needed: the MIBLogger instance takes Config.Advanced.LOG_LEVEL when
                // it is made, which needs this group initialised, so it already sees FILE's level.
                // Logging from here is safe: Advanced's initialisation waits for no other group.
                int n = 0;
                for (int i = 0; i < file.length; i++) if (file[i] != ABSENT) n++;
                if (n > 0) MIBLogger.getInstance().info("settings: " + n + " values from " + FILE);
            }
        } catch (Throwable t) {
            Quiet.note("Settings#2", t);
        }
    }

    private static final String[] GROUPS = {"Navigation", "ManeuverStages", "Media", "ClusterMap", "Advanced"};

    /**
     * Before the menu reads or writes: every Config group initialised (each applies its own values),
     * with no lock held, so that LOCK is later taken only around groups that are ready.
     */
    static void ready() {
        for (int g = 0; g < GROUPS.length; g++) {
            try {
                Class.forName("de.aatokombi.Config$" + GROUPS[g]);
            } catch (Throwable t) {
                Quiet.note("Settings#3", t);
            }
        }
    }

    /** "Group.NAME=value" lines into v (by entry); returns how many lines matched. Bad lines are skipped. */
    static int parseInto(String text, int[] v) {
        int n = 0, p = 0;
        while (p < text.length()) {
            int e = text.indexOf('\n', p);
            if (e < 0) e = text.length();
            String line = text.substring(p, e).trim();
            p = e + 1;
            int eq = line.indexOf('=');
            if (eq <= 0 || line.startsWith("#")) continue;
            String nm = line.substring(0, eq).trim();
            int val;
            try { val = Integer.parseInt(line.substring(eq + 1).trim()); } catch (Throwable t) { continue; }
            for (int i = 0; i < ENTRIES.length; i++) {
                if (name(i).equals(nm)) { v[i] = val; n++; break; }
            }
        }
        return n;
    }

    /** FILE's text: the entries that differ from their default. */
    static String format(int[] v, int[] d) {
        StringBuffer sb = new StringBuffer("# AAtoKombi settings, changed in the Green Engineering Menu\n");
        for (int i = 0; i < ENTRIES.length; i++) {
            if (v[i] != d[i]) sb.append(name(i)).append('=').append(v[i]).append('\n');
        }
        return sb.toString();
    }

    private static void save() {
        write(FILE, format(values, defaults));
    }

    /** Whether key is one of ours (an entry, the template, a status line or an action). */
    public static boolean owns(long key) {
        int k = (int) key;
        return index(k) >= 0 || k == KEY_TEMPLATE || k == KEY_DEBUG_LOG || (k >= STATUS_FIRST && k <= STATUS_LAST)
                || (k >= KEY_INSET_FIRST && k <= KEY_INSET_LAST) || isAction(k);
    }

    /** The menu reads an int. */
    public static int readInt(long key) {
        ready();
        int k = (int) key;
        if (k == KEY_TEMPLATE) return ClusterInsets.current();
        if (k >= KEY_INSET_FIRST && k <= KEY_INSET_LAST) return InsetsEditor.read(k - KEY_INSET_FIRST);
        if (k == KEY_DEBUG_LOG) return Config.Advanced.LOG_LEVEL <= MIBLogger.DEBUG ? 1 : 0;
        int i = index(k);
        if (i < 0) return 0;
        synchronized (LOCK) {
            return values[i];
        }
    }

    /** The menu writes a string: a GEM "button" without a type ("value hmi ns key 1"). Taken as an int. */
    public static void writeString(long key, String v) {
        int i;
        try {
            i = Integer.parseInt(v == null ? "" : v.trim());
        } catch (Throwable t) {
            ClusterVideo.log("GEM write " + (int) key + " = '" + v + "': not a number");
            return;
        }
        writeInt(key, i);
    }

    /** The menu writes an int (a setting, or an action). */
    public static void writeInt(long key, int v) {
        ready();
        int k = (int) key;
        ClusterVideo.log("GEM write " + k + " = " + v);
        try {
            if (k == KEY_TEMPLATE) { ClusterInsets.set(v); return; }
            if (k >= KEY_INSET_FIRST && k <= KEY_INSET_LAST) {
                String r = InsetsEditor.write(k - KEY_INSET_FIRST, v);
                if (r.length() > 0) lastAction = r;
                return;
            }
            if (k == KEY_DEBUG_LOG) { k = 9062; v = v != 0 ? MIBLogger.DEBUG : MIBLogger.INFO; }
            if (isAction(k)) {
                if (v == 0 || !firstWrite(k)) return;
                if (k == ACTION_RECONNECT) reconnect();
                else if (k == ACTION_COPY_LOGS) lastAction = LogCopy.copy();
                else if (k == ACTION_RESET) reset();
                else if (k == ACTION_DM_GUARD) lastAction = DmGuard.reset();
                else if (k == ACTION_SAVE_INSETS) lastAction = InsetsEditor.save();
                else lastAction = ClusterInsets.restoreTable();
                return;
            }
            synchronized (LOCK) {
                int i = index(k);
                if (i < 0) return;
                values[i] = clampValue(i, v);
                writeField(i, values[i]);
                save();
            }
            applied(k);
        } catch (Throwable t) {
            Quiet.note("Settings#4", t);
        }
    }

    private static boolean isAction(int k) {
        return k == ACTION_RECONNECT || k == ACTION_COPY_LOGS || k == ACTION_RESET || k == ACTION_TABLE
                || k == ACTION_DM_GUARD || k == ACTION_SAVE_INSETS;
    }

    private static int lastActionKey;
    private static long lastActionTime;

    /** The menu may write a value twice: an action runs once per press. */
    private static synchronized boolean firstWrite(int k) {
        long now = System.currentTimeMillis();
        if (k == lastActionKey && now - lastActionTime < 2000) return false;
        lastActionKey = k;
        lastActionTime = now;
        return true;
    }

    /** What has to follow a change at once. */
    private static void applied(int key) {
        if (key == 9004 || key == 9031) ClusterVideo.applyMode();
        if (key == 9005) KombiMap.refreshPlate();
        if (key == 9051 || key == 9052 || key == 9053) lastAction = "Reconnect Android Auto to apply";
        if (key == 9062) MIBLogger.getInstance().setLogLevel(Config.Advanced.LOG_LEVEL);
    }

    private static void reconnect() {
        ClusterVideo.sendCommand("reconnect");
        lastAction = ClusterVideo.session() ? "Reconnecting Android Auto..." : "Android Auto is not connected";
    }

    /** Back to the values of Config (and the build's log level); FILE is emptied. */
    private static void reset() {
        synchronized (LOCK) {
            for (int i = 0; i < ENTRIES.length; i++) {
                values[i] = defaults[i];
                writeField(i, defaults[i]);
            }
            save();
        }
        ClusterVideo.applyMode();
        KombiMap.refreshPlate();
        MIBLogger.getInstance().setLogLevel(Config.Advanced.LOG_LEVEL);
        lastAction = "Settings reset to the build's defaults";
    }

    /** The menu reads a status line. */
    public static String readString(long key) {
        try {
            switch ((int) key) {
                case 9101: return ClusterVideo.session() ? (ClusterVideo.alive() ? "connected, AA map shown" : "connected")
                        : "not connected";
                case 9102: return ClusterVideo.modeName(ClusterVideo.mode());
                case 9103: { String a = read("/dev/shmem/aa_nav_app"); return a == null ? "-" : a.trim(); }
                case 9104: return ClusterInsets.name(ClusterInsets.current()) + ", sent " + probe("live_t") + " "
                        + probe("live_b") + " " + probe("live_l") + " " + probe("live_r");
                case 9105: return "cluster " + probe("cluster_dpi") + ", unit " + probe("main_dpi") + "/"
                        + probe("main_dpi_stock") + ", DHU " + ("1".equals(probe("dhu")) ? "on" : "off");
                case 9106: return lastAction;
                case 9107: return read(FILE) == null ? "build defaults" : "changed";
                case 9108: return DmGuard.text();
                case 9109: return InsetsEditor.status();
                default: return "";
            }
        } catch (Throwable t) {
            return "?";
        }
    }

    /** One "name=value" of the libgal's /dev/shmem/aa_cluster_probe, "-" if absent. */
    static String probe(String name) {
        String p = read("/dev/shmem/aa_cluster_probe");
        return probeValue(p, name);
    }

    static String probeValue(String p, String name) {
        if (p == null) return "-";
        String k = " " + name + "=";
        int a = (" " + p).indexOf(k);
        if (a < 0) return "-";
        a += k.length() - 1;
        int e = a;
        while (e < p.length() && p.charAt(e) > ' ') e++;
        return p.substring(a, e);
    }

    static String read(String path) {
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
