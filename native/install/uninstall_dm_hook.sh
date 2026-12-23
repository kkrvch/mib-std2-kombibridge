#!/bin/sh
# Take libkb_dm.so out of DisplayManager's LD_PRELOAD and remove it (run on the unit over telnet).
# Removes only our entry from cpu.conf; the stock copy saved by the installer stays in
# /tsd/var/aatokombi/cpu.conf.stock. Reboot afterwards.
#
# The library is deleted only once cpu.conf has been written and read back without it. A library
# named in LD_PRELOAD that is missing keeps DisplayManager from starting and the unit resets, so on
# any failure (sed, chmod, mv, a partition that stays read-only) the library stays where it is and
# cpu.conf keeps working as before.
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
  echo "libkb_dm.so NOT removed, cpu.conf left as it was. Restore by hand if needed: cp $STOCK $CPU"
  [ -s "$CPU" ] && show
  exit 1
}

[ -s "$CPU" ] || keep "cannot read $CPU"

if grep -q 'libkb_dm.so' "$CPU"; then
  sed 's#:/tsd/lib/aatokombi/libkb_dm.so##g' "$CPU" > "$CPU.new" || keep "sed failed"
  [ -s "$CPU.new" ] || keep "the edited cpu.conf came out empty"
  if grep -q 'libkb_dm.so' "$CPU.new"; then
    keep "cpu.conf names libkb_dm.so in a form this script does not take out"
  fi
  chmod 644 "$CPU.new" || keep "chmod failed"
  mv -f "$CPU.new" "$CPU" || keep "mv failed (is the partition writable?)"
  sync
  # read back what is on the partition now
  if [ ! -s "$CPU" ] || grep -q 'libkb_dm.so' "$CPU"; then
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
