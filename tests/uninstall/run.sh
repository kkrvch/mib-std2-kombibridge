#!/bin/sh
# Host test of native/install/uninstall_dm_hook.sh in a fake root (KB_ROOT): the library is deleted
# only when cpu.conf has been rewritten without it; a failing sed or mv, or an entry the script cannot
# take out, leaves both the library and cpu.conf as they were.
cd "$(dirname "$0")/../.."
SCRIPT="$PWD/native/install/uninstall_dm_hook.sh"
W="${TMPDIR:-/tmp}/kb_uninstall_$$"
failed=0
check() {   # what, got, want
  if [ "$2" = "$3" ]; then printf '%-52s ok\n' "$1"; else printf '%-52s FAIL (got "%s", want "%s")\n' "$1" "$2" "$3"; failed=1; fi
}
LINE_ON='   envar LD_PRELOAD /lib/libstock.so:/tsd/lib/aatokombi/libkb_dm.so'
LINE_OFF='   envar LD_PRELOAD /lib/libstock.so'
setup() {   # LD_PRELOAD line
  rm -rf "$W"
  mkdir -p "$W/root/tsd/etc/system" "$W/root/tsd/lib/aatokombi" "$W/root/tsd/etc/persistence/esd/scripts" "$W/bin"
  : > "$W/root/tsd/etc/persistence/esd/scripts/util_mount.sh"
  echo 'echo ro >> "$KB_ROOT/ro.count"' > "$W/root/tsd/etc/persistence/esd/scripts/util_mount_ro.sh"
  printf 'service iMX6.DispMg\n   command /bin/dm\n%s\nservice other\n   command /bin/x\n' "$1" > "$W/root/tsd/etc/system/cpu.conf"
  echo lib > "$W/root/tsd/lib/aatokombi/libkb_dm.so"
  cp "$W/root/tsd/etc/system/cpu.conf" "$W/cpu.before"
}
run() {   # [PATH prefix]
  KB_ROOT="$W/root" PATH="${1:+$1:}$PATH" sh "$SCRIPT" > "$W/out" 2>&1
  echo $?
}
lib() { [ -e "$W/root/tsd/lib/aatokombi/libkb_dm.so" ] && echo kept || echo gone; }
conf_same() { cmp -s "$W/cpu.before" "$W/root/tsd/etc/system/cpu.conf" && echo same || echo changed; }
ro_count() { wc -l < "$W/root/ro.count" 2>/dev/null | tr -d ' '; }

setup "$LINE_ON"
check "normal: exit code"                       "$(run)" "0"
check "normal: library deleted"                 "$(lib)" "gone"
check "normal: entry gone from cpu.conf"        "$(grep -c libkb_dm.so "$W/root/tsd/etc/system/cpu.conf")" "0"
check "normal: stock preload kept"              "$(grep -c '^   envar LD_PRELOAD /lib/libstock.so$' "$W/root/tsd/etc/system/cpu.conf")" "1"
check "normal: partition back to ro once"       "$(ro_count)" "1"
check "normal: no cpu.conf.new left"            "$(ls "$W/root/tsd/etc/system" | grep -c '\.new')" "0"

setup "$LINE_ON"
printf '#!/bin/sh\nexit 1\n' > "$W/bin/mv"; chmod +x "$W/bin/mv"
check "mv fails: exit code"                     "$(run "$W/bin")" "1"
check "mv fails: library kept"                  "$(lib)" "kept"
check "mv fails: cpu.conf unchanged"            "$(conf_same)" "same"
check "mv fails: no cpu.conf.new left"          "$(ls "$W/root/tsd/etc/system" | grep -c '\.new')" "0"
check "mv fails: partition back to ro once"     "$(ro_count)" "1"

setup "$LINE_ON"
printf '#!/bin/sh\n[ "$1" = "-n" ] && exec /bin/sed "$@"\nexit 4\n' > "$W/bin/sed"; chmod +x "$W/bin/sed"
check "sed fails: exit code"                    "$(run "$W/bin")" "1"
check "sed fails: library kept"                 "$(lib)" "kept"
check "sed fails: cpu.conf unchanged"           "$(conf_same)" "same"

setup '   envar LD_PRELOAD /tsd/lib/aatokombi/libkb_dm.so'
check "entry it cannot take out: exit code"     "$(run)" "1"
check "entry it cannot take out: library kept"  "$(lib)" "kept"
check "entry it cannot take out: cpu.conf same" "$(conf_same)" "same"

setup "$LINE_OFF"
check "already clean: exit code"                "$(run)" "0"
check "already clean: library deleted"          "$(lib)" "gone"
check "already clean: cpu.conf unchanged"       "$(conf_same)" "same"

setup "$LINE_ON"
: > "$W/root/tsd/etc/system/cpu.conf"
check "empty cpu.conf: exit code"               "$(run)" "1"
check "empty cpu.conf: library kept"            "$(lib)" "kept"

rm -rf "$W"
exit $failed
