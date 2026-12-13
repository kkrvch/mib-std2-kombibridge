/*
 * MST2 port of mib2-android-auto-vc AndroidAutoTarget.
 * Base: MST2 stock (tsd.mibstd2.hmi MIBHMI.jxe), plus mod behavioural delta.
 * Platform-specific constants (OBSERVED_EVENTS, classifier, targetId, attr base)
 * are the MST2 stock values
 */
package de.vw.mib.asl.internal.androidauto.target;

import de.aatokombi.Config;
import de.adi961.miblogger.MIBLogger;
import de.vw.mib.asl.api.androidauto.ASLAndroidAutoFactory;
import de.vw.mib.asl.api.exboxm.ASLExboxmFactory;
import de.vw.mib.asl.api.exboxm.guidance.ExboxGuidanceManager;
import de.vw.mib.asl.api.navigation.ASLNavigationFactory;
import de.vw.mib.asl.api.navigation.ASLNavigationServices;
import de.vw.mib.asl.framework.api.displaymanagement.ASLDisplaymanagementFactory;
import de.vw.mib.asl.framework.api.displaymanagement.displayable.DisplayableService;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.dsiproxy.DSIServiceStateListener;
import de.vw.mib.asl.framework.internal.framework.AbstractASLTarget;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.asl.framework.internal.framework.dsi.util.RuntimeGeneratedConstants;
import de.vw.mib.asl.internal.androidauto.api.impl.ASLAndroidAutoExBoxServiceImpl;
import de.vw.mib.asl.internal.androidauto.api.impl.ExboxGuidanceListenerImpl;
import de.vw.mib.asl.internal.media.clients.player.TrackInfo;
import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.GenericEventException;
import de.vw.mib.genericevents.GenericEvents;
import de.vw.mib.log4mib.LogMessage;
import de.vw.mib.threads.AsyncServiceFactory;
import de.vw.mib.util.Util;
import org.dsi.ifc.androidauto2.CallState;
import org.dsi.ifc.androidauto2.Constants;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.PlaybackInfo;
import org.dsi.ifc.androidauto2.TelephonyState;
import org.dsi.ifc.androidauto2.TrackData;
import org.dsi.ifc.base.DSIListener;
import org.dsi.ifc.global.ResourceLocator;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.ServiceReference;

import java.io.FileInputStream;
import java.io.FileOutputStream;

