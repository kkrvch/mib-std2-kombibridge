package de.aatokombi;

import de.adi961.miblogger.MIBLogger;

/**
 * User-facing compile-time switches of the AAtoKombi HMI mod, grouped by what they control:
 *
 *   Config.Navigation     turn-by-turn on the instrument cluster
 *   Config.ManeuverStages how the manoeuvre arrow develops as the turn gets closer
 *   Config.Media          now-playing track and cover art
 *   Config.ClusterMap     Android Auto's map on the AID and the driver's cluster modes
 *   Config.Advanced       compatibility and logging
 *
 * Flip a value here and rebuild; no other file needs touching. Technical constants (key codes,
 * timeouts, protocol values) are NOT here: they live in the class that uses them.
 *
 * The values declared "public static" (without final) are also in the AAtoKombi screens of the
 * Green Engineering Menu: changed there, they apply at once (or where noted, after a restart of
 * the unit) and are kept in /tsd/var/aatokombi/settings, which then wins over the values here
 * (Settings). "Reset settings" in the menu goes back to these. ClusterMap.DPI,
 * Advanced.DESKTOP_HEAD_UNIT and Advanced.HEAD_UNIT_DPI are in the menu too; the libgal reads them
 * from the same file at every connection of the phone.
 *
 * (Plain boolean/int values — the mod compiles at -source/-target 1.3. build.sh prints the values
 * of the last build as "Group.NAME value", so keep the declarations on one line:
 * public static [final] TYPE NAME = value;)
 *
 * Dependencies between switches ("needs X" = has no effect, or does something unmanaged, without X):
 *   Navigation.*, ManeuverStages.*   need Navigation.ENABLED
 *   Media.SHOW_PROGRESS, SHOW_COVER_ART   need Media.ENABLED
 *   ClusterMap.*                     need ClusterMap.ENABLED (the build then makes the libgal
 *                                    with the AA map and libkb_dm.so) and Navigation.ENABLED
 *                                    (false = no AA map at all)
 *   Navigation.ENABLED and Media.ENABLED both false -> AAtoKombi feeds nothing to the cluster
 *   (stock label, stock navsd).
 */
public final class Config {
    private Config() {}

    // ===== turn-by-turn on the cluster ======================================================
    public static final class Navigation {
        private Navigation() {}

        /**
         * Draw AA turn-by-turn navigation on the cluster: the navsd Navigation menu on a
         * nav-capable cluster (AID), the media now-playing widget on a non-nav one. false -> the
         * manoeuvre is never fed to the cluster (navsd stays stock, the media widget shows only the
         * track / stock label).
         *
         * Also the master switch of the AA map on the AID (see ClusterMap): with false the phone's
         * cluster map is not shown at all - ClusterVideo creates the flag file
         * /dev/shmem/aa_cluster_video_off at HMI start and the CLUSTER_SINK libgal never gives the
         * phone video focus on the cluster channel (needs a libgal built with this flag; an older
         * one still streams the map unmanaged). The unit's own map is never hidden and the cluster
         * modes stay stock.
         */
        public static boolean ENABLED = true;

        /**
         * Draw a second, smaller "then" arrow next to the main manoeuvre on the navsd Navigation
         * menu (ManeuverDescriptor.maneuver_2), the way the stock navigation shows a manoeuvre that
         * follows closely on the current one:
         *   current manoeuvre near (see ManeuverStages.NEAR_*) -> the manoeuvre AFTER it (AA steps[1]);
         *   current manoeuvre still far (FOLLOW_STREET)        -> the current manoeuvre, as a preview.
         * Nothing is drawn when that second arrow would just be another "follow the street". Needs
         * the shim's IPC line 5 (protocol 1.7). Meant for the AID; a cluster that does not draw
         * maneuver_2 simply ignores it, as it does for the stock navigation.
         */
        public static boolean SHOW_NEXT_MANEUVER = true;

        /**
         * When the near manoeuvre is a left/right TURN and the phone's NEXT step (AA steps[1], IPC
         * line 5) is a turn the other way, draw the stock DOUBLE_TURN glyph instead of the plain
         * turn arrow. On the AID direction 64 = "left, then right",
         * 192 = "right, then left"; there is no same-side variant. AA gives no distance between the
         * two steps, so any second step counts. No navigator sent a second step so far, so this is
         * dormant until one does.
         */
        public static boolean SHOW_DOUBLE_TURN = true;

