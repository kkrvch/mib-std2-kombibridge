#!/bin/sh
# Exercise the uninstaller in a fake root. Keep the library whenever the script
# cannot verify that the active cpu.conf is free of references to it.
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

# Fail each lookup in turn, including verification after a successful move.
REAL_GREP=$(command -v grep)
export REAL_GREP FAIL_AT
for FAIL_AT in 1 2 3; do
  setup "$LINE_ON"
  cat > "$W/bin/grep" <<'EOF'
#!/bin/sh
if [ "$1" = -q ]; then
  n=0
  if [ -f "$KB_ROOT/reads" ]; then read -r n < "$KB_ROOT/reads"; fi
  n=$((n + 1))
  echo "$n" > "$KB_ROOT/reads"
  if [ "$n" = "$FAIL_AT" ]; then exit 2; fi
fi
exec "$REAL_GREP" "$@"
EOF
  chmod +x "$W/bin/grep"
  check "grep $FAIL_AT fails: exit code"        "$(run "$W/bin")" "1"
  check "grep $FAIL_AT fails: library kept"     "$(lib)" "kept"
  check "grep $FAIL_AT fails: back to ro once"  "$(ro_count)" "1"
  if [ "$FAIL_AT" = 3 ]; then
    check "readback fails after the move"       "$(conf_same)" "changed"
    check "retry after readback failure"        "$(run)" "0"
    check "retry removes the unused library"    "$(lib)" "gone"
  else
    check "grep $FAIL_AT fails: cpu.conf unchanged" "$(conf_same)" "same"
  fi
done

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