public class AndroidAutoTarget
        extends AbstractASLTarget
        implements DSIServiceStateListener {
    private TimerHandler timerHandler;
    private ASLHandler aslHandler;
    private ASLEventHandler aslEventHandler;
    private DSIHandler dsihandler;
    private AudioHandler audioHandler;
    private AndroidAutoGlobalProperties properties;
    private StartupHandler startupHandler;
    private NavigationListener navigationListener;
    private RequestHandler requestHandler;
    private SpeechHandler speechHandler;
    private KeyHandler keyHandler;
    private PopupHandler popupHandler;
    private DisplayableListener displayableListener;
    private ASLNavigationServices navServices;
    private ExboxGuidanceListenerImpl exboxGuidanceListenerImpl;
    private DisplayableService dispService;
    private DSIAndroidAuto2 dsiAndroidAuto2;
    private DSIListener dsiAndroidAuto2Listener;
    private boolean targetStarted = false;
    boolean dsiSmartPhoneIntegrationAvailable = false;
    private /*final*/ String _classname;
    private ASLAndroidAutoExBoxServiceImpl apiImpl;
    private NavigationHandler navigationHandler;
    /** AAtoKombi: the Mute key's pause / resume of AA media, repaired (see de.aatokombi.MutePause). */
    private de.aatokombi.MutePause mutePause = new de.aatokombi.MutePause();
    // NOTE: the old jxe->jar conversion (ghcr.io/adi961/jxe2jar) corrupted these large int
    // constants. The fixed converter (tools/jxe2jar) yields exactly these values from the stock
    // AndroidAutoTarget, so they are now confirmed against the unit's own bytecode.
    /*final*/ int[] OBSERVED_EVENTS = new int[]{6100005, 6100006, 6100016, 6100017, 6100025, 4000045, 4000015, 4000024, 4000021, 4000007, 4300038};
    /*final*/ int[] DSI_ANDROIDAUTO2_ATTR = new int[]{1, 6, 2, 3, 4, 5, 7, 8};
    static /* synthetic */ Class class$org$dsi$ifc$androidauto2$DSIAndroidAuto2;
    static /* synthetic */ Class class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener;
    static /* synthetic */ Class class$de$vw$mib$threads$AsyncServiceFactory;
    static /* synthetic */ Class class$de$vw$mib$popup$PopupInformationHandler;

    public AndroidAutoTarget(GenericEvents genericEvents, int n, String string) throws Exception {
        super(genericEvents, n, string);
        this._classname = "AndroidAutoTarget";
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - Initialising Target AndroidAuto (1)!");
        }
        this.initHandler();
    }

    public AndroidAutoTarget(GenericEvents genericEvents, String string) throws Exception {
        super(genericEvents, string);
        this._classname = "AndroidAutoTarget";
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - Initialising Target AndroidAuto (2)!");
        }
        this.initHandler();
    }

    public AndroidAutoTarget(GenericEvents genericEvents, int n) throws Exception {
        super(genericEvents, n);
        this._classname = "AndroidAutoTarget";
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - Initialising Target AndroidAuto (3)!");
        }
        this.initHandler();
    }

    private void initHandler() {
        if (this.isTraceEnabled()) {
            this.trace("AndroidAutoTarget::initHandler()");
        }
        this.properties = new AndroidAutoGlobalProperties();
        this.startupHandler = new StartupHandler(this);
        this.audioHandler = new AudioHandler(this, this.properties, this.startupHandler);
        this.speechHandler = new SpeechHandler(this, ServiceManager.bundleContext, this.properties, this.startupHandler, this.audioHandler);
        this.requestHandler = new RequestHandler(this, this.properties, this.startupHandler, this.audioHandler, this.speechHandler);
        this.dsihandler = new DSIHandler(this, this.audioHandler, this.requestHandler);
        this.aslHandler = new ASLHandler(this, this.properties, this.startupHandler, this.audioHandler, this.speechHandler);
        this.aslEventHandler = new ASLEventHandler(this, this.audioHandler, this.aslHandler);
        this.popupHandler = new PopupHandler(this);
        this.displayableListener = new DisplayableListener(this, this.properties, this.startupHandler);
        this.keyHandler = new KeyHandler(this, this.properties, this.startupHandler, this.speechHandler);
        this.navigationListener = new NavigationListener(this, this.properties, this.startupHandler);
        this.timerHandler = new TimerHandler(this, this.audioHandler, this.requestHandler);
        ExboxGuidanceManager exboxGuidanceManager = ASLExboxmFactory.getExboxmApi().getExboxGuidanceManager();
        this.exboxGuidanceListenerImpl = new ExboxGuidanceListenerImpl(this.navigationListener, exboxGuidanceManager);
        this.navigationHandler = new NavigationHandler();
        // AAtoKombi: feed AA nav from the patched GAL lib via /dev/shmem/aa_nav (replaces the stubbed
        // DSIAndroidAuto2 nav path). A single AANavReader parses the file once and routes the maneuver
        // by runtime cluster type (ClusterCaps): the navsd Navigation menu on a nav-capable cluster,
        // the media now-playing widget on a non-nav one. Gated by Config.Navigation.ENABLED so it drives NO
        // cluster surface when nav is off (not started -> NavState.ACTIVE stays false -> navsd renders
        // stock; the media branch is off too). Defensive: must never break target construction.
        // AAtoKombi: at DEBUG, ask the patched GAL library for its per-trip dump (see TripDump).
        try { de.aatokombi.TripDump.apply(); } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#1", t); }
        try { de.aatokombi.ClusterVideo.applyMode(); } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#2", t); }
        try {
            if (Config.Navigation.ENABLED) de.vw.mib.bap.mqbab2.navsd.functions.AANavReader.ensureStarted(this.navigationHandler);
        } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#3", t); }
        // AAtoKombi: feed the real AA now-playing track via /dev/shmem/aa_media (patched GAL media
        // endpoint), shown in the cluster media widget when no route guidance is active.
        // Gated by Config.Media.ENABLED so now-playing can be turned off independently.
        try { if (Config.Media.ENABLED) new ShmemMediaReader(this).start(); } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#4", t); }
        this.requestHandler.initNavigationListener(this.navigationListener);
        this.aslHandler.initNavigationListener(this.navigationListener);
        this.audioHandler.initTimerHandler(this.timerHandler);
        this.requestHandler.initTimerHandler(this.timerHandler);
        this.aslHandler.initTimerHandler(this.timerHandler);
        this.requestHandler.initExBoxNavServices(this.exboxGuidanceListenerImpl);
        MIBLogger.getInstance().info("AAtoKombi mod available");
    }

    // @Override
    public void gotEvent(EventGeneric eventGeneric) throws Exception {
        if (this.aslEventHandler == null) {
            // An event can be dispatched here from the AbstractTarget super-constructor
            // (register() -> gotEvent()) BEFORE initHandler() runs and BEFORE the framework
            // logger is set. Calling isTraceEnabled()/warn() at that point dereferences a null
            // logger -> NullPointerException, which aborts target construction and breaks the
            // Android Auto connection. The stock target only avoids this by timing luck.
            // Just ignore the event safely until the target is initialized.
            return;
        }
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - got an event! target is set, call event handling");
        }
        int eventId = eventGeneric.getReceiverEventId();
        if (eventId == de.aatokombi.MutePause.EV_USERMUTE_IS_ACTIVE) {
            this.userMuteEvent(eventGeneric);
            return;
        }
        this.aslEventHandler.handleEvent(eventGeneric);
        if (de.aatokombi.MutePause.focusEvent(eventId)) {
            this.afterFocusChange("event " + eventId, -1);
        }
    }

    /**
     * AAtoKombi: ASL_SOUND_USERMUTE_IS_ACTIVE. The stock handler runs unchanged; the AA state it
     * decides on is read before it, and MEDIA_PLAY is sent after it when the stock condition no
     * longer holds after a pause made by the mute (de.aatokombi.MutePause).
     */
    private void userMuteEvent(EventGeneric eventGeneric) throws Exception {
        boolean read = false;
        boolean started = false;
        boolean active = false;
        boolean wasStarted = false;
        int focus = 0;
        int last = 0;
        int ent = 0;
        try {
            started = eventGeneric.getBoolean(0);
            active = eventGeneric.getBoolean(1);
            wasStarted = this.properties.isUserMuteStarted();
            focus = this.properties.getCurrentAudioFocusState();
            last = this.properties.getLastAudioFocusState();
            ent = this.properties.getEntertainmentState();
            read = true;
        } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#mute1", t); }
        this.aslEventHandler.handleEvent(eventGeneric);
        if (!read) {
            return;
        }
        try {
            boolean connected = this.startupHandler.isDeviceConnected() && this.startupHandler.isDSI2Registered();
            boolean wasPaused = this.mutePause.paused();
            boolean play = this.mutePause.onUserMute(started, wasStarted, focus, last, ent, connected);
            if (de.aatokombi.MutePause.logging()) {
                de.aatokombi.MutePause.debug("user mute started=" + started + " active=" + active
                        + " (before: started=" + wasStarted + " focus=" + focus + " last=" + last + " ent=" + ent
                        + " paused=" + wasPaused + ") -> paused=" + this.mutePause.paused()
                        + (play ? ", sending MEDIA_PLAY" : ""));
            }
            if (play) {
                DSIAndroidAuto2 dsi = this.getDSIAndroidAuto2();
                if (dsi != null) {
                    // the stock demute sends exactly this pair
                    dsi.postButtonEvent(de.aatokombi.MutePause.BUTTON_MEDIA_PLAY, 0);
                    dsi.postButtonEvent(de.aatokombi.MutePause.BUTTON_MEDIA_PLAY, 1);
                }
            }
        } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#mute2", t); }
    }

    /**
     * AAtoKombi: after a stock handler that may have set the entertainment volume lock during a
     * pause made by the mute: release it again, and on the phone's GAIN request ask for the stock
     * demute again (de.aatokombi.MutePause). request: the phone's focus request, -1 for an ASL event.
     */
    private void afterFocusChange(String what, int request) {
        try {
            boolean muteActive = this.properties.isUserMuteActive();
            int focus = this.properties.getCurrentAudioFocusState();
            int last = this.properties.getLastAudioFocusState();
            int ent = this.properties.getEntertainmentState();
            boolean wasPaused = this.mutePause.paused();
            boolean release = this.mutePause.releaseLock(muteActive, last, ent);
            boolean demute = release && de.aatokombi.MutePause.askDemuteAgain(request, muteActive);
            if (release) {
                this.audioHandler.releaseEntertainmentVolumeLock();
            }
            if (demute) {
                this.sendSafe(ServiceManager.mGenericEventFactory.newEvent(de.aatokombi.MutePause.EV_RELEASE_USER_MUTE));
            }
            if ((wasPaused || request >= 0) && de.aatokombi.MutePause.logging()) {
                de.aatokombi.MutePause.debug(what + " -> " + this.mutePause.state(focus, last, ent, muteActive)
                        + (release ? ", volume lock released" : "") + (demute ? ", demute asked again" : ""));
            }
        } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#mute3", t); }
    }

    public void initializeDSI() {
        Object object;
        if (this.isTraceEnabled()) {
            object = this.trace();
            ((LogMessage) object).append("AndroidAutoTarget").append(".initializeDSI()").log();
        }
        object = DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
        this.dsiAndroidAuto2 = (DSIAndroidAuto2) ((de.vw.mib.asl.framework.api.dsiproxy.DSIProxy) object).getService(this, class$org$dsi$ifc$androidauto2$DSIAndroidAuto2 == null ? (class$org$dsi$ifc$androidauto2$DSIAndroidAuto2 = AndroidAutoTarget.class$("org.dsi.ifc.androidauto2.DSIAndroidAuto2")) : class$org$dsi$ifc$androidauto2$DSIAndroidAuto2);
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - createDSIListenerMethodAdapter! ");
        }
        this.dsiAndroidAuto2Listener = ((de.vw.mib.asl.framework.api.dsiproxy.DSIProxy) object).getAdapterFactory().createDSIListenerMethodAdapter(this, class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener == null ? (class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener = AndroidAutoTarget.class$("org.dsi.ifc.androidauto2.DSIAndroidAuto2Listener")) : class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener);
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - createDSIListenerMethodAdapter finished!");
        }
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - Listener is set, now add response listener!");
        }
        ((de.vw.mib.asl.framework.api.dsiproxy.DSIProxy) object).addResponseListener(this, class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener == null ? (class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener = AndroidAutoTarget.class$("org.dsi.ifc.androidauto2.DSIAndroidAuto2Listener")) : class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener, this.dsiAndroidAuto2Listener);
        if (this.isTraceEnabled()) {
            this.trace("Target AndroidAuto - service set, now set notification!");
        }
        this.dsiAndroidAuto2.setNotification(this.DSI_ANDROIDAUTO2_ATTR, this.dsiAndroidAuto2Listener);

        this.dsihandler.handleDsiAndroidAuto2NavFocusRequestNotification(Constants.NAVFOCUS_NATIVE, 1);
        this.navigationHandler.navigationFocus(Constants.NAVFOCUS_NATIVE);
    }

    private void deInitializeDSI() {
        if (this.dsiAndroidAuto2Listener != null) {
            DSIProxyFactory.getDSIProxyAPI().getDSIProxy().removeResponseListener(this, class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener == null ? (class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener = AndroidAutoTarget.class$("org.dsi.ifc.androidauto2.DSIAndroidAuto2Listener")) : class$org$dsi$ifc$androidauto2$DSIAndroidAuto2Listener, this.dsiAndroidAuto2Listener);
        }
        this.dsiAndroidAuto2Listener = null;
    }

    public DSIAndroidAuto2 getDSIAndroidAuto2() {
        if (!this.startupHandler.isDSI2Registered()) {
            this.warn().append("AndroidAutoTarget").append(".getDSIAndroidAuto2() Invalid DSI instance").log();
        }
        return this.dsiAndroidAuto2;
    }

    public void startup() throws GenericEventException, InvalidSyntaxException {
        ServiceReference[] serviceReferenceArray;
        if (this.isTraceEnabled()) {
            this.trace().append("AndroidAutoTarget").append(".startup()").log();
        }
        DSIProxyFactory.getDSIProxyAPI().getDSIProxy().addServiceStateListener(class$org$dsi$ifc$androidauto2$DSIAndroidAuto2 == null ? (class$org$dsi$ifc$androidauto2$DSIAndroidAuto2 = AndroidAutoTarget.class$("org.dsi.ifc.androidauto2.DSIAndroidAuto2")) : class$org$dsi$ifc$androidauto2$DSIAndroidAuto2, this);
        this.addObservers(this.OBSERVED_EVENTS);
        this.targetStarted = true;
        serviceReferenceArray = ServiceManager.bundleContext.getServiceReferences((class$de$vw$mib$threads$AsyncServiceFactory == null ? (class$de$vw$mib$threads$AsyncServiceFactory = AndroidAutoTarget.class$("de.vw.mib.threads.AsyncServiceFactory")) : class$de$vw$mib$threads$AsyncServiceFactory).getName(), "(MIBThreadId=3)");
        AsyncServiceFactory asyncServiceFactory = (AsyncServiceFactory) ServiceManager.bundleContext.getService(serviceReferenceArray[0]);
        ServiceManager.bundleContext.registerService((class$de$vw$mib$popup$PopupInformationHandler == null ? (class$de$vw$mib$popup$PopupInformationHandler = AndroidAutoTarget.class$("de.vw.mib.popup.PopupInformationHandler")) : class$de$vw$mib$popup$PopupInformationHandler).getName(), asyncServiceFactory.create(this.popupHandler, new Class[]{class$de$vw$mib$popup$PopupInformationHandler == null ? (class$de$vw$mib$popup$PopupInformationHandler = AndroidAutoTarget.class$("de.vw.mib.popup.PopupInformationHandler")) : class$de$vw$mib$popup$PopupInformationHandler}), null);
        if (this.exboxGuidanceListenerImpl != null) {
            this.exboxGuidanceListenerImpl.startup();
        }
    }

    public void shutdown() {
        if (this.isTraceEnabled()) {
            this.trace().append("AndroidAutoTarget").append(".shutdown()").log();
        }
        if (this.targetStarted) {
            DSIProxyFactory.getDSIProxyAPI().getDSIProxy().removeServiceStateListener(class$org$dsi$ifc$androidauto2$DSIAndroidAuto2 == null ? (class$org$dsi$ifc$androidauto2$DSIAndroidAuto2 = AndroidAutoTarget.class$("org.dsi.ifc.androidauto2.DSIAndroidAuto2")) : class$org$dsi$ifc$androidauto2$DSIAndroidAuto2, this);
            this.removeObservers(this.OBSERVED_EVENTS);
            this.deInitializeDSI();
            this.targetStarted = false;
        }
        if (this.exboxGuidanceListenerImpl != null) {
            this.exboxGuidanceListenerImpl.shutdown();
        }
    }

    // @Override
    public int getClassifier() {
        return 8388678;
    }

    // @Override
    public int getSubClassifier() {
        return 1;
    }

    // @Override
    public int getDefaultTargetId() {
        return 1590002;
    }

    // @Override
    public void registered(String string, int n) {
        String string2 = string.intern();
        if (this.isTraceEnabled()) {
            LogMessage logMessage = this.trace();
            logMessage.append("AndroidAutoTarget").append(".registered(").append(Util.isNullOrEmpty(string2) ? "<null>" : string).append(", ").append(n).append(")").log();
        }
        if (string2.equals(RuntimeGeneratedConstants.SERVICE_TS_NS[2])) {
            this.initializeDSI();
            this.audioHandler.registerTargetToEntertainmentManager();
            this.startupHandler.setDSI2Registered(true);
            this.navServices = ASLNavigationFactory.getNavigationApi().getASLNavigationServices(this.navigationListener);
            this.navigationListener.initNavServices(this.navServices);
            this.apiImpl = (ASLAndroidAutoExBoxServiceImpl) ASLAndroidAutoFactory.getAndroidAutoApi().getExBoxService();
            this.apiImpl.setTarget(this);
        }
        if (this.isTraceEnabled()) {
            this.trace(new StringBuffer().append("==> startuphandler.isDSI2Registered() = ").append(this.startupHandler.isDSI2Registered()).toString());
        }
        this.dispService = ASLDisplaymanagementFactory.getDisplaymanagementApi().getDisplayableService();
        this.trace(new StringBuffer().append("dispService           = ").append(this.dispService).toString());
        this.trace(new StringBuffer().append("displayableListener   = ").append(this.displayableListener).toString());
        if (this.dispService != null) {
            this.trace("TargetAndroidAutoDSI#dispService.addListener( displayableListener );");
            this.dispService.addListener(this.displayableListener);
        }
    }

    // @Override
    public void unregistered(String string, int n) {
        String string2 = string.intern();
        if (this.isTraceEnabled()) {
            LogMessage logMessage = this.trace();
            logMessage.append("AndroidAutoTarget").append(".unregistered(").append(Util.isNullOrEmpty(string2) ? "<null>" : string).append(", ").append(n).append(")").log();
        }
        if (string2.equals(RuntimeGeneratedConstants.SERVICE_TS_NS[2])) {
            this.deInitializeDSI();
            this.startupHandler.setDSI2Registered(false);
        }
        if (this.dispService != null) {
            this.trace("TargetAndroidAutoDSI#dispService.removeListener( displayableListener );");
            this.dispService.removeListener(this.displayableListener);
        }
    }

    public RequestHandler getRequestHandler() {
        return this.requestHandler;
    }

    public void dsiAndroidAuto2VideoFocusRequestNotification(int n, int n2) {
        this.dsihandler.handleDsiAndroidAuto2VideoFocusRequestNotification(n, n2);
    }

    public void dsiAndroidAuto2VideoAvailable(boolean bl, int n) {
        this.dsihandler.handleDsiAndroidAuto2VideoAvailable(bl, n);
        if (bl) de.aatokombi.NavFocus.connected(this);
    }

    /** AAtoKombi (de.aatokombi.NavFocus): the unit's own navigation is guiding. */
    public boolean aatokombiUnitGuiding() {
        return this.navigationListener != null && this.navigationListener.isGuidanceActive();
    }

    /** AAtoKombi (de.aatokombi.NavFocus): the focus change the phone's own request would cause. */
    public void aatokombiNavFocus(int focus) {
        this.dsiAndroidAuto2NavFocusRequestNotification(focus, 1);
    }

    public void dsiAndroidAuto2AudioFocusRequestNotification(int n, int n2) {
        this.dsihandler.handleDsiAndroidAuto2AudioFocusRequestNotification(n, n2);
        // AAtoKombi: n = AUDIOFOCUSREQUEST_*, handled by the stock only with valid flag n2 == 1
        if (n2 == 1) {
            this.afterFocusChange("phone focus request " + n, n);
        }
    }

    public void dsiAndroidAuto2AudioAvailable(int n, boolean bl, int n2) {
        this.dsihandler.handleDsiAndroidAuto2AudioAvailable(n, bl, n2);
    }

    public void dsiAndroidAuto2VoiceSessionNotification(int n, int n2) {
        this.dsihandler.handleDsiAndroidAuto2VoiceSessionNotification(n, n2);
    }

    public void dsiAndroidAuto2MicrophoneRequestNotification(int n, int n2) {
        this.dsihandler.handleDsiAndroidAuto2MicrophoneRequestNotification(n, n2);
    }

    public void dsiAndroidAuto2NavFocusRequestNotification(int focus, int valid) {
        this.dsihandler.handleDsiAndroidAuto2NavFocusRequestNotification(focus, valid);

        if (valid == 1) {
            this.navigationHandler.navigationFocus(focus);
        }
    }

    public void dsiAndroidAuto2UpdateCallState(CallState[] callStateArray, int n) {
    }

    public void dsiAndroidAuto2UpdateTelephonyState(TelephonyState telephonyState, int n) {
    }

    public void dsiAndroidAuto2UpdateNowPlayingData(TrackData trackData, int valid) {
        if (valid != 1) return;

        TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__title = trackData.title;
        TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__album = trackData.album;
        TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__artist = trackData.artist;
        TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__total_time = trackData.duration;
        // The cover belongs to the patched GAL media endpoint (applyCoverArt, called on every
        // metadata event of the phone). With that path on, this callback must not take the cover
        // away again: arriving after applyCoverArt it would leave the track without one.
        if (!Config.Media.ENABLED || !Config.Media.SHOW_COVER_ART) {
            TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__is_cover_available = false;
        }
        TrackInfo.CURRENT_TRACK_INFO.updateList(TrackInfo.mMetaInfos);
    }

    public void dsiAndroidAuto2UpdatePlaybackState(PlaybackInfo playbackInfo, int valid) {
    }

    public void dsiAndroidAuto2UpdatePlayposition(int timePosition, int valid) {
    }

    // The DSI cover-art-URL callback is empty on this platform: AA cover art does not arrive via the
    // DSIAndroidAuto2 attribute here. The real cover bytes come from the patched GAL media endpoint
    // (/dev/shmem/aa_cover -> ShmemMediaReader -> applyCoverArt below), gated by Config.Media.SHOW_COVER_ART.
    public void dsiAndroidAuto2UpdateCoverArtUrl(ResourceLocator resourceLocator, int n) {
    }

    // ===== AID album cover (Config.Media.SHOW_COVER_ART) =====================================
    // The shim writes the raw AlbumArt bytes to /dev/shmem/aa_cover; here we stage them into the HMI
    // image cache and point TrackInfo list-58's __cover at them with __is_cover_available=true. The
    // stock MediaCoverArtAdapter reads list 58 and the stock CoverArt usecase forwards it to the
    // instrument cluster via DSIKombiPictureServer.responseCoverArt -- as long as the cluster reports
    // the MOST cover-art capability (datapool 1077026816); a monochrome cluster never requests it, so
    // this is inert there. coverLen <= 0 => clear the cover. Independent of the now-playing text path.
    private int coverRot = 0;
    private int coverPicId = 0;             // monotonic picture id stamped into the cover ResourceLocator
    private String coverDirCached = null;

    public void applyCoverArt(int coverLen) {
        try {
            if (TrackInfo.mMetaInfos == null || TrackInfo.mMetaInfos.length == 0) {
                return;
            }
            if (coverLen <= 0) {
                TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__is_cover_available = false;
                TrackInfo.CURRENT_TRACK_INFO.updateList(TrackInfo.mMetaInfos);
                return;
            }
            ResourceLocator rl = stageCover();
            if (rl == null) {
                return;
            }
            TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__cover = rl;
            TrackInfo.mMetaInfos[0].avdc_audio_current_track_info__is_cover_available = true;
            TrackInfo.CURRENT_TRACK_INFO.updateList(TrackInfo.mMetaInfos);
            MIBLogger.getInstance().debug("applyCoverArt: cover=" + rl.url + " id=" + rl.id);
        } catch (Throwable t) {
            MIBLogger.getInstance().error("applyCoverArt failed: " + t);
        }
    }

    // Copy /dev/shmem/aa_cover -> <coverDir>/aa_cover_<0|1>.<ext>. The rotating index makes the
    // ResourceLocator URL differ each track so KombiPictureServerUtil.compareResourceLocator sees a
    // change (a fixed name reads as "unchanged" and is never re-pushed); the id also bumps so the
    // centered now-playing view (which dedups by id) refreshes too. Extension sniffed from the magic.
    private ResourceLocator stageCover() {
        FileInputStream fis = null;
        FileOutputStream fos = null;
        try {
            fis = new FileInputStream("/dev/shmem/aa_cover");
            byte[] buf = new byte[8192];
            int first = fis.read(buf);
            if (first <= 0) {
                return null;
            }
            String ext = sniffExt(buf, first);
            coverRot ^= 1;
            String out = coverDir() + "/aa_cover_" + coverRot + ext;
            fos = new FileOutputStream(out);
            fos.write(buf, 0, first);
            int n;
            while ((n = fis.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
            fos.close();
            fos = null;
            if (++coverPicId <= 0) {
                coverPicId = 1;             // stay positive; 0 reads as "no id"
            }
            return new ResourceLocator(coverPicId, out);
        } catch (Throwable t) {
            MIBLogger.getInstance().error("stageCover failed: " + t);
            return null;
        } finally {
            try { if (fis != null) fis.close(); } catch (Throwable t) {}
            try { if (fos != null) fos.close(); } catch (Throwable t) {}
        }
    }

    // Where the covers go (once, cached). A new file every track, so it must be RAM: the unit's
    // root file system is its flash (/ on hd0t177, qnx6; RAM only on
    // /ramdisk and /dev/shmem). The VW HMI image cache /var/app/icab/tmp is used only when it
    // really lies in RAM; else /dev/shmem. COVER_ON_FLASH_FILE brings the old choice back, should
    // the picture server not read covers from /dev/shmem.
    static final String ICAB_TMP = "/var/app/icab/tmp";
    static final String COVER_RAM_DIR = "/dev/shmem";
    static final String COVER_ON_FLASH_FILE = "/tsd/var/aatokombi/cover-on-flash";

    /** The decision itself: the image cache only if it is writable and in RAM (or forced). */
    static String coverDirFor(String icabRealPath, boolean icabWritable, boolean forceIcab) {
        if (!icabWritable) {
            return COVER_RAM_DIR;
        }
        if (forceIcab) {
            return ICAB_TMP;
        }
        String r = (icabRealPath != null) ? icabRealPath : "";
        return (r.startsWith("/ramdisk/") || r.startsWith("/dev/shmem/") || r.equals("/dev/shmem"))
                ? ICAB_TMP : COVER_RAM_DIR;
    }

    private String coverDir() {
        if (coverDirCached != null) {
            return coverDirCached;
        }
        try { new java.io.File(ICAB_TMP).mkdirs(); } catch (Throwable t) { de.aatokombi.Quiet.note("AndroidAutoTarget#5", t); }
        String real = null;
        try { real = new java.io.File(ICAB_TMP).getCanonicalPath(); } catch (Throwable t) { real = null; }
        boolean force = false;
        try { force = new java.io.File(COVER_ON_FLASH_FILE).exists(); } catch (Throwable t) { force = false; }
        coverDirCached = coverDirFor(real, dirWritable(ICAB_TMP), force);
        MIBLogger.getInstance().info("cover art is staged in " + coverDirCached + " (" + ICAB_TMP + " is "
                + (real != null ? real : "?") + (force ? ", cover-on-flash set" : "") + ")");
        return coverDirCached;
    }

    private static boolean dirWritable(String dir) {
        try {
            java.io.File d = new java.io.File(dir);
            if (!d.isDirectory()) {
                return false;
            }
            java.io.File p = new java.io.File(dir + "/.aa_wtest");
            FileOutputStream fo = new FileOutputStream(p);
            fo.write(48);
            fo.close();
            p.delete();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String sniffExt(byte[] b, int len) {
        if (len >= 3 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8 && (b[2] & 0xff) == 0xFF) {
            return ".jpg";
        }
        if (len >= 4 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return ".png";
        }
        return ".png";
    }

    // No-op: AA turn-by-turn arrives via the patched GAL receiver (/dev/shmem/aa_nav -> AANavReader),
    // not the DSI nav path, which delivers no maneuvers on this platform.
    public void dsiAndroidAuto2UpdateNavigationNextTurnEvent(String road, int turnSide, int event, int turnAngle, int turnNumber, int valid) {
    }

    public void dsiAndroidAuto2UpdateNavigationNextTurnDistance(int distanceMeters, int timeSeconds, int valid) {
    }

    public void dsiAndroidAuto2SetExternalDestination(double d, double d2, String string, String string2) {
    }

    public void dsiAndroidAuto2BluetoothPairingRequest(String string, int n) {
    }

    static /* synthetic */ Class class$(String string) {
        try {
            return Class.forName(string);
        }
        catch (ClassNotFoundException classNotFoundException) {
            try {
                throw new NoClassDefFoundError().initCause(classNotFoundException);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
    }
}
