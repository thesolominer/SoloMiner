/* Runs under qemu-aarch64: checks the ARM SHA-2 scanner against a plain scalar SHA-256. */
#define NO_JNI
#include "../native/solominer.c"

static uint32_t rotr(uint32_t x, int n) { return x >> n | x << (32 - n); }
static void ref_block(uint32_t *s, const uint8_t *p) {
    uint32_t w[64], a = s[0], b = s[1], c = s[2], d = s[3], e = s[4], f = s[5], g = s[6], h = s[7];
    for (int i = 0; i < 16; i++) w[i] = (uint32_t) p[4 * i] << 24 | (uint32_t) p[4 * i + 1] << 16 | (uint32_t) p[4 * i + 2] << 8 | p[4 * i + 3];
    for (int i = 16; i < 64; i++)
        w[i] = w[i - 16] + (rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ w[i - 15] >> 3) + w[i - 7] + (rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ w[i - 2] >> 10);
    for (int i = 0; i < 64; i++) {
        uint32_t t1 = h + (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) + ((e & f) ^ (~e & g)) + K[i] + w[i];
        uint32_t t2 = (rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) + ((a & b) ^ (a & c) ^ (b & c));
        h = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2;
    }
    s[0] += a; s[1] += b; s[2] += c; s[3] += d; s[4] += e; s[5] += f; s[6] += g; s[7] += h;
}
/* double SHA-256 of an 80-byte header, result as state words */
static void ref_hash(const uint8_t *hdr, uint32_t *out) {
    uint8_t blk[64];
    uint32_t s[8];
    for (int i = 0; i < 8; i++) s[i] = IV[i];
    ref_block(s, hdr);
    for (int i = 0; i < 64; i++) blk[i] = 0;
    for (int i = 0; i < 16; i++) blk[i] = hdr[64 + i];
    blk[16] = 0x80; blk[62] = 0x02; blk[63] = 0x80;
    ref_block(s, blk);
    for (int i = 0; i < 64; i++) blk[i] = 0;
    for (int i = 0; i < 8; i++) { blk[4 * i] = s[i] >> 24; blk[4 * i + 1] = s[i] >> 16; blk[4 * i + 2] = s[i] >> 8; blk[4 * i + 3] = s[i]; }
    blk[32] = 0x80; blk[62] = 0x01; blk[63] = 0x00;
    for (int i = 0; i < 8; i++) out[i] = IV[i];
    ref_block(out, blk);
}
static long sys(long n, long a, long b, long c) {
    register long x8 __asm__("x8") = n, x0 __asm__("x0") = a, x1 __asm__("x1") = b, x2 __asm__("x2") = c;
    __asm__ volatile("svc 0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2) : "memory");
    return x0;
}
static void print(const char *s, long v) {
    char buf[96]; int n = 0;
    while (*s) buf[n++] = *s++;
    char d[24]; int k = 0;
    do { d[k++] = '0' + v % 10; v /= 10; } while (v);
    while (k) buf[n++] = d[--k];
    buf[n++] = '\n';
    sys(64, 1, (long) buf, n);
}
static uint64_t seed = 0x9E3779B97F4A7C15ull;
static uint32_t rnd(void) { seed ^= seed << 13; seed ^= seed >> 7; seed ^= seed << 17; return (uint32_t) (seed >> 16); }

typedef int (*scan_fn)(const uint32_t *, uint32_t, uint32_t, uint32_t, uint32_t, int, uint32_t *);

static void run(scan_fn f, const char *name, int headers, int span) {
    long cands = 0, hashes = 0;
    for (int t = 0; t < headers; t++) {
        uint8_t hdr[80];
        uint32_t mid[8], w[20], out[8], ref[8];
        for (int i = 0; i < 80; i++) hdr[i] = (uint8_t) rnd();
        for (int i = 0; i < 20; i++) w[i] = (uint32_t) hdr[4 * i] << 24 | (uint32_t) hdr[4 * i + 1] << 16 | (uint32_t) hdr[4 * i + 2] << 8 | hdr[4 * i + 3];
        for (int i = 0; i < 8; i++) mid[i] = IV[i];
        ref_block(mid, hdr);
        uint32_t start = rnd();
        if (t == 0) start = 0xffffff00u;       /* cross the 32-bit wrap */
        if (t == 1) start = 0xfffffff0u;       /* wrap very close to the end */
        if (t == 2) start = 0u;                /* from zero */
        int len = span - (t % 5);              /* a spread of odd and even lengths */
        int pos = 0, next = f(mid, w[16], w[17], w[18], start, len, out);
        for (int i = 0; i < len; i++) {
            uint32_t nonce = start + (uint32_t) i;
            hdr[76] = nonce; hdr[77] = nonce >> 8; hdr[78] = nonce >> 16; hdr[79] = nonce >> 24;
            ref_hash(hdr, ref);
            int cand = (ref[7] & 0xffff) == 0, says = next >= 0 && pos + next == i;
            if (cand != says) { print(name, 0); print("FAIL mismatch at offset ", i); sys(93, 1, 0, 0); }
            if (cand) {
                for (int k = 0; k < 8; k++) if (ref[k] != out[k]) { print("FAIL hash words, header ", t); sys(93, 2, 0, 0); }
                cands++;
                pos = i + 1;
                next = f(mid, w[16], w[17], w[18], start + (uint32_t) pos, len - pos, out);
            }
            hashes++;
        }
    }
    print(name, hashes);
    print("  candidates verified bit-for-bit: ", cands);
}

/* Deterministic check that scan3 reports a candidate correctly when it falls in EACH of the three lanes,
   the middle one included. A random fuzz usually hits the middle lane too, but "usually" is not "always";
   here we force it and check the returned index and the full hash at every position. */
static void middle_lane(void) {
    uint8_t hdr[80];
    uint32_t mid[8], w[20], out[8], ref[8];
    seed = 0xD1B54A32D192ED03ull;              /* fixed seed: the case is reproducible run to run */
    for (int i = 0; i < 80; i++) hdr[i] = (uint8_t) rnd();
    for (int i = 0; i < 20; i++) w[i] = (uint32_t) hdr[4 * i] << 24 | (uint32_t) hdr[4 * i + 1] << 16 | (uint32_t) hdr[4 * i + 2] << 8 | hdr[4 * i + 3];
    for (int i = 0; i < 8; i++) mid[i] = IV[i];
    ref_block(mid, hdr);
    /* find a candidate nonce N whose two predecessors are NOT candidates, so the lane of the hit is
       unambiguous when we slide the start across it */
    uint32_t N = 0; int found = 0;
    for (uint32_t i = 3; i < 6000000u && !found; i++) {
        uint32_t n = 0x10000000u + i;
        int cand = 1;
        for (int off = 0; off <= 2 && cand; off++) {
            uint32_t m = n - (uint32_t) off;
            hdr[76] = m; hdr[77] = m >> 8; hdr[78] = m >> 16; hdr[79] = m >> 24;
            ref_hash(hdr, ref);
            int c = (ref[7] & 0xffff) == 0;
            if (off == 0 && !c) cand = 0;        /* n itself must be a candidate */
            if (off > 0 && c) cand = 0;          /* its predecessors must not be */
        }
        if (cand) { N = n; found = 1; }
    }
    if (!found) { print("FAIL 3-lane middle: no clean candidate found", 0); sys(93, 4, 0, 0); }
    for (int off = 0; off < 3; off++) {          /* place N at lane 0, 1 (middle) and 2 */
        int r = scan3(mid, w[16], w[17], w[18], N - (uint32_t) off, off + 2, out);
        hdr[76] = N; hdr[77] = N >> 8; hdr[78] = N >> 16; hdr[79] = N >> 24;
        ref_hash(hdr, ref);
        if (r != off) { print("FAIL 3-lane: wrong index at lane ", off); sys(93, 5, 0, 0); }
        for (int k = 0; k < 8; k++) if (out[k] != ref[k]) { print("FAIL 3-lane: wrong hash at lane ", off); sys(93, 6, 0, 0); }
    }
    print("PASS native 3-lane: candidate verified in every lane incl. middle; lanes checked: ", 3);
}

void _start(void) {
    run(scan, "PASS native 1-lane, hashes compared against reference: ", 30, 120000);
    run(scan2, "PASS native 2-lane, hashes compared against reference: ", 40, 120000);
    run(scan3, "PASS native 3-lane, hashes compared against reference: ", 45, 120000);
    middle_lane();
    sys(93, 0, 0, 0);
    for (;;) { }
}
