/*
 * Double-SHA256 nonce scanner using the ARMv8 SHA-2 instructions.
 * Freestanding: no libc, so it can be built with plain clang (no NDK needed).
 */
#include <arm_neon.h>
#include <stdint.h>

static const uint32_t K[64] = {
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2};

static const uint32_t IV[8] = {
    0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19};

/*
 * One compression, fully unrolled so the state and the message schedule stay in registers.
 * (a,b) is the state; m0..m3 are the 16 message words and are consumed.
 */
#define STEP(a, b, m0, m1, m2, m3, k)                                        \
    do {                                                                     \
        uint32x4_t t_ = vaddq_u32(m0, vld1q_u32(&K[k])), s_ = a;             \
        a = vsha256hq_u32(a, b, t_);                                         \
        b = vsha256h2q_u32(b, s_, t_);                                       \
        m0 = vsha256su1q_u32(vsha256su0q_u32(m0, m1), m2, m3);               \
    } while (0)
#define LAST(a, b, m0, k)                                                    \
    do {                                                                     \
        uint32x4_t t_ = vaddq_u32(m0, vld1q_u32(&K[k])), s_ = a;             \
        a = vsha256hq_u32(a, b, t_);                                         \
        b = vsha256h2q_u32(b, s_, t_);                                       \
    } while (0)
#define COMPRESS(a, b, w0, w1, w2, w3)                                       \
    do {                                                                     \
        uint32x4_t m0_ = w0, m1_ = w1, m2_ = w2, m3_ = w3;                   \
        STEP(a, b, m0_, m1_, m2_, m3_, 0);  STEP(a, b, m1_, m2_, m3_, m0_, 4);   \
        STEP(a, b, m2_, m3_, m0_, m1_, 8);  STEP(a, b, m3_, m0_, m1_, m2_, 12);  \
        STEP(a, b, m0_, m1_, m2_, m3_, 16); STEP(a, b, m1_, m2_, m3_, m0_, 20);  \
        STEP(a, b, m2_, m3_, m0_, m1_, 24); STEP(a, b, m3_, m0_, m1_, m2_, 28);  \
        STEP(a, b, m0_, m1_, m2_, m3_, 32); STEP(a, b, m1_, m2_, m3_, m0_, 36);  \
        STEP(a, b, m2_, m3_, m0_, m1_, 40); STEP(a, b, m3_, m0_, m1_, m2_, 44);  \
        LAST(a, b, m0_, 48); LAST(a, b, m1_, 52); LAST(a, b, m2_, 56); LAST(a, b, m3_, 60); \
    } while (0)

/*
 * The same compression for two independent hashes at once, interleaved step by step. On cores
 * that can run more than one SHA instruction per cycle this keeps both pipes busy.
 */
#define STEP2(a, b, m0, m1, m2, m3, c, d, n0, n1, n2, n3, k)                 \
    do {                                                                     \
        const uint32x4_t k_ = vld1q_u32(&K[k]);                              \
        uint32x4_t t_ = vaddq_u32(m0, k_), u_ = vaddq_u32(n0, k_), s_ = a, r_ = c; \
        a = vsha256hq_u32(a, b, t_);                                         \
        c = vsha256hq_u32(c, d, u_);                                         \
        b = vsha256h2q_u32(b, s_, t_);                                       \
        d = vsha256h2q_u32(d, r_, u_);                                       \
        m0 = vsha256su1q_u32(vsha256su0q_u32(m0, m1), m2, m3);               \
        n0 = vsha256su1q_u32(vsha256su0q_u32(n0, n1), n2, n3);               \
    } while (0)
#define LAST2(a, b, m0, c, d, n0, k)                                         \
    do {                                                                     \
        const uint32x4_t k_ = vld1q_u32(&K[k]);                              \
        uint32x4_t t_ = vaddq_u32(m0, k_), u_ = vaddq_u32(n0, k_), s_ = a, r_ = c; \
        a = vsha256hq_u32(a, b, t_);                                         \
        c = vsha256hq_u32(c, d, u_);                                         \
        b = vsha256h2q_u32(b, s_, t_);                                       \
        d = vsha256h2q_u32(d, r_, u_);                                       \
    } while (0)
