package de.aatokombi;

import de.adi961.miblogger.MIBLogger;

/**
 * The Mute key (volume-roller press) as pause / resume of Android Auto media: repairs the stock
 * pairing in AndroidAutoTarget's AudioHandler without changing what it does.
 *
 * Stock behaviour:
 *   user mute starts (ASL_SOUND_USERMUTE_IS_ACTIVE, started) while AA holds audio focus GAIN
 *     -> the phone is told focus LOSS and pauses;
 *   user mute ends (started = false)
 *     -> MEDIA_PLAY to the phone, but only if lastAudioFocusState is still GAIN and AA is the
 *        entertainment source (entertainment state READY).
 * Two faults appear once AA's focus changes while the mute is on (a guidance prompt of the phone's
 * navigation app, the Assistant, a notification, the audio manager's release timeout):
 *   1. AudioHandler.handleNewAudioFocusState sets a volume lock on AA's entertainment connection
 *      whenever the user mute is active and lastAudioFocusState is not GAIN. The sound HSM drops
 *      every demute while the entertainment connection is volume-locked, so the next Mute press
 *      leaves the mute on (the HMI shows volume 0) - also the demute the stock asks for itself when
 *      the phone takes focus GAIN again (Play on the screen).
 *   2. The same change overwrites lastAudioFocusState, so no MEDIA_PLAY goes out at demute.
 * The repair, only while a pause made by the mute is on and AA is still the entertainment source:
 *   - after a stock handler that may have set that volume lock, it is released again; if the phone
 *     asked for focus GAIN, the demute the stock asked for (and the sound HSM dropped) is asked again;
 *   - at demute MEDIA_PLAY is sent when the stock condition does not hold any more, unless the phone
 *     has taken focus GAIN on its own (it plays already).
 * This class holds the decisions; the calls into the stock handlers are in the AndroidAutoTarget
 * shadow. Java 1.3 source; never throws.
 */
public final class MutePause {
    /** DSI AUDIOFOCUSSTATE_GAIN. */
    public static final int FOCUS_GAIN = 1;
    /** DSI AUDIOFOCUSREQUEST_GAIN (the phone asks for the main audio). */
    public static final int REQUEST_GAIN = 1;
    /** AndroidAutoConstants.ENTERTAINMENT_CONNECTION_STATE_READY: AA is the entertainment source. */
    public static final int ENTERTAINMENT_READY = 5;
    /** DSI BUTTON_MEDIA_PLAY (what the stock sends at demute). */
    public static final int BUTTON_MEDIA_PLAY = 126;

    /** ASLSoundServiceIds.ASL_SOUND_USERMUTE_IS_ACTIVE: P0 started, P1 active. */
    public static final int EV_USERMUTE_IS_ACTIVE = 4000007;
    /** ASLSoundServiceIds.ASL_SOUND_RELEASE_USER_MUTE (AudioHandler.releaseUserMute sends it). */
    public static final int EV_RELEASE_USER_MUTE = 4000047;

    /** Events whose stock handler may call AudioHandler.handleNewAudioFocusState (and so lock). */
    private static final int[] FOCUS_EVENTS = {
        4000015,    // ASL_SOUND_AUDIO_CONNECTION_RELEASED
        4000021,    // ASL_SOUND_AUDIOMNGMNT_STATUS
        4000024,    // ASL_SOUND_AUDIO_CONNECTION_STARTED
        4000045,    // ASL_ANDROIDAUTO_AUDIBLE
        100008,     // EV_ANDROIDAUTO_AUDIOMANAGER_TIMEOUT_DELAY_TIMER_EXPIRED (-> focus release)
        1400005,    // entertainment manager: deactivate
        1400006,    // entertainment manager: cancel
        1400013,    // entertainment manager: loss
    };

    /** A pause made by the user mute is on (set at mute start during GAIN, cleared at demute). */
    private boolean paused;

    public MutePause() {}

    /** True while a pause made by the user mute is on. */
    public synchronized boolean paused() {
        return paused;
    }

    /** The stock condition for telling the phone LOSS at mute start. */
    static boolean stockPauses(boolean started, boolean wasStarted, int focus) {
        return started && !wasStarted && focus == FOCUS_GAIN;
    }

    /** The stock condition for MEDIA_PLAY at demute. */
    static boolean stockResumes(boolean started, boolean wasStarted, int lastFocus, int entertainment) {
        return !started && wasStarted && lastFocus == FOCUS_GAIN && entertainment == ENTERTAINMENT_READY;
    }

    /**
     * ASL_SOUND_USERMUTE_IS_ACTIVE, with the AA state read BEFORE the stock handler runs.
     * Returns true when MEDIA_PLAY must be sent (after the stock handler); a demute clears the pause.
     */
    public synchronized boolean onUserMute(boolean started, boolean wasStarted, int focus, int lastFocus,
                                           int entertainment, boolean connected) {
        if (stockPauses(started, wasStarted, focus)) {
            paused = true;
            return false;
        }
        if (started) {
            return false;
        }
        boolean play = paused && wasStarted
                && !stockResumes(started, wasStarted, lastFocus, entertainment)
                && entertainment == ENTERTAINMENT_READY
                && focus != FOCUS_GAIN
                && connected;
        paused = false;
        return play;
    }

    /** Whether the stock handler of this ASL event may have set the volume lock. */
    public static boolean focusEvent(int eventId) {
        for (int i = 0; i < FOCUS_EVENTS.length; i++) {
            if (FOCUS_EVENTS[i] == eventId) {
                return true;
            }
        }
        return false;
    }

    /**
     * After a stock handler that may call handleNewAudioFocusState, with the AA state read AFTER
     * it: true when the volume lock may have been set (the stock condition: user mute active and
     * lastAudioFocusState not GAIN) during a pause made by the mute and must be released.
     * AA no longer the entertainment source ends the pause: the stock would not resume either.
     */
    public synchronized boolean releaseLock(boolean muteActive, int lastFocus, int entertainment) {
        if (!paused) {
            return false;
        }
        if (entertainment != ENTERTAINMENT_READY) {
            paused = false;
            return false;
        }
        return muteActive && lastFocus != FOCUS_GAIN;
    }

    /**
     * After the volume lock was released following the phone's focus request: true when the
     * demute the stock asked for on GAIN (and the sound HSM dropped because of the lock) must be
     * asked again.
     */
    public static boolean askDemuteAgain(int request, boolean muteActive) {
        return request == REQUEST_GAIN && muteActive;
    }

    /** Whether the DEBUG lines are logged; callers build their text only then. */
    public static boolean logging() {
        return Config.Advanced.LOG_LEVEL <= MIBLogger.DEBUG;
    }

    /** DEBUG log line. */
    public static void debug(String s) {
        try {
            if (logging()) {
                MIBLogger.getInstance().debug("mute pause: " + s);
            }
        } catch (Throwable t) {
            // logging must not break the audio handling
        }
    }

    /** "focus=1 last=3 ent=5 mute=true paused=true" for the log. */
    public String state(int focus, int lastFocus, int entertainment, boolean muteActive) {
        return "focus=" + focus + " last=" + lastFocus + " ent=" + entertainment + " mute=" + muteActive
                + " paused=" + paused();
    }
}
