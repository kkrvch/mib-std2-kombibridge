package de.aatokombi;

/**
 * The insets editor of the menu's Insets screen: four sliders (top, bottom, left, right) for the
 * line of the insets table that matches now, and "Save these insets".
 *
 * The table is the one the libgal uses: app-insets, or app-insets-800 (pixels of 800x480) while
 * the 12.3" AID plays the decode mode (its probe's decode_mode=1 and cluster_800x480=1).
 * The line is the most specific one for now: the app on the cluster (google, waze, yandex, 2gis;
 * any other, or none yet: default), the template chosen (ClusterInsets) and "guide" while the phone
 * guides (the libgal's nav_status 1 or 3, as it picks the line itself). A slider move goes to the
 * libgal's manual file LIVE_FILE, which it sends the phone within half a second and which wins over
 * the table while it exists. The edit is dropped (LIVE_FILE removed: the table's line again) when the
 * key changes, the AA session ends or the HMI starts. Saving writes the line to the block SAVED_MARK
 * at the end of the table on the unit: the block is kept when a new build replaces the default part
 * (ClusterInsets.install) and removed by "Restore the default table". Java 1.3 source; never throws.
 */
public final class InsetsEditor {
    private InsetsEditor() {}

    /** The libgal's manual insets "top bottom left right" (RAM). */
    static final String LIVE_FILE = "/dev/shmem/aa_cluster_insets";
    static final String APP_FILE = "/dev/shmem/aa_nav_app";
    /** The first line of the block of lines saved in the menu, at the end of the table. */
    static final String SAVED_MARK = "# Saved in the menu";
    /** The phone's frame the insets are in (1280x720; 800x480 on the 12.3" AID). */
    static final int W = 1280, H = 720, W800 = 800, H800 = 480;
    /** The libgal reads at most 4095 bytes of the table. */
    static final int TABLE_MAX = 4000;
    /** The apps the detection reports (native/src/nav_app_classify.h); "default" covers the rest. */
    static final String[] APPS = {"google", "waze", "yandex", "2gis"};
    private static final String[] SIDES = {"top", "bottom", "left", "right"};

    private static int[] edit;
    private static String editKey;
    private static long checkedMs;

    // ---- pure helpers (tested) ----

    /** The table's app word for the classifier's name: one of APPS, else "default". */
    static String app(String navApp) {
        String a = navApp == null ? "" : navApp.trim();
        int e = 0;
        while (e < a.length() && ((a.charAt(e) >= 'a' && a.charAt(e) <= 'z') || (a.charAt(e) >= '0' && a.charAt(e) <= '9'))) e++;
        a = a.substring(0, e);
        for (int i = 0; i < APPS.length; i++) {
            if (APPS[i].equals(a)) return a;
        }
        return "default";
    }

    /** The key of the most specific line: "app tpl" or "app tpl guide". */
    static String key(String app, String tpl, boolean guide) {
        return app + " " + tpl + (guide ? " guide" : "");
    }

    private static boolean isTemplate(String w) {
        return "hide".equals(w) || "narrow".equals(w) || "medium".equals(w) || "wide".equals(w);
    }

    /**
     * One table line: {key, top, bottom, left, right} as strings (key = the words before the
     * numbers, one space between them), or null for a comment, a blank or a bad line.
     */
    static String[] parseLine(String line) {
        String s = line.trim();
        if (s.length() == 0 || s.charAt(0) == '#') return null;
        java.util.Vector words = new java.util.Vector();
        int p = 0;
        while (p < s.length()) {
            while (p < s.length() && (s.charAt(p) == ' ' || s.charAt(p) == '\t' || s.charAt(p) == ',')) p++;
            int b = p;
            while (p < s.length() && s.charAt(p) != ' ' && s.charAt(p) != '\t' && s.charAt(p) != ',') p++;
            if (p > b) words.addElement(s.substring(b, p));
        }
        StringBuffer key = new StringBuffer();
        int i = 0;
        // the first word is the app (2gis starts with a digit), then words up to the first number
        while (i < words.size() && (i == 0 || !Character.isDigit(((String) words.elementAt(i)).charAt(0)))) {
            if (key.length() > 0) key.append(' ');
            key.append((String) words.elementAt(i));
            i++;
        }
        if (key.length() == 0 || words.size() - i < 4) return null;
        String[] r = new String[5];
        r[0] = key.toString();
        for (int k = 0; k < 4; k++) {
            String w = (String) words.elementAt(i + k);
            for (int c = 0; c < w.length(); c++) {
                if (!Character.isDigit(w.charAt(c))) return null;
            }
            r[k + 1] = w;
        }
        return r;
    }