#define COMPRESS2(a, b, w0, w1, w2, w3, c, d, x0, x1, x2, x3)                \
    do {                                                                     \
        uint32x4_t m0_ = w0, m1_ = w1, m2_ = w2, m3_ = w3, n0_ = x0, n1_ = x1, n2_ = x2, n3_ = x3; \
        STEP2(a, b, m0_, m1_, m2_, m3_, c, d, n0_, n1_, n2_, n3_, 0);        \
        STEP2(a, b, m1_, m2_, m3_, m0_, c, d, n1_, n2_, n3_, n0_, 4);        \
        STEP2(a, b, m2_, m3_, m0_, m1_, c, d, n2_, n3_, n0_, n1_, 8);        \
        STEP2(a, b, m3_, m0_, m1_, m2_, c, d, n3_, n0_, n1_, n2_, 12);       \
        STEP2(a, b, m0_, m1_, m2_, m3_, c, d, n0_, n1_, n2_, n3_, 16);       \
        STEP2(a, b, m1_, m2_, m3_, m0_, c, d, n1_, n2_, n3_, n0_, 20);       \
        STEP2(a, b, m2_, m3_, m0_, m1_, c, d, n2_, n3_, n0_, n1_, 24);       \
        STEP2(a, b, m3_, m0_, m1_, m2_, c, d, n3_, n0_, n1_, n2_, 28);       \
        STEP2(a, b, m0_, m1_, m2_, m3_, c, d, n0_, n1_, n2_, n3_, 32);       \
        STEP2(a, b, m1_, m2_, m3_, m0_, c, d, n1_, n2_, n3_, n0_, 36);       \
        STEP2(a, b, m2_, m3_, m0_, m1_, c, d, n2_, n3_, n0_, n1_, 40);       \
        STEP2(a, b, m3_, m0_, m1_, m2_, c, d, n3_, n0_, n1_, n2_, 44);       \
        LAST2(a, b, m0_, c, d, n0_, 48); LAST2(a, b, m1_, c, d, n1_, 52);    \
        LAST2(a, b, m2_, c, d, n2_, 56); LAST2(a, b, m3_, c, d, n3_, 60);    \
    } while (0)

#define SCAN_CONSTANTS                                                                      \
    const uint32x4_t mid0 = vld1q_u32(mid), mid1 = vld1q_u32(mid + 4);                      \
    const uint32x4_t iv0 = vld1q_u32(IV), iv1 = vld1q_u32(IV + 4);                          \
    const uint32x4_t zero = vdupq_n_u32(0);                                                 \
    const uint32_t p1[4] = {0x80000000u, 0, 0, 0}, p640[4] = {0, 0, 0, 640}, p256[4] = {0, 0, 0, 256}; \
    const uint32x4_t pad1 = vld1q_u32(p1), len640 = vld1q_u32(p640), len256 = vld1q_u32(p256); \
    const uint32_t hd[4] = {t0, t1, t2, 0};                                                 \
    const uint32x4_t head = vld1q_u32(hd)

/*
 * Hashes nonces start..start+n-1 of a header whose first 64 bytes are folded into mid and whose
 * next 12 bytes are the words t0..t2. Returns the offset of the first hash with at least 16
 * leading zero bits (state words stored in out), or -1.
 */
static int scan(const uint32_t *mid, uint32_t t0, uint32_t t1, uint32_t t2, uint32_t start, int n, uint32_t *out) {
    SCAN_CONSTANTS;
    for (int i = 0; i < n; i++) {
        uint32x4_t a = mid0, b = mid1;
        COMPRESS(a, b, vsetq_lane_u32(__builtin_bswap32(start + (uint32_t) i), head, 3), pad1, zero, len640);
        uint32x4_t h0 = vaddq_u32(a, mid0), h1 = vaddq_u32(b, mid1);
        a = iv0; b = iv1;
        COMPRESS(a, b, h0, h1, pad1, len256);
        b = vaddq_u32(b, iv1);
        if ((vgetq_lane_u32(b, 3) & 0xffff) == 0) {
            vst1q_u32(out, vaddq_u32(a, iv0));
            vst1q_u32(out + 4, b);
            return i;
        }
    }
    return -1;
}

