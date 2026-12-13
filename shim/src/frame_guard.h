// Guard for ChannelManager::framesToMessage (libgal): a first fragment whose total length is absurd.
//
// framesToMessage reassembles a fragmented AA message. For the first fragment it reads the total
// length from the frame, does malloc(total) and copies the fragment into the result without
// checking it. A broken frame header (seen on the unit: a total length malloc cannot serve) makes
// malloc return NULL, memcpy writes to address 0 and the SAL dies with SIGSEGV on the
// AoaTransportReader thread - the head unit restarts.
//
// The injector replaces the `ldr r4, [r3, #4]` (total = frame->total) in front of that malloc with
// `bl frame_guard_trampoline`. frame_guard_hook() returns the total to use. A total above
// FG_TOTAL_MAX is set to 0 in the frame as well: the stock bounds check that follows (fragment end
// > total) then takes the library's own error path (log, error flag, message dropped) before any
// copy, the same path a too-long fragment takes in the stock code.
//
// Diagnostics, RAM only: every first fragment leaves its header in a small ring (no I/O); a guarded
// frame writes /dev/shmem/aa_frame_guard with the count, the bad frame (its first FG_HEAD bytes and
// the first FG_DATA payload bytes) and the ring of first fragments before it.
//
// Pure functions over a byte view of the frame, no libc: also built by tests/shim/test_frame_guard.cpp.
// Frame object (this libgal, checked by inject.py against the code of framesToMessage):
//   +1 u8 flags, +2 u16 fragment length, +4 u32 total length, +8 const u8* payload
#ifndef FRAME_GUARD_H
#define FRAME_GUARD_H

#ifndef FG_TOTAL_MAX
#define FG_TOTAL_MAX (8u << 20)      // far above any real AA message (key frames are ~0.3 MB)
#endif
#define FG_HEAD   16u                 // bytes of the frame object kept
#define FG_DATA   32u                 // payload bytes kept of a guarded frame
#define FG_RING   8u                  // first fragments remembered
#define FG_WRITE_MS 200u              // the file is rewritten at most this often (and always for the first 8)

struct fg_head { unsigned ms; unsigned char b[FG_HEAD]; };
struct fg_state {
  unsigned count;                     // frames guarded since the SAL started
  unsigned firsts;                    // first fragments seen
  unsigned bad_ms, bad_total, bad_len, bad_dlen;
  unsigned char bad_head[FG_HEAD];
  unsigned char bad_data[FG_DATA];
  struct fg_head ring[FG_RING];       // first fragments before the guarded one (oldest overwritten)
  unsigned ring_n;                    // total written into ring
  unsigned written_ms;                // last file write (0 = never)
  unsigned malloc_fails, malloc_size, malloc_ms;   // malloc returned NULL (frame_malloc_hook)
};

static unsigned fg_u16(const unsigned char* p){ return (unsigned)p[0] | ((unsigned)p[1] << 8); }
static unsigned fg_u32(const unsigned char* p){
  return (unsigned)p[0] | ((unsigned)p[1] << 8) | ((unsigned)p[2] << 16) | ((unsigned)p[3] << 24);
}

// The check proper. frame = the Frame object, data = its payload pointer (frame +8, read by the
// caller: a 32-bit pointer on the unit), now = monotonic ms (0 = no clock).
// Returns the total length the library may use; 1 in *write when the file should be written now.
static unsigned fg_check(struct fg_state* s, unsigned char* frame, const unsigned char* data,
                         unsigned now, int* write){
  unsigned total = fg_u32(frame + 4);
  *write = 0;
  s->firsts++;
  if (total <= FG_TOTAL_MAX) {
    struct fg_head* h = &s->ring[s->ring_n % FG_RING];
    h->ms = now;
    for (unsigned i = 0; i < FG_HEAD; i++) h->b[i] = frame[i];
    s->ring_n++;
    return total;
  }
  s->count++;
  s->bad_ms = now; s->bad_total = total; s->bad_len = fg_u16(frame + 2);
  for (unsigned i = 0; i < FG_HEAD; i++) s->bad_head[i] = frame[i];
  unsigned dn = s->bad_len < FG_DATA ? s->bad_len : FG_DATA;
  if (!data) dn = 0;
  for (unsigned i = 0; i < dn; i++) s->bad_data[i] = data[i];
  s->bad_dlen = dn;
  // total 0: the stock check "fragment end > total" sends the message to the error path.
  frame[4] = frame[5] = frame[6] = frame[7] = 0;
  if (s->count <= 8u || !s->written_ms || !now || now - s->written_ms >= FG_WRITE_MS) {
    *write = 1; s->written_ms = now ? now : 1u;
  }
  return 0;
}