    /**
     * The insets the libgal takes from the table (shim/src/app_insets.h appins_lookup_tpl): the
     * most specific matching line (template 2, guide 1; among equals the last), the app's lines
     * before the default ones. from[0] gets the line's key. null when no line matches.
     */
    static int[] lookup(String table, String app, String tpl, boolean guide, String[] from) {
        if (table == null) return null;
        int[] best = {-1, -1};
        int[][] got = new int[2][];
        String[] keys = new String[2];
        int p = 0;
        while (p < table.length()) {
            int e = table.indexOf('\n', p);
            if (e < 0) e = table.length();
            String[] l = parseLine(table.substring(p, e));
            p = e + 1;
            if (l == null) continue;
            String[] w = split(l[0]);
            int who = w[0].equals(app) ? 0 : w[0].equals("default") ? 1 : -1;
            if (who < 0) continue;
            int score = 0, k = 1;
            boolean ok = true;
            if (k < w.length && isTemplate(w[k])) {
                if (!w[k].equals(tpl)) ok = false;
                score += 2;
                k++;
            }
            if (k < w.length && "guide".equals(w[k])) {
                if (!guide) ok = false;
                score += 1;
                k++;
            }
            if (k != w.length || !ok || score < best[who]) continue;
            int[] v = new int[4];
            try {
                for (int j = 0; j < 4; j++) v[j] = Integer.parseInt(l[j + 1]);
            } catch (Throwable t) {
                continue;
            }
            best[who] = score;
            got[who] = v;
            keys[who] = l[0];
        }
        int who = best[0] >= 0 ? 0 : best[1] >= 0 ? 1 : -1;
        if (who < 0) return null;
        if (from != null) from[0] = keys[who];
        return got[who];
    }

    private static String[] split(String key) {
        java.util.Vector v = new java.util.Vector();
        int p = 0;
        while (p <= key.length()) {
            int e = key.indexOf(' ', p);
            if (e < 0) e = key.length();
            if (e > p) v.addElement(key.substring(p, e));
            p = e + 1;
        }
        String[] r = new String[v.size()];
        v.copyInto(r);
        return r;
    }

    /** The table up to SAVED_MARK (the whole table without one). */
    static String defaultPart(String table) {
        int m = markAt(table);
        return m < 0 ? table : table.substring(0, m);
    }

    /** The block from SAVED_MARK on, "" without one. */
    static String savedBlock(String table) {
        int m = table == null ? -1 : markAt(table);
        return m < 0 ? "" : table.substring(m);
    }

    private static int markAt(String table) {
        if (table.startsWith(SAVED_MARK)) return 0;
        int m = table.indexOf("\n" + SAVED_MARK);
        return m < 0 ? -1 : m + 1;
    }

    /** The table with the line "key v" in the saved block, in place of a saved line with the same key. */
    static String withSaved(String table, String key, int[] v) {
        String def = defaultPart(table);
        if (def.length() > 0 && !def.endsWith("\n")) def += "\n";
        String block = savedBlock(table);
        StringBuffer out = new StringBuffer(def);
        out.append(SAVED_MARK).append(" (they win over the lines above; \"Restore the default table\" removes them)\n");
        int p = block.indexOf('\n');
        p = p < 0 ? block.length() : p + 1;                 // past the mark line
        while (p < block.length()) {
            int e = block.indexOf('\n', p);
            if (e < 0) e = block.length();
            String line = block.substring(p, e);
            p = e + 1;
            String[] l = parseLine(line);
            if (l != null && l[0].equals(key)) continue;    // the old line for this key
            if (line.trim().length() > 0) out.append(line).append('\n');
        }
        out.append(line(key, v));
        return out.toString();
    }

    static String line(String key, int[] v) {
        return key + " " + v[0] + " " + v[1] + " " + v[2] + " " + v[3] + "\n";
    }

    /** v with side i set to x, kept inside the frame w x h: top + bottom and left + right below its size. */
    static int[] fit(int[] v, int i, int x, int w, int h) {
        int[] r = {v[0], v[1], v[2], v[3]};
        int size = i < 2 ? h : w;
        int other = r[i ^ 1];
        if (x < 0) x = 0;
        if (x > size - 1 - other) x = size - 1 - other;
        r[i] = x;
        return r;
    }

    // ---- the unit ----

    /** Whether the libgal uses the 12.3" AID's table and frame now. */
    private static boolean aid800() {
        return "1".equals(Settings.probe("decode_mode")) && "1".equals(Settings.probe("cluster_800x480"));
    }