/* Same contract as scan(), hashing two nonces per iteration. */
static int scan2(const uint32_t *mid, uint32_t t0, uint32_t t1, uint32_t t2, uint32_t start, int n, uint32_t *out) {
    SCAN_CONSTANTS;
    int i = 0;
    for (; i + 1 < n; i += 2) {
        uint32x4_t a = mid0, b = mid1, c = mid0, d = mid1;
        COMPRESS2(a, b, vsetq_lane_u32(__builtin_bswap32(start + (uint32_t) i), head, 3), pad1, zero, len640,
                  c, d, vsetq_lane_u32(__builtin_bswap32(start + (uint32_t) i + 1), head, 3), pad1, zero, len640);
        uint32x4_t g0 = vaddq_u32(a, mid0), g1 = vaddq_u32(b, mid1), h0 = vaddq_u32(c, mid0), h1 = vaddq_u32(d, mid1);
        a = iv0; b = iv1; c = iv0; d = iv1;
        COMPRESS2(a, b, g0, g1, pad1, len256, c, d, h0, h1, pad1, len256);
        b = vaddq_u32(b, iv1);
        d = vaddq_u32(d, iv1);
        if (((vgetq_lane_u32(b, 3) & 0xffff) == 0) || ((vgetq_lane_u32(d, 3) & 0xffff) == 0)) {
            if ((vgetq_lane_u32(b, 3) & 0xffff) == 0) { /* the lower nonce is reported first */
                vst1q_u32(out, vaddq_u32(a, iv0));
                vst1q_u32(out + 4, b);
                return i;
            }
            vst1q_u32(out, vaddq_u32(c, iv0));
            vst1q_u32(out + 4, d);
            return i + 1;
        }
    }
    if (i < n && scan(mid, t0, t1, t2, start + (uint32_t) i, 1, out) == 0) return i;
    return -1;
}

/* Three independent hashes, interleaved — more instruction-level parallelism for cores that have it. */
#define STEP3(a, b, m0, m1, m2, m3, c, d, n0, n1, n2, n3, e, f, o0, o1, o2, o3, k)  \
    do {                                                                            \
        const uint32x4_t k_ = vld1q_u32(&K[k]);                                     \
        uint32x4_t t_ = vaddq_u32(m0, k_), u_ = vaddq_u32(n0, k_), v_ = vaddq_u32(o0, k_); \
        uint32x4_t s_ = a, r_ = c, q_ = e;                                          \
        a = vsha256hq_u32(a, b, t_);                                                \
        c = vsha256hq_u32(c, d, u_);                                                \
        e = vsha256hq_u32(e, f, v_);                                                \
        b = vsha256h2q_u32(b, s_, t_);                                              \
        d = vsha256h2q_u32(d, r_, u_);                                              \
        f = vsha256h2q_u32(f, q_, v_);                                              \
        m0 = vsha256su1q_u32(vsha256su0q_u32(m0, m1), m2, m3);                      \
        n0 = vsha256su1q_u32(vsha256su0q_u32(n0, n1), n2, n3);                      \
        o0 = vsha256su1q_u32(vsha256su0q_u32(o0, o1), o2, o3);                      \
    } while (0)
#define LAST3(a, b, m0, c, d, n0, e, f, o0, k)                                      \
    do {                                                                            \
        const uint32x4_t k_ = vld1q_u32(&K[k]);                                     \
        uint32x4_t t_ = vaddq_u32(m0, k_), u_ = vaddq_u32(n0, k_), v_ = vaddq_u32(o0, k_); \
        uint32x4_t s_ = a, r_ = c, q_ = e;                                          \
        a = vsha256hq_u32(a, b, t_);                                                \
        c = vsha256hq_u32(c, d, u_);                                                \
        e = vsha256hq_u32(e, f, v_);                                                \
        b = vsha256h2q_u32(b, s_, t_);                                              \
        d = vsha256h2q_u32(d, r_, u_);                                              \
        f = vsha256h2q_u32(f, q_, v_);                                              \
    } while (0)
