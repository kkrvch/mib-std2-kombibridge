package de.aatokombi;

/** Host test of MutePause: the Mute key's pause / resume of AA media across focus changes. */
public final class MutePauseTest {
    private static final int GAIN = MutePause.FOCUS_GAIN;
    private static final int LOSS = 3;                 // AUDIOFOCUSSTATE_LOSS
    private static final int GUIDANCE = 7;             // AUDIOFOCUSSTATE_GAIN_TRANSIENT_GUIDANCE_ONLY
    private static final int READY = MutePause.ENTERTAINMENT_READY;

    private static void check(String what, boolean value) { if (!value) throw new AssertionError(what); }

    /** Mute pressed while AA plays: started, focus GAIN. */
    private static MutePause pausedByMute() {
        MutePause m = new MutePause();
        check("mute start sends nothing", !m.onUserMute(true, false, GAIN, LOSS, READY, true));
        check("mute start during GAIN pauses", m.paused());
        return m;
    }

    public static void main(String[] args) {
        // a short pause: the stock condition still holds at demute, the stock sends MEDIA_PLAY itself
        MutePause m = pausedByMute();
        check("no lock to release while last is GAIN", !m.releaseLock(true, GAIN, READY));
        check("stock resumes: no second MEDIA_PLAY", !m.onUserMute(false, true, LOSS, GAIN, READY, true));
        check("demute ends the pause", !m.paused());

        // a guidance prompt during the pause: LOSS -> GUIDANCE -> LOSS
        m = pausedByMute();
        check("prompt starts: lock released", m.releaseLock(true, LOSS, READY));
        check("prompt ends: lock released", m.releaseLock(true, GUIDANCE, READY));
        check("timeout release, state unchanged: lock released", m.releaseLock(true, GUIDANCE, READY));
        check("demute after the prompt sends MEDIA_PLAY", m.onUserMute(false, true, LOSS, GUIDANCE, READY, true));
        check("pause over", !m.paused());
        check("lock left alone after the pause", !m.releaseLock(true, LOSS, READY));

        // Play on the screen during the pause: the phone asks for GAIN and plays on its own
        m = pausedByMute();
        check("GAIN request: lock released", m.releaseLock(true, LOSS, READY));
        check("GAIN request: demute asked again", MutePause.askDemuteAgain(MutePause.REQUEST_GAIN, true));
        check("other requests: no demute", !MutePause.askDemuteAgain(3, true));
        check("mute already gone: no demute", !MutePause.askDemuteAgain(MutePause.REQUEST_GAIN, false));
        check("phone holds GAIN at demute: no MEDIA_PLAY", !m.onUserMute(false, true, GAIN, LOSS, READY, true));

        // mute while AA does not hold GAIN (another source plays): nothing to repair
        m = new MutePause();
        check("mute without GAIN", !m.onUserMute(true, false, LOSS, GAIN, READY, true) && !m.paused());
        check("no lock release without a pause", !m.releaseLock(true, LOSS, READY));
        check("no MEDIA_PLAY without a pause", !m.onUserMute(false, true, LOSS, GUIDANCE, READY, true));

        // a repeated "started" event does not start a second pause nor end the first
        m = pausedByMute();
        check("repeated started", !m.onUserMute(true, true, LOSS, GAIN, READY, true) && m.paused());

        // another entertainment source during the pause ends it
        m = pausedByMute();
        check("source changed: no release", !m.releaseLock(true, LOSS, 2));
        check("source changed: pause over", !m.paused());
        check("source changed: no MEDIA_PLAY", !m.onUserMute(false, true, LOSS, GUIDANCE, 2, true));

        // AA not the entertainment source at demute, or the phone gone
        m = pausedByMute();
        m.releaseLock(true, LOSS, READY);
        check("not READY at demute: no MEDIA_PLAY", !m.onUserMute(false, true, LOSS, GUIDANCE, 4, true));
        m = pausedByMute();
        check("phone gone: no MEDIA_PLAY", !m.onUserMute(false, true, LOSS, GUIDANCE, READY, false));
        check("phone gone: pause over", !m.paused());

        // the mute no longer active (started still true): no lock release
        m = pausedByMute();
        check("mute not active: no release", !m.releaseLock(false, LOSS, READY));

        // stock conditions
        check("stockPauses", MutePause.stockPauses(true, false, GAIN) && !MutePause.stockPauses(true, true, GAIN)
                && !MutePause.stockPauses(true, false, LOSS) && !MutePause.stockPauses(false, false, GAIN));
        check("stockResumes", MutePause.stockResumes(false, true, GAIN, READY) && !MutePause.stockResumes(false, true, LOSS, READY)
                && !MutePause.stockResumes(false, false, GAIN, READY) && !MutePause.stockResumes(false, true, GAIN, 4));

        // events whose stock handler may set the lock
        check("focus events", MutePause.focusEvent(4000021) && MutePause.focusEvent(4000045) && MutePause.focusEvent(100008));
        check("not focus events", !MutePause.focusEvent(MutePause.EV_USERMUTE_IS_ACTIVE) && !MutePause.focusEvent(1076641826));
        System.out.println("MutePauseTest PASS");
    }
}
