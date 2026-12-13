/* Host test of the SPS size reader (native/src/sps_info.h) with the stock cluster encoders' SPS. */
#include <stdio.h>
#include <string.h>
#include "../../native/src/sps_info.h"

static int fails;
static void hex(const char *h, unsigned char *b, unsigned *n)
{
    unsigned i, v;
    for (i = 0; h[2 * i] && sscanf(h + 2 * i, "%2x", &v) == 1; i++) b[i] = (unsigned char)v;
    *n = i;
}
static void expect(const char *name, const char *h, int ok, unsigned cw, unsigned ch, unsigned w, unsigned hh)
{
    unsigned char b[128]; unsigned n; struct sps_info s; int r;
    memset(&s, 0, sizeof s);
    hex(h, b, &n);
    r = sps_info_find(b, n, &s);
    if (r != ok || (ok && (s.coded_w != cw || s.coded_h != ch || s.width != w || s.height != hh))) {
        printf("FAIL %s: got %d %ux%u shown %ux%u\n", name, r, s.coded_w, s.coded_h, s.width, s.height);
        fails++;
    } else printf("ok   %s\n", name);
}
int main(void)
{
    /* 10.25" AID (dev unit, aatokombi-dm.log): 1024x384 cropped to 1010x376 */
    expect("stock 10.25", "000000016742401ea680400c7889500000000168ce30a480", 1, 1024, 384, 1010, 376);
    /* 12.3" AID: 800x480, no crop */
    expect("stock 12.3", "000000016742401ea680c83d900000000168ce30a480", 1, 800, 480, 800, 480);
    /* 3-byte start code, PPS first */
    expect("pps first", "0000000168ce30a480000001" "6742401ea680c83d90", 1, 800, 480, 800, 480);
    /* no SPS at all */
    expect("no sps", "0000000168ce30a480", 0, 0, 0, 0, 0);
    /* cut short */
    expect("truncated", "000000016742401e", 0, 0, 0, 0, 0);
    if (fails) { printf("SPS TESTS FAILED (%d)\n", fails); return 1; }
    printf("ALL SPS TESTS PASSED\n");
    return 0;
}