#define COMPRESS3(a, b, w0, w1, w2, w3, c, d, x0, x1, x2, x3, e, f, y0, y1, y2, y3) \
    do {                                                                            \
        uint32x4_t m0_ = w0, m1_ = w1, m2_ = w2, m3_ = w3;                          \
        uint32x4_t n0_ = x0, n1_ = x1, n2_ = x2, n3_ = x3;                          \
        uint32x4_t o0_ = y0, o1_ = y1, o2_ = y2, o3_ = y3;                          \
        STEP3(a, b, m0_, m1_, m2_, m3_, c, d, n0_, n1_, n2_, n3_, e, f, o0_, o1_, o2_, o3_, 0);   \
        STEP3(a, b, m1_, m2_, m3_, m0_, c, d, n1_, n2_, n3_, n0_, e, f, o1_, o2_, o3_, o0_, 4);   \
        STEP3(a, b, m2_, m3_, m0_, m1_, c, d, n2_, n3_, n0_, n1_, e, f, o2_, o3_, o0_, o1_, 8);   \
        STEP3(a, b, m3_, m0_, m1_, m2_, c, d, n3_, n0_, n1_, n2_, e, f, o3_, o0_, o1_, o2_, 12);  \
        STEP3(a, b, m0_, m1_, m2_, m3_, c, d, n0_, n1_, n2_, n3_, e, f, o0_, o1_, o2_, o3_, 16);  \
        STEP3(a, b, m1_, m2_, m3_, m0_, c, d, n1_, n2_, n3_, n0_, e, f, o1_, o2_, o3_, o0_, 20);  \
        STEP3(a, b, m2_, m3_, m0_, m1_, c, d, n2_, n3_, n0_, n1_, e, f, o2_, o3_, o0_, o1_, 24);  \
        STEP3(a, b, m3_, m0_, m1_, m2_, c, d, n3_, n0_, n1_, n2_, e, f, o3_, o0_, o1_, o2_, 28);  \
        STEP3(a, b, m0_, m1_, m2_, m3_, c, d, n0_, n1_, n2_, n3_, e, f, o0_, o1_, o2_, o3_, 32);  \
        STEP3(a, b, m1_, m2_, m3_, m0_, c, d, n1_, n2_, n3_, n0_, e, f, o1_, o2_, o3_, o0_, 36);  \
        STEP3(a, b, m2_, m3_, m0_, m1_, c, d, n2_, n3_, n0_, n1_, e, f, o2_, o3_, o0_, o1_, 40);  \
        STEP3(a, b, m3_, m0_, m1_, m2_, c, d, n3_, n0_, n1_, n2_, e, f, o3_, o0_, o1_, o2_, 44);  \
        LAST3(a, b, m0_, c, d, n0_, e, f, o0_, 48); LAST3(a, b, m1_, c, d, n1_, e, f, o1_, 52);   \
        LAST3(a, b, m2_, c, d, n2_, e, f, o2_, 56); LAST3(a, b, m3_, c, d, n3_, e, f, o3_, 60);   \
    } while (0)

/* Same contract as scan(), hashing three nonces per iteration. */
static int scan3(const uint32_t *mid, uint32_t t0, uint32_t t1, uint32_t t2, uint32_t start, int n, uint32_t *out) {
    SCAN_CONSTANTS;
    int i = 0;
    for (; i + 2 < n; i += 3) {
        uint32x4_t a = mid0, b = mid1, c = mid0, d = mid1, e = mid0, f = mid1;
        COMPRESS3(a, b, vsetq_lane_u32(__builtin_bswap32(start + (uint32_t) i), head, 3), pad1, zero, len640,
                  c, d, vsetq_lane_u32(__builtin_bswap32(start + (uint32_t) i + 1), head, 3), pad1, zero, len640,
                  e, f, vsetq_lane_u32(__builtin_bswap32(start + (uint32_t) i + 2), head, 3), pad1, zero, len640);
        uint32x4_t ga = vaddq_u32(a, mid0), gb = vaddq_u32(b, mid1);
        uint32x4_t hc = vaddq_u32(c, mid0), hd = vaddq_u32(d, mid1);
        uint32x4_t je = vaddq_u32(e, mid0), jf = vaddq_u32(f, mid1);
        a = iv0; b = iv1; c = iv0; d = iv1; e = iv0; f = iv1;
        COMPRESS3(a, b, ga, gb, pad1, len256, c, d, hc, hd, pad1, len256, e, f, je, jf, pad1, len256);
        b = vaddq_u32(b, iv1);
        d = vaddq_u32(d, iv1);
        f = vaddq_u32(f, iv1);
        if (((vgetq_lane_u32(b, 3) & 0xffff) == 0) || ((vgetq_lane_u32(d, 3) & 0xffff) == 0)
            || ((vgetq_lane_u32(f, 3) & 0xffff) == 0)) {
            if ((vgetq_lane_u32(b, 3) & 0xffff) == 0) { vst1q_u32(out, vaddq_u32(a, iv0)); vst1q_u32(out + 4, b); return i; }
            if ((vgetq_lane_u32(d, 3) & 0xffff) == 0) { vst1q_u32(out, vaddq_u32(c, iv0)); vst1q_u32(out + 4, d); return i + 1; }
            vst1q_u32(out, vaddq_u32(e, iv0)); vst1q_u32(out + 4, f); return i + 2;
        }
    }
    if (i < n) { int at = scan2(mid, t0, t1, t2, start + (uint32_t) i, n - i, out); if (at >= 0) return i + at; }
    return -1;
}