        /**
         * Draw a multi-spoke junction schematic (several side-street glyphs positioned around the
         * manoeuvre arrow, instead of at most one) on the navsd Navigation menu, for roundabouts
         * (from the AA exit number/bearing) and for ordinary turns where Android Auto has sent lane
         * data (from the distinct lane directions, attached to whichever of FOLLOW_STREET / TURN /
         * TURN_ON_MAINROAD the manoeuvre already uses). Reverse-engineered from the stock
         * Guidance/GuidanceModel widget in MIBHMI.jar - see JunctionSchematic and
         * docs/NAVIGATION_VIA_NAVSD.md.
         *
         * Only nav-capable clusters (ClusterCaps.isNavCapable()) get the schematic; the runtime
         * gate is in AANavReader.publishNavsd().
         */
        public static boolean SHOW_JUNCTION_SCHEMATIC = true;

        static { Settings.apply("Navigation"); }   // this group's GEM menu values (Settings) over its defaults
    }

    // ===== how the manoeuvre arrow develops as the turn gets closer ========================
    /**
     * The arrow goes through up to three stages: FOLLOW_STREET (the plain "follow the street"
     * arrow while the manoeuvre is far), PREPARE (the stock "prepare" glyph) and the manoeuvre
     * itself, which is always the last one. Needs Navigation.ENABLED.
     */
    public static final class ManeuverStages {
        private ManeuverStages() {}

        /**
         * Which stages come before the manoeuvre itself:
         *   FOLLOW_STREET true,  PREPARE true  -> FOLLOW_STREET -> PREPARE -> manoeuvre
         *   FOLLOW_STREET true,  PREPARE false -> FOLLOW_STREET -> manoeuvre (switch at NEAR_*)
         *   FOLLOW_STREET false, PREPARE true  -> PREPARE -> manoeuvre (PREPARE from any distance
         *                                         until near; manoeuvres with no prepare glyph show
         *                                         the manoeuvre at once)
         *   FOLLOW_STREET false, PREPARE false -> the manoeuvre at once, whatever the distance
         */
        public static boolean FOLLOW_STREET = true;
        public static boolean PREPARE = true;

        /**
         * How close the manoeuvre must be before the cluster draws it; further than BOTH gates it
         * draws FOLLOW_STREET (see AANavReader.maneuverImminent). Two gates because 400 m is half a
         * minute in town but twelve seconds on a motorway. Integer.MAX_VALUE = always show.
         */
        public static int NEAR_METERS = 500;
        public static int NEAR_SECONDS = 40;

        /**
         * The middle stage between FOLLOW_STREET and the manoeuvre itself: inside EITHER gate (but
         * not yet near, see above) the cluster draws the stock "prepare" glyph - PREPARE_TURN,
         * PREPARE_ROUNDABOUT, PREPARE_SQUARE or PREPARE_UTURN, turned the way of the manoeuvre
         * (AANavReader.prepareElementFor). Manoeuvres without a prepare glyph (exits, forks, merges,
         * the destination) stay FOLLOW_STREET in this stage. 0 and 0 = no prepare stage.
         */
        public static int PREPARE_METERS = 1000;
        public static int PREPARE_SECONDS = 80;

        static { Settings.apply("ManeuverStages"); }   // this group's GEM menu values (Settings) over its defaults
    }

    // ===== now-playing =====================================================================
    public static final class Media {
        private Media() {}

        /**
         * Show the now-playing track (song / artist / album) when no route guidance is active,
         * or when music is selected with the wheel. false -> stock "Android Auto" label instead.
         */
        public static boolean ENABLED = true;

