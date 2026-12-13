package de.aatokombi;

import de.adi961.miblogger.MIBLogger;

/**
 * Host test of the small decisions in de.aatokombi that need no head unit: the cluster video state
 * line (ClusterVideo.parseState), the steering-wheel key handling (WheelKeys) and the IPC end line
 * (IpcFile). In this package to reach the package-private members. Run by tests/jar/run.sh; never part of the shipped jar.
 */
public final class ModStateTest {
    private static int failed;

    private static void eq(String what, String got, String want) {
        if (got == null ? want != null : !got.equals(want)) {
            failed++;
            System.out.println("  FAIL " + what + ": got " + got + ", want " + want);
        }
    }

    private static void ok(String what, boolean cond) {
        if (!cond) {
            failed++;
            System.out.println("  FAIL " + what);
        }
    }

    private static String join(String[] s) {
        return s == null ? null : s[0] + "|" + s[1] + "|" + s[2];
    }

    private static void stateLine() {
        eq("video on, session open", join(ClusterVideo.parseState("1 1 57 1\n")), "1|57|1");
        eq("stream started, DisplayManager not yet", join(ClusterVideo.parseState("1 0 58 1\n")), "0|58|1");
        eq("session open, no video", join(ClusterVideo.parseState("0 0 59 1\n")), "0|59|1");
        eq("session closed", join(ClusterVideo.parseState("0 0 60 0\n")), "0|60|0");
        eq("older libgal without the session field: follows video", join(ClusterVideo.parseState("1 1 61\n")), "1|61|1");
        eq("older libgal, no video", join(ClusterVideo.parseState("0 0 62\n")), "0|62|0");
        // What a read gives while the libgal rewrites the file: nothing, or a cut line. Not a state.
        eq("no file", join(ClusterVideo.parseState(null)), null);
        eq("empty file", join(ClusterVideo.parseState("")), null);
        eq("only whitespace", join(ClusterVideo.parseState("\n")), null);
        eq("cut after the flags", join(ClusterVideo.parseState("1 1")), null);
        eq("cut before the tick", join(ClusterVideo.parseState("1 1 ")), null);
        eq("garbage", join(ClusterVideo.parseState("xxxxxxx")), null);
    }

    private static void viewKey() {
        ok("patch installed and on -> the View code", WheelKeys.viewCodeFor(true, false) == 59);
        ok("patch installed but switched off -> stock key", WheelKeys.viewCodeFor(true, true) == -1);
        ok("no patch -> stock key", WheelKeys.viewCodeFor(false, false) == -1);
        ok("no patch, off file left over -> stock key", WheelKeys.viewCodeFor(false, true) == -1);

        // state 1 = pressed (a release would write /dev/shmem/aa_view_key)
        WheelKeys.viewCode = -1;
        ok("no patch: code 59 on the wheel goes to the stock handling", !WheelKeys.key(WheelKeys.KEYBOARD_MFW, 59, 1, 0, 0));
        WheelKeys.viewCode = 59;
        ok("patch: code 59 on the wheel is ours", WheelKeys.key(WheelKeys.KEYBOARD_MFW, 59, 1, 0, 0));
        ok("patch: also on the 3GP wheel keyboard", WheelKeys.key(WheelKeys.KEYBOARD_MFW_3GP, 59, 1, 0, 0));
        ok("patch: code 59 on another keyboard is not", !WheelKeys.key(2, 59, 1, 0, 0));
        ok("patch: another code on the wheel is not", !WheelKeys.key(WheelKeys.KEYBOARD_MFW, 58, 1, 0, 0));
        WheelKeys.viewCode = -1;
    }