#ifdef SELFTEST
/* Stand-alone check against block 1 of the Bitcoin chain; exits 0 on success. */
static void compress_block(uint32_t *st, const uint32_t *w) {
    uint32x4_t a = vld1q_u32(st), b = vld1q_u32(st + 4), a0 = a, b0 = b;
    COMPRESS(a, b, vld1q_u32(w), vld1q_u32(w + 4), vld1q_u32(w + 8), vld1q_u32(w + 12));
    vst1q_u32(st, vaddq_u32(a, a0));
    vst1q_u32(st + 4, vaddq_u32(b, b0));
}
static const uint8_t HDR[76] = {
    0x01,0x00,0x00,0x00,0x6f,0xe2,0x8c,0x0a,0xb6,0xf1,0xb3,0x72,0xc1,0xa6,0xa2,0x46,0xae,0x63,0xf7,0x4f,
    0x93,0x1e,0x83,0x65,0xe1,0x5a,0x08,0x9c,0x68,0xd6,0x19,0x00,0x00,0x00,0x00,0x00,0x98,0x20,0x51,0xfd,
    0x1e,0x4b,0xa7,0x44,0xbb,0xbe,0x68,0x0e,0x1f,0xee,0x14,0x67,0x7b,0xa1,0xa3,0xc3,0x54,0x0b,0xf7,0xb1,
    0xcd,0xb6,0x06,0xe8,0x57,0x23,0x3e,0x0e,0x61,0xbc,0x66,0x49,0xff,0xff,0x00,0x1d};
static uint32_t be(const uint8_t *p) { return (uint32_t) p[0] << 24 | (uint32_t) p[1] << 16 | (uint32_t) p[2] << 8 | p[3]; }
static int selftest(void) {
    uint32_t w[19], mid[8], out[8];
    for (int i = 0; i < 19; i++) w[i] = be(HDR + 4 * i);
    for (int i = 0; i < 8; i++) mid[i] = IV[i];
    compress_block(mid, w);
    uint32_t nonce = 0x9962e301u, pos = nonce - 300000u;
    for (;;) {
        int at = scan(mid, w[16], w[17], w[18], pos, (int) (nonce - pos) + 5, out);
        if (at < 0) return 1;
        if (pos + (uint32_t) at == nonce) break;
        pos += (uint32_t) at + 1;
    }
    if (out[7] != 0 || out[6] != 0x688e9a83u || out[0] != 0x4860eb18u) return 2;
    /* the multi-lane scanners must find the same nonce, whichever lane it lands in (every alignment) */
    for (uint32_t back = 39; back <= 44; back++) {
        pos = nonce - back;
        int at = scan2(mid, w[16], w[17], w[18], pos, (int) back + 5, out);
        while (at >= 0 && pos + (uint32_t) at != nonce) { pos += (uint32_t) at + 1; at = scan2(mid, w[16], w[17], w[18], pos, (int) (nonce - pos) + 5, out); }
        if (at < 0 || out[7] != 0 || out[6] != 0x688e9a83u || out[0] != 0x4860eb18u) return 3;
        pos = nonce - back;
        at = scan3(mid, w[16], w[17], w[18], pos, (int) back + 5, out);
        while (at >= 0 && pos + (uint32_t) at != nonce) { pos += (uint32_t) at + 1; at = scan3(mid, w[16], w[17], w[18], pos, (int) (nonce - pos) + 5, out); }
        if (at < 0 || out[7] != 0 || out[6] != 0x688e9a83u || out[0] != 0x4860eb18u) return 4;
    }
    return 0;
}
void _start(void) {
    register long x0 __asm__("x0") = selftest();
    register long x8 __asm__("x8") = 93; /* exit */
    __asm__ volatile("svc 0" : : "r"(x0), "r"(x8));
    for (;;) { }
}
#elif !defined(NO_JNI)
/* Minimal JNI glue: only the two array calls are needed, addressed by their fixed table slots. */
typedef void *const *JNIEnvP;
typedef void (*IntRegionFn)(JNIEnvP *, void *, int, int, void *);
#define GET_INT_ARRAY_REGION 203
#define SET_INT_ARRAY_REGION 211

__attribute__((visibility("default")))
int Java_app_solominer_Hasher_nativeScan(JNIEnvP *env, void *cls, void *midArr, int t0, int t1, int t2,
                                         int start, int n, void *outArr, int lanes) {
    uint32_t mid[8], out[8];
    ((IntRegionFn) (*env)[GET_INT_ARRAY_REGION])(env, midArr, 0, 8, mid);
    int at = lanes == 3 ? scan3(mid, (uint32_t) t0, (uint32_t) t1, (uint32_t) t2, (uint32_t) start, n, out)
           : lanes == 2 ? scan2(mid, (uint32_t) t0, (uint32_t) t1, (uint32_t) t2, (uint32_t) start, n, out)
                        : scan(mid, (uint32_t) t0, (uint32_t) t1, (uint32_t) t2, (uint32_t) start, n, out);
    if (at >= 0) ((IntRegionFn) (*env)[SET_INT_ARRAY_REGION])(env, outArr, 0, 8, out);
    return at;
}
#endif