        /**
         * Add a 4th line with an ASCII playback progress bar + elapsed/total time (e.g.
         * "1:23 ----|----- 3:45") to the now-playing track widget. The cluster has NO graphical
         * media progress bar reachable from the head unit (the audiosd PlayPosition function, fid
         * 52, is auto-generated dead code - not served, no cluster sink), so this is rendered as
         * text in the CurrentStationInfo Q4 slot.
         *
         * Position (PlaybackSeconds) comes from the patched GAL MediaPlaybackStatusEndpoint status
         * callback; duration from its metadata callback (see shim/DESIGN_MEDIA.md).
         *
         * Layout cost: showing Q4 needs the 4-line media layout (pi_Type=0). When this flag is OFF
         * the track widget keeps the stock 3-line layout (pi_Type=72, big title). Needs ENABLED.
         */
        public static boolean SHOW_PROGRESS = false;

        /**
         * Push the Android Auto album cover to the instrument cluster. AID / colour Virtual Cockpit
         * ONLY.
         *
         * The shim writes the raw AlbumArt bytes (MediaPlaybackMetadata field 4) to
         * /dev/shmem/aa_cover; AndroidAutoTarget.applyCoverArt(int) stages them into the HMI image
         * cache and points TrackInfo list-58's __cover / __is_cover_available at them. The STOCK
         * CoverArt usecase (MediaCoverArtAdapter reads list 58) then forwards the cover to the
         * cluster via DSIKombiPictureServer.responseCoverArt - but only if the cluster advertises
         * the MOST cover-art capability (datapool 1077026816). A monochrome cluster never requests
         * it, so this is inert (and harmless) there. Independent of the now-playing text path
         * (CurrentStationInfo). Needs ENABLED.
         */
        public static boolean SHOW_COVER_ART = true;

        static { Settings.apply("Media"); }   // this group's GEM menu values (Settings) over its defaults
    }

    // ===== Android Auto's map on the AID ====================================================
    /**
     * Needs the CLUSTER_SINK libgal and native/libkb_dm.so on the unit (without them the phone
     * sends no cluster video, MODE_CYCLE is inert and START_ON_MAP picks the unit's own map), a
     * nav-capable cluster (AID) and Navigation.ENABLED. While the phone's video is on the AID the
     * unit's own cluster map is hidden by the mod (KombiMap) - not a setting any more: the built-in
     * navigation stops drawing it and DisplayManager stops encoding it, and both come back when the
     * phone's video has been gone for a few seconds.
     */
    public static final class ClusterMap {
        private ClusterMap() {}

        /**
         * BUILD switch, read by build.sh (not by the jar): true builds the libgal that offers the
         * phone a cluster display (the "CLUSTER_SINK" libgal) plus native/libkb_dm.so and its
         * install scripts; false builds the plain libgal (turn-by-turn and media only) and every
         * other ClusterMap switch is inert. Install the jar and the libgal of the same build. An
         * explicit CLUSTER_SINK=0/1 in the environment still overrides this.
         */
        public static final boolean ENABLED = true;

        /**
         * Which cluster view an AA route guidance session STARTS in (BAP ActiveRgType, set once when
         * guidance begins):
         *   true  -> the map view (rgtype 3). With the phone's video on the AID this is ANDROID
         *            AUTO'S map; without it (no CLUSTER_SINK libgal, no phone video yet, see
         *            AA_MAP_ONLY_DURING_GUIDANCE) it is the car's OWN navigation map (current
         *            position, stock rendering) - it does NOT draw the AA route.
         *   false -> the turn arrows this mod builds from BAP (ManeuverDescriptor / TurnToInfo / ...),
         *            the original AAtoKombi behaviour; the map is then only a button press away.
         * This only picks the starting state. Afterwards the driver switches with the unit's
         * Navigation "Map" button (the one that moves map output between the unit and the cluster),
         * which keeps working as it always does, and with MODE_CYCLE also with the steering wheel.
         */
        public static boolean START_ON_MAP = true;

        /**
         * Android Auto's map on the AID only while AA route guidance runs. true: without guidance
         * the phone gets no video focus on the cluster channel and sends no cluster video, so the
         * AID shows the unit's own map; when guidance starts the phone is given focus and the AA map
         * appears (it starts with a key frame), and 10 s after guidance ends the stock map is back.
         * false: the AA map whenever Android Auto is connected. Read by the libgal through the flag
         * file ClusterVideo.GUIDANCE_ONLY_FLAG, about once a second.
         */
        public static boolean AA_MAP_ONLY_DURING_GUIDANCE = false;

