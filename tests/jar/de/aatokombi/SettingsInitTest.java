package de.aatokombi;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.CyclicBarrier;

/**
 * Settings and the Config groups: (1) threads that initialise different Config groups at the same
 * moment never wait for each other (each group applies only its own values, see Settings.apply);
 * (2) FILE's text is read by entry, clamped, and what it leaves out stays ABSENT; (3) the menu sees
 * Config's values when FILE sets nothing.
 *
 * A class is initialised once per class loader, so every race round loads the mod's classes in a
 * fresh loader. The old Settings.load() deadlocked in nearly every round of this race.
 */
public final class SettingsInitTest {
    private static void check(String what, boolean value) { if (!value) throw new AssertionError(what); }

    private static final String[] GROUPS = {"Navigation", "Media", "ClusterMap", "ManeuverStages", "Advanced"};
    private static final int ROUNDS = 50;
    private static final long DEADLINE_MS = 5000;

    public static void main(String[] args) throws Exception {
        race();
        fileText();
        menuDefaults();
        System.out.println("SettingsInitTest PASS");
    }

    private static void race() throws Exception {
        String classes = System.getProperty("kb.classes", "jar/build/classes");
        String hmi = System.getProperty("kb.hmi", "jar/lib/MIBHMI.jar");
        URL[] path = {new File(classes).toURI().toURL(), new File(hmi).toURI().toURL()};
        for (int r = 0; r < ROUNDS; r++) {
            final ClassLoader loader = new URLClassLoader(path, null);
            final CyclicBarrier start = new CyclicBarrier(GROUPS.length);
            final Throwable[] failure = new Throwable[1];
            Thread[] t = new Thread[GROUPS.length];
            for (int i = 0; i < GROUPS.length; i++) {
                final String group = GROUPS[(i + r) % GROUPS.length];   // vary who comes first
                t[i] = new Thread(new Runnable() {
                    public void run() {
                        try {
                            start.await();
                            Class.forName("de.aatokombi.Config$" + group, true, loader);
                        } catch (Throwable e) {
                            synchronized (failure) { failure[0] = e; }
                        }
                    }
                }, "init-" + group);
                t[i].setDaemon(true);   // a deadlocked round must not keep the JVM alive
                t[i].start();
            }
            long until = System.currentTimeMillis() + DEADLINE_MS;
            for (int i = 0; i < t.length; i++) {
                t[i].join(Math.max(1, until - System.currentTimeMillis()));
                if (t[i].isAlive()) {
                    System.out.println("round " + r + ": " + t[i].getName() + " still waiting after "
                            + DEADLINE_MS + " ms - Config groups wait for each other");
                    System.exit(1);
                }
            }
            check("round " + r + ": a group failed to initialise: " + failure[0], failure[0] == null);
        }
        System.out.println("  " + ROUNDS + " rounds of " + GROUPS.length + " groups at once: no thread waited");
    }

    private static void fileText() {
        int[] v = Settings.fileValues("# c\nNavigation.ENABLED=0\nManeuverStages.NEAR_METERS=99999\n"
                + "Media.SHOW_PROGRESS = 7\nX.Y=1\nClusterMap.DPI=x\n");
        check("a boolean is read", v[index(9031)] == 0);
        check("an int is clamped to its maximum", v[index(9023)] == 3000);
        check("a boolean other than 0 is 1", v[index(9042)] == 1);
        check("a bad value stays absent", v[index(9051)] == Settings.ABSENT);
        check("an entry not in the text stays absent", v[index(9041)] == Settings.ABSENT);
        int[] none = Settings.fileValues(null);
        boolean allAbsent = true;
        for (int i = 0; i < none.length; i++) allAbsent &= none[i] == Settings.ABSENT;
        check("no file: every entry absent", allAbsent);
    }

    private static void menuDefaults() {
        // no FILE on the host: the menu reads Config's own values, for every group
        check("Navigation.ENABLED", Settings.readInt(9031) == (Config.Navigation.ENABLED ? 1 : 0));
        check("ManeuverStages.NEAR_METERS", Settings.readInt(9023) == Config.ManeuverStages.NEAR_METERS);
        check("Media.SHOW_COVER_ART", Settings.readInt(9043) == (Config.Media.SHOW_COVER_ART ? 1 : 0));
        check("ClusterMap.MODE_KEY", Settings.readInt(9002) == Config.ClusterMap.MODE_KEY);
        check("Advanced.LOG_LEVEL", Settings.readInt(9062) == Config.Advanced.LOG_LEVEL);
    }

    private static int index(int key) { return Settings.index(key); }
}