    /** Now: [0] the key, [1] the key of the line the values come from (or "the connection's"); values in v. */
    private static String[] now(int[] v) {
        String tpl = ClusterInsets.name(ClusterInsets.current());
        String st = Settings.probe("nav_status");
        boolean guide = "1".equals(st) || "3".equals(st);
        String app = app(Settings.read(APP_FILE));
        String[] from = new String[1];
        int[] got = lookup(Settings.read(aid800() ? ClusterInsets.TABLE_FILE_800 : ClusterInsets.TABLE_FILE), app, tpl, guide, from);
        if (got == null) {
            from[0] = "the connection's";
            got = new int[4];
            for (int k = 0; k < 4; k++) {
                try { got[k] = Integer.parseInt(Settings.probe("insets_" + "tblr".charAt(k))); } catch (Throwable t) { got[k] = 0; }
            }
        }
        for (int k = 0; k < 4; k++) v[k] = got[k];
        return new String[]{key(app, tpl, guide), from[0]};
    }

    /** The slider of side i (0 top .. 3 right) reads. */
    public static synchronized int read(int i) {
        try {
            int[] v = new int[4];
            String[] n = now(v);
            if (edit != null && !n[0].equals(editKey)) drop("now " + n[0]);
            return edit != null ? edit[i] : v[i];
        } catch (Throwable t) {
            Quiet.note("InsetsEditor#1", t);
            return 0;
        }
    }

    /** The slider of side i moved to x: sent at once, not saved. Returns the status for the menu. */
    public static synchronized String write(int i, int x) {
        try {
            if (!ClusterVideo.session()) return "Android Auto is not connected";
            int[] v = new int[4];
            String[] n = now(v);
            if (edit == null || !n[0].equals(editKey)) {
                edit = v;
                editKey = n[0];
            }
            boolean a = aid800();
            edit = fit(edit, i, x, a ? W800 : W, a ? H800 : H);
            writeFile(LIVE_FILE, edit[0] + " " + edit[1] + " " + edit[2] + " " + edit[3] + "\n");
            ClusterVideo.log("insets edit " + editKey + ": " + SIDES[i] + " " + edit[i]);
            return "";
        } catch (Throwable t) {
            Quiet.note("InsetsEditor#2", t);
            return "?";
        }
    }

    /** The menu's "Save these insets": the line for now into the saved block. */
    public static synchronized String save() {
        try {
            int[] v = new int[4];
            String[] n = now(v);
            if (edit != null && n[0].equals(editKey)) v = edit;
            boolean a = aid800();
            String file = a ? ClusterInsets.TABLE_FILE_800 : ClusterInsets.TABLE_FILE;
            String table = Settings.read(file);
            if (table == null) table = a ? AppInsetsDefault.TEXT_800 : AppInsetsDefault.TEXT;
            String t = withSaved(table, n[0], v);
            if (t.length() > TABLE_MAX) return "Not saved: the table would be too long";
            writeFile(file, t);
            String l = line(n[0], v).trim();
            ClusterVideo.log("insets saved" + (a ? " (800x480 table): " : ": ") + l);
            drop(null);                                     // the libgal takes the saved line now
            return "Saved: " + l;
        } catch (Throwable t) {
            Quiet.note("InsetsEditor#3", t);
            return "Not saved";
        }
    }

    /** The status line: the key, where the values come from, and whether they are edited. */
    public static synchronized String status() {
        try {
            int[] v = new int[4];
            String[] n = now(v);
            if (edit != null && n[0].equals(editKey)) return n[0] + ": edited, not saved";
            return n[0] + (n[0].equals(n[1]) ? ": its own line" : ": from " + n[1]);
        } catch (Throwable t) {
            return "?";
        }
    }

    /** From ClusterVideo.poll: an edit is dropped when the key changes or the session ends (checked every second). */
    public static synchronized void poll() {
        if (edit == null) return;
        long t = System.currentTimeMillis();
        if (t - checkedMs < 1000L) return;
        checkedMs = t;
        try {
            if (!ClusterVideo.session()) { drop("AA session closed"); return; }
            String[] n = now(new int[4]);
            if (!n[0].equals(editKey)) drop("now " + n[0]);
        } catch (Throwable x) {
            Quiet.note("InsetsEditor#4", x);
        }
    }

    /** The edit is gone: the libgal's manual file removed, the table's line goes out again. */
    static synchronized void drop(String why) {
        if (edit != null && why != null) ClusterVideo.log("insets edit " + editKey + " dropped (" + why + ")");
        edit = null;
        editKey = null;
        try { new java.io.File(LIVE_FILE).delete(); } catch (Throwable t) {}
    }

    private static void writeFile(String path, String text) {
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
