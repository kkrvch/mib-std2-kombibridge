package de.aatokombi;

/**
 * The GEM menu's "Copy logs to SD card": the mod's RAM logs and state files into
 * aatokombi-logs/ on the first SD card (or USB stick) that is mounted. Java 1.3 source; never throws.
 */
final class LogCopy {
    private LogCopy() {}

    private static final String[] MEDIA = {"/media/mp000", "/media/mp001", "/media/mp002", "/media/mp003"};
    private static final String[] FILES = {
        "/dev/shmem/aatokombi.log", "/dev/shmem/aatokombi.log.1", "/dev/shmem/aatokombi-dm.log",
        "/dev/shmem/aa_cluster_probe", "/dev/shmem/aa_nav_app", "/dev/shmem/aa_insets_template",
        "/tsd/var/aatokombi/settings", "/tsd/var/aatokombi/app-insets",
        "/dev/shmem/aatokombi-dm.log.1", "/tsd/var/aatokombi/cluster-res", "/tsd/var/aatokombi/app-insets-800",
        "/tsd/var/aatokombi/insets-800", "/tsd/var/aatokombi/insets-1280"};

    /** Returns the line the status screen shows. */
    static String copy() {
        String dir = null;
        for (int i = 0; i < MEDIA.length && dir == null; i++) {
            java.io.File m = new java.io.File(MEDIA[i]);
            if (m.isDirectory() && m.canWrite()) dir = MEDIA[i];
        }
        if (dir == null) return "No SD card or USB stick found";
        java.io.File out = new java.io.File(dir, "aatokombi-logs");
        out.mkdirs();
        int n = 0;
        for (int i = 0; i < FILES.length; i++) {
            java.io.File f = new java.io.File(FILES[i]);
            if (f.exists() && copyFile(f, new java.io.File(out, f.getName()))) n++;
        }
        String r = n + " files copied to " + out.getPath();
        ClusterVideo.log("GEM: " + r);
        return r;
    }

    private static boolean copyFile(java.io.File from, java.io.File to) {
        java.io.FileInputStream in = null;
        java.io.FileOutputStream o = null;
        try {
            in = new java.io.FileInputStream(from);
            o = new java.io.FileOutputStream(to);
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable t) {}
            try { if (o != null) o.close(); } catch (Throwable t) {}
        }
    }
}