        /**
         * While Android Auto's map is on the AID, the cluster's plate above the map stays empty: no
         * street (BAP TurnToInfo), no ETA line (DistanceToDestination / TimeToDestination) and no
         * lane row (LaneGuidance: one function for the map and the turn widget, so the turn widget
         * has no lanes then either; the media widget's text lane row stays).
         * Trade-off: the turn widget shows the street only under the FOLLOW_STREET arrow (it then
         * reads CurrentPositionInfo, which carries the street); at a manoeuvre it reads TurnToInfo,
         * the same as the plate, so it has no street there. In the arrows mode and with the unit's own
         * map the plate and the ETA are stock.
         * false: the plate always shows.
         */
        public static boolean HIDE_PLATE_ON_AA_MAP = true;

        /**
         * The display density (dpi) the phone is told for the cluster: it sizes the AA map's cards,
         * text and icons by it. More = bigger. Default value is 125.
         */
        public static final int DPI = 125;

        /**
         * EXPERIMENTAL. The driver's three cluster modes while Android Auto is connected with the
         * CLUSTER_SINK libgal: the unit's map/arrows button (menu "Navigation") walks
         *   AA map -> arrows -> the unit's own map -> arrows -> AA map
         * (the button has two states; every switch to the map takes the map mode not used last
         * time), and holding the key chosen by MODE_KEY on the steering wheel (for about 2 s) steps
         * AA map -> arrows -> stock map directly. Careful: some AID views give a held wheel key a
         * meaning of their own, and the mode switch happens there too.
         * false: stock ActiveRgType behaviour - the button toggles arrows / map, and the map is the
         * AA map whenever the phone's video is on.
         */
        public static boolean MODE_CYCLE = true;

        /** The steering-wheel keys that can step the cluster mode when held (with MODE_CYCLE). */
        public static final class ModeKey {
            private ModeKey() {}

            /** No key: the mode is switched only with the unit's map/arrows button. */
            public static final int NONE = 0;
            /** The volume roller pressed (Mute in the stock HMI; key code 44, WheelKeys.KEY_VOLUME_ROLLER). */
            public static final int VOLUME_ROLLER = 1;
            /** BACK, the widget-switch key (WheelKeys.KEY_BACK); a short press keeps its stock job. */
            public static final int BACK = 2;
            /** Voice, key code 50. Held, it also starts the voice assistant. */
            public static final int VOICE = 3;
            /** Next track, key code 46. Held, it also does its stock long-press job. */
            public static final int NEXT = 4;
            /** Previous track, key code 47. Held, it also does its stock long-press job. */
            public static final int PREVIOUS = 5;
            /** Up, key code 38. */
            public static final int UP = 6;
            /** Down, key code 39. */
            public static final int DOWN = 7;
            /** Menu right, key code 36. */
            public static final int MENU_RIGHT = 8;
            /** Menu left, key code 37. */
            public static final int MENU_LEFT = 9;
            /**
             * EXPERIMENTAL. OK: the press of the right roller, or the separate OK key. Its key event does
             * not reach the head unit, so it is caught indirectly. On the AA map or the unit's own map,
             * first open the zoom question (turn the roller, or press up or down), then one press of OK
             * steps the mode (no holding). On the unit's map it also turns its auto zoom on.
             */
            public static final int OK = 10;
        }

        /** Which of the ModeKey keys, held, steps the cluster mode (ModeKey.OK: pressed, see there). */
        public static int MODE_KEY = ModeKey.VOLUME_ROLLER;

        /**
         * The insets of Android Auto's map, per navigation app, come from the table app-insets.txt next
         * to this file (edit it before the build; it is installed on the unit). Each app has four
         * templates there, hide / narrow / medium / wide (hide: insets that leave the app no room for
         * its cards), chosen on the AA map with INSETS_KEY, and lines only for the time of route
         * guidance. On the AA map the cluster's map scale shows the template: hide 0 m, narrow 50 m,
         * medium 100 m, wide 200 m. The menu's Insets screen changes the line for the app, template and
         * guidance of the moment on the fly and saves it on the unit, kept over later builds' tables.
         */
        public static final class InsetsKey {
            private InsetsKey() {}

