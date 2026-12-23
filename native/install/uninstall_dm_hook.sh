#!/bin/sh
# Take libkb_dm.so out of DisplayManager's LD_PRELOAD and remove it (run on the unit over telnet).
# Removes only our entry from cpu.conf; the stock copy saved by the installer stays in
# /tsd/var/aatokombi/cpu.conf.stock. Reboot afterwards.
#
# A missing library named in LD_PRELOAD prevents DisplayManager from starting.
# Keep it on any error, even if the move succeeded but the readback failed.
#
# KB_ROOT is for the host test only (tests/uninstall): a fake root in front of every path.
ROOT="${KB_ROOT:-}"
CPU=$ROOT/tsd/etc/system/cpu.conf
LIB=$ROOT/tsd/lib/aatokombi/libkb_dm.so
STOCK=/tsd/var/aatokombi/cpu.conf.stock

show() { sed -n '/^service iMX6.DispMg/,/^service /p' "$CPU" | grep LD_PRELOAD; }

# The system partition goes back to read-only exactly once, on every way out.
RW=1
ro() { if [ -n "$RW" ]; then RW=; sync; . $ROOT/tsd/etc/persistence/esd/scripts/util_mount_ro.sh; fi; }
trap ro 0
. $ROOT/tsd/etc/persistence/esd/scripts/util_mount.sh

keep() {   # reason
  rm -f "$CPU.new"
  echo "$1"
  echo "libkb_dm.so NOT removed. Restore by hand if needed: cp $STOCK $CPU"
  [ -s "$CPU" ] && show
  exit 1
}

# Only grep status 1 confirms absence. A read error must stop the uninstall.
names_hook() {
  grep_rc=0
  grep -q 'libkb_dm\.so' "$1" || grep_rc=$?
  case "$grep_rc" in
    0|1) return "$grep_rc" ;;
    *) keep "cannot check $1 for libkb_dm.so" ;;
  esac
}

[ -s "$CPU" ] || keep "cannot read $CPU"

if names_hook "$CPU"; then
  sed 's#:/tsd/lib/aatokombi/libkb_dm\.so##g' "$CPU" > "$CPU.new" || keep "sed failed"
  [ -s "$CPU.new" ] || keep "the edited cpu.conf came out empty"
  if names_hook "$CPU.new"; then
    keep "cpu.conf names libkb_dm.so in a form this script does not take out"
  fi
  chmod 644 "$CPU.new" || keep "chmod failed"
  mv -f "$CPU.new" "$CPU" || keep "mv failed (is the partition writable?)"
  sync
  # read back what is on the partition now
  if [ ! -s "$CPU" ] || names_hook "$CPU"; then
    keep "cpu.conf still names libkb_dm.so after the move"
  fi
  echo "cpu.conf: libkb_dm.so taken out of DisplayManager's LD_PRELOAD"
else
  echo "cpu.conf does not name libkb_dm.so"
fi

if [ -e "$LIB" ]; then
  if rm -f "$LIB" && [ ! -e "$LIB" ]; then
    echo "removed"
  else
    echo "cpu.conf no longer names it, but $LIB could not be deleted (harmless, delete it later)"
  fi
fi
show
ro
echo "reboot the unit"