// malloc returned NULL for the first fragment's total (size): the frame's total becomes 0 (the stock
// bounds check then drops the message), the event is counted. frame may be NULL.
static void fg_malloc_failed(struct fg_state* s, unsigned char* frame, unsigned size, unsigned now, int* write){
  s->malloc_fails++; s->malloc_size = size; s->malloc_ms = now;
  if (frame) frame[4] = frame[5] = frame[6] = frame[7] = 0;
  *write = (s->malloc_fails <= 8u || !s->written_ms || !now || now - s->written_ms >= FG_WRITE_MS) ? 1 : 0;
  if (*write) s->written_ms = now ? now : 1u;
}

// The text of /dev/shmem/aa_frame_guard; returns its length (always < cap, NUL-terminated).
static char* fg_dec(char* o, char* end, unsigned v){
  char t[12]; int n = 0;
  do { t[n++] = (char)('0' + v % 10u); v /= 10u; } while (v);
  while (n-- && o < end) *o++ = t[n];
  return o;
}
static char* fg_str(char* o, char* end, const char* s){ while (*s && o < end) *o++ = *s++; return o; }
static char* fg_hex(char* o, char* end, const unsigned char* p, unsigned n){
  static const char X[] = "0123456789abcdef";
  for (unsigned i = 0; i < n && o + 1 < end; i++) { *o++ = X[p[i] >> 4]; *o++ = X[p[i] & 15u]; }
  return o;
}
static unsigned fg_format(const struct fg_state* s, char* out, unsigned cap){
  if (!cap) return 0;
  char* o = out; char* end = out + cap - 1;
  o = fg_str(o, end, "count=");  o = fg_dec(o, end, s->count);
  o = fg_str(o, end, " firsts="); o = fg_dec(o, end, s->firsts);
  o = fg_str(o, end, " limit=");  o = fg_dec(o, end, FG_TOTAL_MAX);
  o = fg_str(o, end, " malloc_fails="); o = fg_dec(o, end, s->malloc_fails);
  o = fg_str(o, end, " malloc_size=");  o = fg_dec(o, end, s->malloc_size);
  o = fg_str(o, end, " malloc_ms=");    o = fg_dec(o, end, s->malloc_ms);
  o = fg_str(o, end, "\nlast ms="); o = fg_dec(o, end, s->bad_ms);
  o = fg_str(o, end, " total=");  o = fg_dec(o, end, s->bad_total);
  o = fg_str(o, end, " len=");    o = fg_dec(o, end, s->bad_len);
  o = fg_str(o, end, " head=");   o = fg_hex(o, end, s->bad_head, FG_HEAD);
  o = fg_str(o, end, " data=");   o = fg_hex(o, end, s->bad_data, s->bad_dlen);
  o = fg_str(o, end, "\n");
  unsigned n = s->ring_n < FG_RING ? s->ring_n : FG_RING;
  for (unsigned k = 1; k <= n; k++) {              // newest first
    const struct fg_head* h = &s->ring[(s->ring_n - k) % FG_RING];
    o = fg_str(o, end, "before ms="); o = fg_dec(o, end, h->ms);
    o = fg_str(o, end, " head=");     o = fg_hex(o, end, h->b, FG_HEAD);
    o = fg_str(o, end, "\n");
  }
  *o = 0;
  return (unsigned)(o - out);
}

#endif