            /** No key: the template stays INSETS_TEMPLATE (or the one chosen last). */
            public static final int NONE = 0;
            /**
             * Zoom on the AA map (the roller turned, or up / down on a wheel without a roller): zooming
             * out is the next wider template, zooming in the next narrower one (hide is the narrowest).
             * The phone does not zoom.
             */
            public static final int ZOOM = 1;
            /**
             * OK in the zoom question on the AA map (see ModeKey.OK): hide -> narrow -> medium -> wide -> hide.
             * If MODE_KEY is ModeKey.OK too, OK only switches the cluster map, not the template.
             */
            public static final int OK = 2;
        }

        /** Which key changes the insets template (InsetsKey). */
        public static int INSETS_KEY = InsetsKey.ZOOM;

        /** The template at the first start; after that the one chosen last is kept on the unit. */
        public static final int INSETS_TEMPLATE = ClusterInsets.NARROW;

        static { Settings.apply("ClusterMap"); }   // this group's GEM menu values (Settings) over its defaults
    }

    // ===== compatibility and logging ========================================================
    public static final class Advanced {
        private Advanced() {}

        /**
         * Suppress the stock "Navigation on the mobile device is active" cluster placeholder.
         *
         * The placeholder is cluster navsd InfoStates (BAP fid 38) state 6, which fires when
         * AndroidAutoASLDataAdapter.isAndroidAutoRouteGuidanceActive() (= ASLDatapool.getBoolean
         * (2910005)) is true - set true on every AA nav-focus grant regardless of an active route.
         * When this flag is on, AAtoKombi's AndroidAutoASLDataAdapter shadow forces that reader to
         * false (the single point InfoStates consults for the AA branch), so the cluster nav surface
         * stays free for AAtoKombi's own turn-by-turn injection. Set false for pure-stock behaviour.
         * Replaces the separate NavActiveIgnore.jar (navignore). Verified sole+complete driver of
         * the AA placeholder by firmware bytecode audit (CarPlay/CarLife share the same InfoStates
         * state but never fire for an AA phone).
         */
        public static boolean SUPPRESS_NAV_ACTIVE_PLACEHOLDER = true;

        /**
         * Present the head unit to the phone as Google's Desktop Head Unit (make / model "Google" /
         * "Desktop Head Unit", the values the MIB2 Toolbox "Android Auto custom apps patch" uses on
         * MIB2 High): with it Android Auto lets third-party (sideloaded) apps run. Compiled into
         * the libgal, and only into the one with the AA map on the AID (ClusterMap.ENABLED), which
         * is the one that rewrites the ServiceDiscoveryResponse. The phone will probably see a new
         * car. Not verified that the newest Android Auto versions still honour it.
         */
        public static final boolean DESKTOP_HEAD_UNIT = false;

        /**
         * The display density (dpi) the phone is told for the head unit's screen: Android Auto sizes
         * its UI there by it. More = bigger. 0 = the unit's own value. Compiled into the libgal, and
         * only into the one with the AA map on the AID (ClusterMap.ENABLED), like DESKTOP_HEAD_UNIT;
         * the unit's own value is in /dev/shmem/aa_cluster_probe (main_dpi_stock).
         * Recommended value: 132.
         */
        public static final int HEAD_UNIT_DPI = 0;

        /**
         * Log verbosity, compiled into the jar: MIBLogger.TRACE | DEBUG | INFO | ERROR | SILENT.
         * This is the sole source of the level.
         *
         * DEBUG (or TRACE) also switches on the shim's trip dump (see de.aatokombi.TripDump): every
         * message the phone sends on the navigation and media channels, raw, plus every line handed
         * to the jar, appended to /dev/shmem/aa_dump_nav.log and /dev/shmem/aa_dump_media.log (RAM
         * only, never the SD card; gone after a reboot). Each file stops at 8 MB. The jar's own
         * log is then also mirrored to /dev/shmem/aatokombi.log (the newest 1..2 MB are kept, see
         * MIBLogger). All of this is RAM of the head unit: a build for everyday use is INFO.
         */
        public static int LOG_LEVEL = MIBLogger.INFO;

        static { Settings.apply("Advanced"); }   // this group's GEM menu values (Settings) over its defaults
    }
}
