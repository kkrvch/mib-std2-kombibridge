#!/bin/sh
# Host test of the SPS size reader (native/src/sps_info.h), which tells the 12.3" AID (800x480) from
# the 10.25" one (1010x376) by the stock encoder's SPS. Needs a host C compiler ($CC, else cc / clang /
# gcc); AddressSanitizer + UBSan when available. No compiler at all: SKIPPED (exit 0).
set -e
cd "$(dirname "$0")"
if [ -z "${CC:-}" ]; then
  for c in cc clang gcc; do if command -v $c >/dev/null 2>&1; then CC=$c; break; fi; done
fi
if [ -z "${CC:-}" ]; then echo "SKIPPED: no host C compiler"; exit 0; fi
OUT="${TMPDIR:-/tmp}/kb_test_sps"
if ! "$CC" -std=gnu99 -O1 -g -Wall -Wextra -Werror -fsanitize=address,undefined -o "$OUT" test_sps.c 2>/dev/null; then
  echo "(sanitizer runtime not available: building without it)"
  "$CC" -std=gnu99 -O1 -g -Wall -Wextra -Werror -o "$OUT" test_sps.c
fi
exec "$OUT"
