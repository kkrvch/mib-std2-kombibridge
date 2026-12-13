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
        check("on, one unfinished", "on, 1 unfinished".equals(DmGuard.describe("dm_hook=on dm_strikes=1\n")));
        check("on, decoder fails", "on, 2 decoder fails".equals(DmGuard.describe("dm_hook=on dm_strikes=0 dm_dec_fails=2\n")));
        check("on, one decoder fail", "on, 1 unfinished, 1 decoder fail".equals(DmGuard.describe("dm_hook=on dm_strikes=1 dm_dec_fails=1\n")));
        check("off decoder", "OFF after 3 decoder failures".equals(DmGuard.describe("dm_hook=off-decoder dm_strikes=0 dm_dec_fails=3\n")));
        check("off() decoder", DmGuard.off("dm_hook=off-decoder dm_strikes=0 dm_dec_fails=3"));
        check("off now", "OFF after 2 crashes".equals(DmGuard.describe("dm_hook=off-crashes dm_strikes=2\n")));
        check("off earlier", "OFF after 2 crashes".equals(DmGuard.describe("dm_hook=off-file dm_strikes=2\n")));
        check("off by hand", "OFF: video-off file".equals(DmGuard.describe("dm_hook=off-file dm_strikes=0\n")));
        check("sd", "OFF: aatokombi-video-disable on SD".equals(DmGuard.describe("dm_hook=off-sd dm_strikes=0\n")));
        check("bad strikes", "on".equals(DmGuard.describe("dm_hook=on dm_strikes=x")));
        check("off()", DmGuard.off("dm_hook=off-file dm_strikes=2") && !DmGuard.off("dm_hook=on") && !DmGuard.off(null));
        System.out.println("DmGuardTest PASS");
    }
}
