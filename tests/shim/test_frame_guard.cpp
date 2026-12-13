// Host test of shim/src/frame_guard.h: the framesToMessage total-length guard and its report.
#include <cstdio>
#include <cstring>
#include "../../shim/src/frame_guard.h"

static int failed;
#define CHECK(what, cond) do { if (!(cond)) { failed++; std::printf("  FAIL %s (line %d)\n", what, __LINE__); } } while (0)

static void mk(unsigned char* f, unsigned ch, unsigned flags, unsigned len, unsigned total){
  std::memset(f, 0, FG_HEAD);
  f[0] = (unsigned char)ch; f[1] = (unsigned char)flags;
  f[2] = (unsigned char)len; f[3] = (unsigned char)(len >> 8);
  f[4] = (unsigned char)total; f[5] = (unsigned char)(total >> 8);
  f[6] = (unsigned char)(total >> 16); f[7] = (unsigned char)(total >> 24);
}

int main(){
  static fg_state s; std::memset(&s, 0, sizeof s);
  unsigned char f[FG_HEAD]; int w = 0;
  unsigned char payload[64]; for (unsigned i = 0; i < sizeof payload; i++) payload[i] = (unsigned char)i;

  // ordinary first fragments pass unchanged and go into the ring
  for (unsigned i = 0; i < 10; i++) {
    mk(f, 3, 1, 16120, 300000 + i);
    CHECK("sane total kept", fg_check(&s, f, payload, 1000 + i, &w) == 300000 + i && !w);
    CHECK("sane frame untouched", fg_u32(f + 4) == 300000 + i);
  }
  CHECK("limit itself passes", (mk(f, 3, 1, 10, FG_TOTAL_MAX), fg_check(&s, f, payload, 2000, &w) == FG_TOTAL_MAX));
  CHECK("no count yet", s.count == 0 && s.firsts == 11);

  // the crash case: an absurd total
  mk(f, 5, 1, 16120, 0xfffffff0u);
  unsigned r = fg_check(&s, f, payload, 5000, &w);
  CHECK("bad total -> 0", r == 0);
  CHECK("frame total zeroed", fg_u32(f + 4) == 0);
  CHECK("length kept", fg_u16(f + 2) == 16120);
  CHECK("first event writes", w == 1);
  CHECK("recorded", s.count == 1 && s.bad_total == 0xfffffff0u && s.bad_len == 16120 && s.bad_dlen == FG_DATA);
  CHECK("payload copied", s.bad_data[0] == 0 && s.bad_data[31] == 31);
  CHECK("ring not fed by the bad frame", s.ring_n == 11);

  // short fragment, no payload pointer
  mk(f, 5, 1, 4, FG_TOTAL_MAX + 1);
  CHECK("short bad", fg_check(&s, f, payload, 5001, &w) == 0 && s.bad_dlen == 4);
  mk(f, 5, 1, 100, FG_TOTAL_MAX + 1);
  CHECK("null payload", fg_check(&s, f, 0, 5002, &w) == 0 && s.bad_dlen == 0);

  // rate limit after the first 8 events
  for (unsigned i = 0; i < 5; i++) { mk(f, 5, 1, 1, 0x80000000u); fg_check(&s, f, payload, 5003 + i, &w); }
  CHECK("8th event still writes", s.count == 8 && w == 1);
  mk(f, 5, 1, 1, 0x80000000u); fg_check(&s, f, payload, 5010, &w);
  CHECK("9th within 200 ms: no write", s.count == 9 && w == 0);
  mk(f, 5, 1, 1, 0x80000000u); fg_check(&s, f, payload, 5010 + FG_WRITE_MS, &w);
  CHECK("after 200 ms: write", w == 1);

  // report
  char out[2048]; unsigned n = fg_format(&s, out, sizeof out);
  CHECK("report length", n == std::strlen(out) && n > 0);
  CHECK("report count", std::strncmp(out, "count=10 firsts=21 limit=8388608 malloc_fails=0 malloc_size=0 malloc_ms=0\n", 74) == 0);
  CHECK("report last", std::strstr(out, "last ms=5210 total=2147483648 len=1 head=0501010000000080") != 0);
  CHECK("newest ring entry first", std::strstr(out, "before ms=2000 head=03010a0000008000") != 0 &&
        std::strstr(out, "before ms=2000") < std::strstr(out, "before ms=1009"));
  unsigned lines = 0; for (unsigned i = 0; i < n; i++) lines += out[i] == '\n';
  CHECK("2 + 8 lines", lines == 2 + FG_RING);
  // malloc returned NULL: the total goes to 0, the event is counted and written
  mk(f, 3, 1, 16120, 300000);
  fg_malloc_failed(&s, f, 300000, 6000, &w);
  CHECK("malloc fail zeroes the total", fg_u32(f + 4) == 0 && s.malloc_fails == 1 && s.malloc_size == 300000 && w == 1);
  fg_malloc_failed(&s, 0, 77, 6001, &w);
  CHECK("malloc fail without a frame", s.malloc_fails == 2 && s.malloc_size == 77);
  n = fg_format(&s, out, sizeof out);
  CHECK("report malloc", std::strstr(out, " malloc_fails=2 malloc_size=77 malloc_ms=6001\n") != 0);

  char small[40]; unsigned m = fg_format(&s, small, sizeof small);
  CHECK("bounded", m == sizeof small - 1 && small[m] == 0);
  CHECK("zero cap", fg_format(&s, small, 0) == 0);

  if (failed) { std::printf("frame_guard: %d FAILED\n", failed); return 1; }
  std::printf("frame_guard: all passed\n");
  return 0;
}
