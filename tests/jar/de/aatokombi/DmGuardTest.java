package de.aatokombi;
public final class DmGuardTest {
    private static void check(String what, boolean value) { if (!value) throw new AssertionError(what); }
    public static void main(String[] args) {
        check("value", "off-file".equals(DmGuard.value("dm_hook=off-file dm_strikes=2\n", "dm_hook")));
        check("value strikes", "2".equals(DmGuard.value("dm_hook=off-file dm_strikes=2\n", "dm_strikes")));
        check("value absent", DmGuard.value("dm_hook=on", "dm_strikes") == null);
        check("value null", DmGuard.value(null, "dm_hook") == null);
        check("no file", "not loaded".equals(DmGuard.describe(null)));
        check("probe dash", "not loaded".equals(DmGuard.describe("dm_hook=-")));
        check("on", "on".equals(DmGuard.describe("dm_hook=on dm_strikes=0\n")));
        check("on, one unfinished", "on (1 unfinished)".equals(DmGuard.describe("dm_hook=on dm_strikes=1\n")));
        check("off now", "OFF after 2 crashes".equals(DmGuard.describe("dm_hook=off-crashes dm_strikes=2\n")));
        check("off earlier", "OFF after 2 crashes".equals(DmGuard.describe("dm_hook=off-file dm_strikes=2\n")));
        check("off by hand", "OFF: video-off file".equals(DmGuard.describe("dm_hook=off-file dm_strikes=0\n")));
        check("sd", "OFF: aatokombi-video-disable on SD".equals(DmGuard.describe("dm_hook=off-sd dm_strikes=0\n")));
        check("bad strikes", "on".equals(DmGuard.describe("dm_hook=on dm_strikes=x")));
        check("off()", DmGuard.off("dm_hook=off-file dm_strikes=2") && !DmGuard.off("dm_hook=on") && !DmGuard.off(null));
        System.out.println("DmGuardTest PASS");
    }
}
