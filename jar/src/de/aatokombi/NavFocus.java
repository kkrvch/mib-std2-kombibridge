package de.aatokombi;

import de.adi961.miblogger.MIBLogger;
import de.vw.mib.asl.internal.androidauto.target.AndroidAutoTarget;
import de.vw.mib.asl.internal.androidauto.target.NavigationHandler;
import org.dsi.ifc.androidauto2.Constants;

/**
 * Navigation focus for a phone that is already guiding when Android Auto connects. Such a phone does
 * not ask the unit for the navigation focus, so it sends no manoeuvres: no hints on the cluster until
 * guidance is started again. So WAIT_MS after the phone's video becomes available the unit gives the
 * phone the focus itself, the way the stock answer to the phone's own request does, unless the phone
 * already has it or the unit's own navigation is guiding (giving the focus would stop that). If no
 * manoeuvre comes within GRACE_MS, the phone was not guiding: the focus goes back to the unit.
 * Once per connection (a new attempt only MIN_GAP_MS after the last). The phone still sends its
 * route only once the Android Auto screen has been opened on the unit; until then this changes
 * nothing. Java 1.3 source; never throws.
 */
public final class NavFocus implements Runnable {
    static final boolean ENABLED = true;
    static final long WAIT_MS = 5000L;
    static final long GRACE_MS = 5000L;
    static final long MIN_GAP_MS = 60000L;

    private static long lastStart;
    private static volatile long lastActiveMs;

    private final AndroidAutoTarget target;

    private NavFocus(AndroidAutoTarget target) {
        this.target = target;
    }

    /** The phone's video became available: a new Android Auto connection. */
    public static void connected(AndroidAutoTarget target) {
        if (!ENABLED || target == null) return;
        try {
            synchronized (NavFocus.class) {
                long now = System.currentTimeMillis();
                if (lastStart != 0 && now - lastStart < MIN_GAP_MS) return;
                lastStart = now;
            }
            if (Config.Advanced.LOG_LEVEL <= MIBLogger.DEBUG) {
                MIBLogger.getInstance().debug("nav focus: phone video available, focus check in " + WAIT_MS + " ms");
            }
            Thread t = new Thread(new NavFocus(target), "aatokombi-navfocus");
            t.setDaemon(true);
            t.start();
        } catch (Throwable t) {
            Quiet.note("NavFocus#1", t);
        }
    }

    /** AANavReader: the phone sent an active manoeuvre. */
    public static void guiding() {
        lastActiveMs = System.currentTimeMillis();
    }

    public void run() {
        try {
            Thread.sleep(WAIT_MS);
            if (NavigationHandler.aaRouteGuidanceActive) return;          // the phone asked itself
            if (target.aatokombiUnitGuiding()) {
                log("nav focus: the unit's own navigation is guiding, not given to the phone");
                return;
            }
            long given = System.currentTimeMillis();
            log("nav focus: given to the phone (it did not ask at connection)");
            target.aatokombiNavFocus(Constants.NAVFOCUS_PROJECTED);
            Thread.sleep(GRACE_MS);
            if (lastActiveMs >= given) {
                log("nav focus: the phone is guiding, kept");
                return;
            }
            if (!NavigationHandler.aaRouteGuidanceActive) return;         // changed meanwhile
            log("nav focus: the phone is not guiding, back to the unit");
            target.aatokombiNavFocus(Constants.NAVFOCUS_NATIVE);
        } catch (Throwable t) {
            Quiet.note("NavFocus#2", t);
        }
    }

    private static void log(String s) {
        try {
            MIBLogger.getInstance().info(s);
        } catch (Throwable t) {
            // nothing
        }
    }
}
