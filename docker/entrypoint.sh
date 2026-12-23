#!/bin/sh
# Runs inside the toolchain container (see Dockerfile). The repo is bind-mounted at /work and the
# inputs are already in place (jar/lib/MIBHMI.jar, and shim/lib/libext.google.gal.receiver.so
# unless JAR_ONLY=1) - build.sh puts them there. Builds into jar/build/, shim/build/, native/build/,
# then runs the host tests: a failed test fails the build, so nothing is collected.
#   JAR_ONLY=1    only the jar (no libgal given to build.sh)
#   SKIP_TESTS=1  no tests (for a quick experiment; the result is untested)
#   CLUSTER_SINK  1/0 overrides Config.ClusterMap.ENABLED (AA map libgal + libkb_dm.so)
#   DM_DUMP       folder (inside /work) with the unit's libOpenMAXAL.so.1 and DisplayManager binary:
#                 libkb_dm.so is then built for that firmware (build.sh stages it as native/dm-dump)
set -e
cd /work
. /work/tools/config-get.sh
cluster_sink_choice
export CLUSTER_SINK
# compiled into the libgal: the AA map's insets follow Config.ClusterMap.HIDE_PLATE_ON_AA_MAP, the
# head unit identity Config.Advanced.DESKTOP_HEAD_UNIT, the densities Config.ClusterMap.DPI and
# Config.Advanced.HEAD_UNIT_DPI
CLUSTER_DEFINES="${CLUSTER_DEFINES:-} $(cluster_plate_defines) $(cluster_dhu_defines) $(cluster_dpi_defines)"
export CLUSTER_DEFINES
echo "==> AA map on the AID: CLUSTER_SINK=$CLUSTER_SINK (from $CLUSTER_SINK_FROM)"

echo "==> toolchain"
echo "    $(javac -version 2>&1 | head -1) / $(clang --version | head -1) / $(ld.lld --version | head -1) / $(python3 --version 2>&1)"

echo "==> building AAtoKombi.jar (HMI mod)"
( cd /work/jar && sh ./build.sh )
echo "      -> jar/build/AAtoKombi.jar"

SHIM_BUILT=0
if [ "${JAR_ONLY:-0}" = "1" ]; then
  echo "==> jar-only build: no libgal, no libkb_dm.so"
elif [ -f /work/shim/lib/libext.google.gal.receiver.so ]; then
  echo "==> building patched libext.google.gal.receiver.so (shim)"
  ( cd /work/shim && sh ./build.sh )   # default LIBGAL = shim/lib/libext.google.gal.receiver.so
  echo "      -> shim/build/libext.google.gal.receiver.so"
  SHIM_BUILT=1
else
  echo "==> no shim/lib/libext.google.gal.receiver.so — skipping shim (jar-only build)"
fi
if [ "${CLUSTER_SINK:-0}" = "1" ] && [ "${JAR_ONLY:-0}" != "1" ]; then
  echo "==> building native/build/libkb_dm.so (DisplayManager hook, AA cluster map)"
  ( cd /work/native && sh ./build.sh )
fi

if [ "${SKIP_TESTS:-0}" = "1" ]; then
  echo "==> SKIP_TESTS=1: the host tests were NOT run"
else
  FAILED=""
  run_test() {   # name, script
    echo "==> test: $1"
    if sh "$2"; then :; else FAILED="$FAILED $1"; fi
  }
  run_test "build switches (tests/config)"  /work/tests/config/run.sh
  run_test "protocol decoders, app insets (tests/shim)" /work/tests/shim/run.sh
  run_test "cluster video ring (tests/ring)" /work/tests/ring/run.sh
  run_test "nav app classifier (tests/navapp)" /work/tests/navapp/run.sh
  run_test "SPS size reader (tests/sps)"      /work/tests/sps/run.sh
  run_test "display density (tests/sdr)"     /work/tests/sdr/run.sh
  run_test "jar (tests/jar)"                 /work/tests/jar/run.sh
  run_test "shadow check (tests/shadows)"    /work/tests/shadows/run.sh
  run_test "hook uninstall (tests/uninstall)" /work/tests/uninstall/run.sh
  if [ "$SHIM_BUILT" = "1" ]; then
    run_test "libgal layouts (tests/inject)" /work/tests/inject/run.sh
  fi
  if [ -n "$FAILED" ]; then
    echo "==> TESTS FAILED:$FAILED"
    echo "    Nothing is collected. (SKIP_TESTS=1 builds anyway - untested.)"
    exit 1
  fi
  echo "==> all tests passed"
fi
echo "==> done."