    /** The menu of keys that can step the mode: codes, and OK (no key, seen indirectly). */
    private static void modeKeyChoices() {
        ok("NONE has no code", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.NONE) == -1);
        ok("volume roller", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.VOLUME_ROLLER) == 44);
        ok("back", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.BACK) == 41);
        ok("voice", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.VOICE) == 50);
        ok("next", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.NEXT) == 46);
        ok("previous", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.PREVIOUS) == 47);
        ok("up", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.UP) == 38);
        ok("down", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.DOWN) == 39);
        ok("menu right", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.MENU_RIGHT) == 36);
        ok("menu left", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.MENU_LEFT) == 37);
        ok("OK has no key code", WheelKeys.modeKeyCode(Config.ClusterMap.ModeKey.OK) == -1);
        ok("an unknown choice has none", WheelKeys.modeKeyCode(99) == -1);
        int[] all = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        boolean unique = true;
        for (int i = 0; i < all.length; i++) {
            for (int j = i + 1; j < all.length; j++) {
                if (WheelKeys.modeKeyCode(all[i]) == WheelKeys.modeKeyCode(all[j])) unique = false;
            }
        }
        ok("every choice has its own code", unique);
        // the indirect OK: without ModeKey.OK chosen it only logs
        WheelKeys.takeCycleRequest();
        boolean okChosen = Config.ClusterMap.MODE_KEY == Config.ClusterMap.ModeKey.OK && Config.ClusterMap.MODE_CYCLE;
        ok("OK seen with the AA map: handled only when OK is the mode key", WheelKeys.okSeen("test", true, false) == okChosen);
        ok("OK seen with the AA map: a cycle only when OK is the mode key", WheelKeys.takeCycleRequest() == okChosen);
        ok("OK seen with the unit's map: always passed on", !WheelKeys.okSeen("test", false, true));
        ok("... a cycle only when OK is the mode key", WheelKeys.takeCycleRequest() == okChosen);
        ok("OK seen without a map: never handled", !WheelKeys.okSeen("test", false, false));
        ok("... and no cycle", !WheelKeys.takeCycleRequest());
    }

    /** Insets templates: names, the table install rule, the build's table. */
    private static void insetsTemplates() {
        ok("template words", ClusterInsets.parse("hide") == 0 && ClusterInsets.parse("narrow") == 1
                && ClusterInsets.parse("medium\n") == 2 && ClusterInsets.parse(" wide ") == 3);
        ok("unknown template word", ClusterInsets.parse("huge") == -1 && ClusterInsets.parse(null) == -1);
        ok("names", "hide".equals(ClusterInsets.name(0)) && "wide".equals(ClusterInsets.name(3)));
        ok("scales", ClusterInsets.scale(ClusterInsets.HIDE) == 0 && ClusterInsets.scale(ClusterInsets.NARROW) == 500
                && ClusterInsets.scale(ClusterInsets.MEDIUM) == 1000 && ClusterInsets.scale(ClusterInsets.WIDE) == 2000);
        String b = AppInsetsDefault.TEXT;
        ok("the build's table starts with the header", b.startsWith(ClusterInsets.HEADER));
        ok("the build's table has a default line per template", b.indexOf("default hide") >= 0 && b.indexOf("default narrow") >= 0
                && b.indexOf("default medium") >= 0 && b.indexOf("default wide") >= 0);
        String b8 = AppInsetsDefault.TEXT_800;
        ok("the 12.3-inch table starts with the header", b8.startsWith(ClusterInsets.HEADER));
        ok("the 12.3-inch table has a default line per template", b8.indexOf("default hide") >= 0
                && b8.indexOf("default narrow") >= 0 && b8.indexOf("default medium") >= 0 && b8.indexOf("default wide") >= 0);
        ok("the two tables differ", !b8.equals(b));
        tableLines("app-insets.txt", b, InsetsEditor.W, InsetsEditor.H);
        tableLines("app-insets-800.txt", b8, InsetsEditor.W800, InsetsEditor.H800);
        ok("no table on the unit: install", ClusterInsets.replaceTable(null, b));
        ok("the same default: nothing to write", !ClusterInsets.replaceTable(b, b));
        ok("an older default: replaced", ClusterInsets.replaceTable(ClusterInsets.HEADER + " old\nx 1 2 3 4\n", b));
        ok("a table without the header: kept", !ClusterInsets.replaceTable("google 1 2 3 4\n", b));
        int t = ClusterInsets.current();
        ok("the first template is the configured one", t == Config.ClusterMap.INSETS_TEMPLATE);
        ClusterInsets.set(ClusterInsets.NARROW);
        ClusterInsets.step(-1);
        ok("narrower than narrow: hide", ClusterInsets.current() == ClusterInsets.HIDE);
        ClusterInsets.step(-1);
        ok("narrower than hide: stays", ClusterInsets.current() == ClusterInsets.HIDE);
        ClusterInsets.step(1);
        ClusterInsets.step(1);
        ok("two wider: medium", ClusterInsets.current() == ClusterInsets.MEDIUM);
        ClusterInsets.step(1);
        ClusterInsets.step(1);
        ok("wider than wide: stays", ClusterInsets.current() == ClusterInsets.WIDE);
        ClusterInsets.next();
        ok("next after wide: hide", ClusterInsets.current() == ClusterInsets.HIDE);
        ok("save: a new template is written", ClusterInsets.needsSave(ClusterInsets.WIDE, ClusterInsets.NARROW));
        ok("save: nothing saved yet", ClusterInsets.needsSave(ClusterInsets.NARROW, -1));
        ok("save: the same as saved: no write", !ClusterInsets.needsSave(ClusterInsets.MEDIUM, ClusterInsets.MEDIUM));
        ok("save: no template: no write", !ClusterInsets.needsSave(-1, ClusterInsets.MEDIUM));
        insetsEditor();
    }

    /**
     * Every line of a build's insets table as the libgal reads it: an app the detection reports (or
     * default), then [hide|narrow|medium|wide] [guide], four numbers, and top + bottom, left + right
     * inside the frame w x h (the libgal drops such a line on the unit without a word).
     */
    private static void tableLines(String file, String table, int w, int h) {
        int p = 0, n = 0, bad = 0;
        while (p < table.length()) {
            int e = table.indexOf('\n', p);
            if (e < 0) e = table.length();
            String line = table.substring(p, e).trim();
            p = e + 1;
            n++;
            if (line.length() == 0 || line.charAt(0) == '#') continue;
            String why = tableLineError(line, w, h);
            if (why != null) {
                bad++;
                ok(file + " line " + n + " \"" + line + "\": " + why, false);
            }
        }
        if (bad == 0) ok(file + ": every line valid", true);
    }

    private static String tableLineError(String line, int w, int h) {
        String[] l = InsetsEditor.parseLine(line);
        if (l == null) return "not <app> [template] [guide] and four numbers";
        java.util.StringTokenizer st = new java.util.StringTokenizer(l[0], " ");
        String app = st.nextToken();
        boolean known = "default".equals(app);
        for (int i = 0; i < InsetsEditor.APPS.length; i++) known |= InsetsEditor.APPS[i].equals(app);
        if (!known) return "unknown app \"" + app + "\" (default, google, waze, yandex, 2gis)";
        String x = st.hasMoreTokens() ? st.nextToken() : null;
        if (x != null && ClusterInsets.parse(x) >= 0) x = st.hasMoreTokens() ? st.nextToken() : null;
        if (x != null && "guide".equals(x)) x = st.hasMoreTokens() ? st.nextToken() : null;
        if (x != null) return "unexpected word \"" + x + "\" (template, then guide)";
        int t = Integer.parseInt(l[1]), b = Integer.parseInt(l[2]), le = Integer.parseInt(l[3]), r = Integer.parseInt(l[4]);
        if (t + b >= h) return "top + bottom = " + (t + b) + ", must be below " + h;
        if (le + r >= w) return "left + right = " + (le + r) + ", must be below " + w;
        return null;
    }

    private static String ins(int[] v) {
        return v == null ? null : v[0] + " " + v[1] + " " + v[2] + " " + v[3];
    }

    /** The menu's insets editor: the line it edits, the lookup as the libgal's, the saved block. */
    private static void insetsEditor() {
        eq("a known app", InsetsEditor.app("yandex\n"), "yandex");
        eq("none yet: default", InsetsEditor.app("none\n"), "default");
        eq("unknown: default", InsetsEditor.app("unknown"), "default");
        eq("no file: default", InsetsEditor.app(null), "default");
        eq("key with guide", InsetsEditor.key("waze", "wide", true), "waze wide guide");
        eq("key without", InsetsEditor.key("waze", "wide", false), "waze wide");
        eq("line words", InsetsEditor.parseLine("  yandex\tmedium  guide 140, 150 400 400 ")[0], "yandex medium guide");
        ok("comment / short / bad lines", InsetsEditor.parseLine("# x 1 2 3 4") == null
                && InsetsEditor.parseLine("yandex 1 2 3") == null && InsetsEditor.parseLine("yandex 1 2 3 x4") == null);

        // a table of its own: the build's table (app-insets.txt) is the owner's to edit
        String b = ClusterInsets.HEADER + " (test table)\n# a comment\n"
                + "default hide 0 719 639 640\n"
                + "default wide 160 260 70 70\n"
                + "waze medium 140 260 370 370\n"
                + "yandex medium 140 260 400 400\n"
                + "yandex medium guide 140 150 400 400\n"
                + "2gis medium 170 260 355 355\n"
                + "2gis medium guide 170 300 355 355\n";
        String[] f = new String[1];
        eq("its own guide line", ins(InsetsEditor.lookup(b, "yandex", "medium", true, f)), "140 150 400 400");
        eq("... from", f[0], "yandex medium guide");
        eq("no guide line: the template's", ins(InsetsEditor.lookup(b, "waze", "medium", true, f)), "140 260 370 370");
        eq("... from", f[0], "waze medium");
        eq("an app without a hide line: default's", ins(InsetsEditor.lookup(b, "2gis", "hide", false, f)), "0 719 639 640");
        eq("... from", f[0], "default hide");
        eq("default", ins(InsetsEditor.lookup(b, "default", "wide", true, f)), "160 260 70 70");
        eq("2gis (a digit first)", ins(InsetsEditor.lookup(b, "2gis", "medium", true, f)), "170 300 355 355");
        ok("no table", InsetsEditor.lookup(null, "waze", "wide", false, f) == null);
        eq("a line for all templates, the last of equals",
                ins(InsetsEditor.lookup("waze 1 2 3 4\nwaze 5 6 7 8\nwaze guide 9 9 9 9\n", "waze", "wide", false, f)), "5 6 7 8");

        int[] v = {141, 151, 401, 402};
        String t1 = InsetsEditor.withSaved(b, "waze medium guide", v);
        ok("saved: the default part stays", t1.startsWith(b));
        eq("saved: the new line wins", ins(InsetsEditor.lookup(t1, "waze", "medium", true, f)), "141 151 401 402");
        eq("... as its own line", f[0], "waze medium guide");
        eq("saved: without guidance the old line", ins(InsetsEditor.lookup(t1, "waze", "medium", false, null)), "140 260 370 370");
        String t2 = InsetsEditor.withSaved(t1, "yandex medium guide", new int[]{1, 2, 3, 4});
        String t3 = InsetsEditor.withSaved(t2, "waze medium guide", new int[]{5, 6, 7, 8});
        eq("saved over a default line of the same key", ins(InsetsEditor.lookup(t2, "yandex", "medium", true, null)), "1 2 3 4");
        eq("saved again: replaced", ins(InsetsEditor.lookup(t3, "waze", "medium", true, null)), "5 6 7 8");
        ok("one mark, one line per key", t3.indexOf(InsetsEditor.SAVED_MARK) == t3.lastIndexOf(InsetsEditor.SAVED_MARK)
                && t3.indexOf("waze medium guide 141") < 0 && t3.indexOf("yandex medium guide 1 2 3 4") > 0);
        eq("the default part", InsetsEditor.defaultPart(t3), b);
        ok("the block", InsetsEditor.savedBlock(t3).startsWith(InsetsEditor.SAVED_MARK) && InsetsEditor.savedBlock(b).length() == 0);
        ok("a saved line in a table without a newline at the end",
                InsetsEditor.withSaved("google 1 2 3 4", "google wide", v).startsWith("google 1 2 3 4\n" + InsetsEditor.SAVED_MARK));

        String older = ClusterInsets.HEADER + " old\nx 1 2 3 4\n" + InsetsEditor.savedBlock(t3);
        ok("the same default with saved lines: nothing to write", !ClusterInsets.replaceTable(t3, b));
        ok("an older default with saved lines: replaced", ClusterInsets.replaceTable(older, b));
        eq("... the saved lines kept", ClusterInsets.newTable(older, b), t3);
        eq("no saved lines: the build's", ClusterInsets.newTable(ClusterInsets.HEADER + " old\n", b), b);
        eq("no table: the build's", ClusterInsets.newTable(null, b), b);

        eq("inside the frame", ins(InsetsEditor.fit(new int[]{100, 200, 300, 400}, 0, 600, 1280, 720)), "519 200 300 400");
        eq("not below 0", ins(InsetsEditor.fit(new int[]{100, 200, 300, 400}, 2, -5, 1280, 720)), "100 200 0 400");
        eq("right", ins(InsetsEditor.fit(new int[]{100, 200, 300, 400}, 3, 1279, 1280, 720)), "100 200 300 979");
        eq("800x480 frame", ins(InsetsEditor.fit(new int[]{50, 35, 300, 300}, 3, 1279, 800, 480)), "50 35 300 499");
        ok("the slider keys are ours", Settings.owns(9013) && Settings.owns(9016) && Settings.owns(9075) && Settings.owns(9109)
                && !Settings.owns(9017));
    }

    /** The GEM menu's settings: the file format, the keys, the probe lines. */
    private static void gemSettings() {
        ok("the mode key is a GEM key", Settings.owns(9002) && Settings.owns(9012) && Settings.owns(9101));
        ok("a stock HMI key is not ours", !Settings.owns(401) && !Settings.owns(10));
        ok("defaults: the mode key reads as Config's", Settings.readInt(9002) == Config.ClusterMap.MODE_KEY);
        int[] v = new int[30];
        int n = Settings.parseInto("# c\nClusterMap.MODE_KEY=10\nbad line\nManeuverStages.NEAR_METERS = 300\nX.Y=1\nClusterMap.DPI=x\n", v);
        ok("two lines parsed", n == 2);
        int[] d = new int[30];
        String f = Settings.format(d, d);
        ok("nothing changed: only the header", f.indexOf('=') < 0);
        ok("probe value", "140".equals(Settings.probeValue("a=1 live_t=140 live_b=265", "live_t")));
        ok("probe value at the start", "1".equals(Settings.probeValue("a=1 live_t=140", "a")));
        ok("probe value absent", "-".equals(Settings.probeValue("a=1", "b")) && "-".equals(Settings.probeValue(null, "b")));
        ok("a status line never throws", Settings.readString(9104) != null && Settings.readString(9999) != null);
        // every key of the GEM screens is one of ours
        String esd = Settings.read("gem/aatokombi.esd");
        ok("the GEM screens are there", esd != null && esd.indexOf("screen AAtoKombi Main") >= 0);
        boolean all = esd != null;
        int keys = 0, p = 0;
        while (esd != null && (p = esd.indexOf("hmi 0x01be00df ", p)) >= 0) {
            p += 15;
            int e = p;
            while (e < esd.length() && esd.charAt(e) >= '0' && esd.charAt(e) <= '9') e++;
            int k = Integer.parseInt(esd.substring(p, e));
            keys++;
            if (!Settings.owns(k)) { all = false; System.out.println("    not a Settings key: " + k); }
        }
        ok("every GEM key (" + keys + ") is a Settings key", all && keys > 20);
        // a button's value is an int ("value int hmi ns key 1"); without "int" GEM writes a string
        boolean buttons = esd != null;
        int count = 0;
        p = 0;
        while (esd != null && (p = esd.indexOf("\nbutton\n", p)) >= 0) {
            p += 8;
            int s = esd.indexOf("value", p), e = esd.indexOf('\n', s);
            String[] t = esd.substring(s, e).trim().split("\\s+");
            count++;
            if (t.length != 6 || !"int".equals(t[1]) || !"hmi".equals(t[2])) { buttons = false; System.out.println("    button: " + esd.substring(s, e)); }
        }
        ok("buttons (" + count + ") write an int value", buttons && count == 6);
        Settings.writeString(9001, "x");   // not a number: logged, nothing written
    }

    private static void modeKey() {
        modeKeyChoices();
        int key = WheelKeys.modeKeyCode(Config.ClusterMap.MODE_KEY);
        if (key < 0 || !Config.ClusterMap.MODE_CYCLE) {
            ok("no mode key configured: nothing requested", !WheelKeys.takeCycleRequest());
            return;
        }
        WheelKeys.takeCycleRequest();
        ok("the mode key never hides the key from the stock handling", !WheelKeys.key(WheelKeys.KEYBOARD_MFW, key, 1, 0, 0));
        ok("pressed: nothing yet", !WheelKeys.takeCycleRequest());
        WheelKeys.key(WheelKeys.KEYBOARD_MFW, key, 3, 0, 0);
        ok("held ~0.8 s: nothing yet", !WheelKeys.takeCycleRequest());
        WheelKeys.key(WheelKeys.KEYBOARD_MFW, key, 4, 0, 0);
        ok("held ~2 s: next mode requested", WheelKeys.takeCycleRequest());
        ok("the request is taken once", !WheelKeys.takeCycleRequest());
        WheelKeys.key(WheelKeys.KEYBOARD_MFW, key, 5, 0, 0);
        ok("still held: not requested again", !WheelKeys.takeCycleRequest());
        WheelKeys.key(WheelKeys.KEYBOARD_MFW, key, 0, 0, 0);
        WheelKeys.key(WheelKeys.KEYBOARD_MFW, key, 1, 0, 0);
        WheelKeys.key(WheelKeys.KEYBOARD_MFW, key, 4, 0, 0);
        ok("released and held again: requested again", WheelKeys.takeCycleRequest());
        WheelKeys.key(2, key, 4, 0, 0);
        ok("the same code on another keyboard: nothing", !WheelKeys.takeCycleRequest());
    }

    private static void quiet() {
        String where = "ModStateTest#1";
        ok("a place never noted counts 0", Quiet.count(where, false) == 0);
        for (int i = 1; i <= 7; i++) Quiet.note(where, new RuntimeException("x" + i));
        ok("every swallowed exception is counted", Quiet.count(where, false) == 7);
        ok("another place has its own count", Quiet.count("ModStateTest#2", false) == 0);
        ok("the first ones are logged", Quiet.logged(1) && Quiet.logged(Quiet.FIRST));
        ok("then it goes quiet", !Quiet.logged(Quiet.FIRST + 1) && !Quiet.logged(Quiet.EVERY - 1));
        ok("and reports again every EVERY-th", Quiet.logged(Quiet.EVERY) && Quiet.logged(2 * Quiet.EVERY));
        try {
            Quiet.note(null, null);
            Quiet.note("ModStateTest#3", null);
            ok("note itself never throws", true);
        } catch (Throwable t) {
            ok("note itself never throws", false);
        }
    }

    private static int body(String text) {
        byte[] b = text.getBytes();
        return IpcFile.body(b, b.length);
    }

    // The IPC end line: a file counts only when it ends with "end\n" on a line of its own.
    private static void ipcEnd() {
        ok("complete nav file", body("1 1 4 1 0 0 300 20 1 1 5 Main St\n4 1000 60\nend\n") == 43);
        ok("complete media file", body("3 Song\tArtist\nend\n") == 14);
        ok("end line alone", body("end\n") == 0);
        ok("torn: no end line", body("1 1 4 1 0 0 300 20 1 1 5 Main") == -1);
        ok("torn: end line cut", body("3 Song\nen") == -1);
        ok("torn: no final newline", body("3 Song\nend") == -1);
        ok("road merely ends in end", body("1 2 3 Weekend\n") == -1);
        ok("empty", body("") == -1);
        ok("CR LF end line rejected", body("3 Song\r\nend\r\n") == -1);
        ok("null buffer", IpcFile.body(null, 4) == -1);
        ok("n beyond the buffer", IpcFile.body(new byte[2], 4) == -1);
        byte[] big = "xx\nend\nyy".getBytes();
        ok("length counts, not the buffer end", IpcFile.body(big, 7) == 3);
    }

    private static String pad(String s) {
        StringBuffer b = new StringBuffer(s);
        while (b.length() < 24) b.append(' ');
        return b.toString();
    }

    public static void main(String[] args) {
        MIBLogger.getInstance().setLogLevel(MIBLogger.SILENT);   // the key handling logs every key
        String[] names = { "cluster state line", "wheel view key", "wheel mode key", "swallowed exceptions",
                           "ipc end line", "insets templates", "GEM settings" };
        for (int i = 0; i < names.length; i++) {
            int before = failed;
            switch (i) {
                case 0: stateLine(); break;
                case 1: viewKey(); break;
                case 2: modeKey(); break;
                case 3: quiet(); break;
                case 4: ipcEnd(); break;
                case 5: insetsTemplates(); break;
                default: gemSettings(); break;
            }
            System.out.println(pad(names[i]) + (failed == before ? "ok" : "FAILED"));
        }
        System.out.println(failed == 0 ? "all tests passed" : "TESTS FAILED");
        if (failed != 0) {
            System.exit(1);
        }
    }
}
