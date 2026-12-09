// PR 235 R5: structure suppression on the unlocked shade's blur (panel and refracting cards).
// Included by refract.h; nothing here is emitted unless debug.oulg.sf.srstruct > 0, so with it at 0
// every generated program is byte for byte the optics-29 text.
//
// Problem (R4/R5 device frames): at the approved panel radius (34 px) small text is already gone, but
// a large high-contrast structure behind the shade (a 15:46 clock in an app, slanted bars) stays
// recognisable, in the panel between the cards and inside the cards. A larger global radius removes it
// only by spreading every colour of the backdrop (docs/shade-blur-feasibility-r4.md, section 2).
//
// Operator (host model: tools/blur_feasibility_sim.py, `adaptive`), on RenderEngine's blurred texture
// at the panel's radius, the only image a region program receives:
//  - local luma mean m and RMS deviation d over a fixed Vogel disc of N taps and reach R px (screen px,
//    through the texture Jacobian oulg_jx / oulg_jy), the centre excluded;
//  - w = k smoothstep(lo, lo + 0.17, d / (m + 0.06)): high where the blur left a structure with a
//    strong relative luma contrast, 0 over a uniform area and over a smooth gradient;
//  - the pixel's luma moves toward m by w; the same offset is added to R, G and B, so the chroma the
//    blur left (the colour distribution of the backdrop at 34 px) is kept, nothing is added on a
//    uniform patch, and no colour is carried from one place to another.
// Reads: 1 + N per covered pixel (8 by default: 9 against the native 1, the disc path's 36).
//
// Where it runs:
//  - refracting shade cards (profile 2, native path, shaderefract 1 + srfilter 0): in oulg_shade, right
//    after the read at the refracted coordinate, before the rim and the dim gain;
//  - the shade panel: the module tags the panel's own blur (its SemBlurInfo background corner radius)
//    with OULG_STRUCT_PANEL_R only in the unlocked notification shade with Quick Settings collapsed. A
//    draw of that program whose rounded rect has exactly that corner radius, whole-pixel sides and no
//    profile tag sets oulg_sp; oulg_sample's untagged branch then applies the same operator. Profiles
//    0-3 and every untagged draw (QS included) keep the plain texture() read.
//  Both read the same blurred texture (the card regions run at the panel's radius), so at an equal
//  screen position the two compute the same value: the cards continue the panel.
#ifndef OULG_STRUCT_H
#define OULG_STRUCT_H

// The panel's tag: a corner radius no card uses (fraction 0.25 lies between profile 2's band, which
// ends at 0.21, and profile 1's, from 0.29); exact in fp16 (1/32 steps between 32 and 64 px), and so
// its clip uniform r + 0.5 = 44.75.
#define OULG_STRUCT_PANEL_R 44.25
#define OULG_STRUCT_REL_SPAN 0.17f
#define OULG_STRUCT_GLOBAL "highp float oulg_sp = 0.0;\n"
// The panel decode, appended to main()'s block of each program family (oulg_on: no card tag).
#define OULG_STRUCT_PANEL_VS \
    "oulg_sp = oulg_on < 0.5 && abs(voulg_tag.y - 44.25) < 0.03" \
    " && all(lessThan(abs(fract(voulg_tag.zw * 2.0 + 0.5) - 0.5), vec2(0.02))) ? 1.0 : 0.0;\n"
#define OULG_STRUCT_PANEL_CLIP \
    "oulg_sp = oulg_on < 0.5 && abs(oulg_rph - 44.75) < 0.03 && oulg_d.x < 0.02 && oulg_d.y < 0.02 ? 1.0 : 0.0;\n"
#define OULG_STRUCT_READ_AT "  mediump vec4 c = textureLod(s, uv, 0.0);\n"
#define OULG_STRUCT_READ_TO "  mediump vec4 c = textureLod(s, uv, 0.0);\n  c = oulg_struct(s, uv, c);\n"
#define OULG_STRUCT_SAMPLE_AT ": texture(s, uv);\n"
#define OULG_STRUCT_SAMPLE_TO ": (oulg_sp > 0.5 ? oulg_struct(s, uv, texture(s, uv)) : texture(s, uv));\n"
#define OULG_STRUCT_SAMPLE_BIAS_AT ": texture(s, uv, bias);\n"
#define OULG_STRUCT_SAMPLE_BIAS_TO ": (oulg_sp > 0.5 ? oulg_struct(s, uv, texture(s, uv, bias)) : texture(s, uv, bias));\n"

struct oulg_clear;
static int oulg_append(char *out, size_t cap, size_t *at, const char *fmt, ...) __attribute__((format(printf, 4, 5)));

// Unit Vogel disc per tap count, (i + 0.5) / N area steps at the golden angle 2.399963 rad (the
// host model's `disc`); generated, so the library needs no libm.
static const double OULG_STRUCT_DISC4[4][2] = {{0.128119, 0.329523}, {-0.549165, -0.270957}, {0.759061, -0.220968}, {-0.485647, 0.799467}};
static const double OULG_STRUCT_DISC6[6][2] = {{0.104609, 0.269055}, {-0.448391, -0.221235}, {0.619771, -0.180419}, {-0.396529, 0.652762}, {-0.168436, -0.849488}, {0.771690, 0.566710}};
static const double OULG_STRUCT_DISC8[8][2] = {{0.090594, 0.233008}, {-0.388318, -0.191595}, {0.536737, -0.156248}, {-0.343404, 0.565309}, {-0.145870, -0.735678}, {0.668304, 0.490785}, {-0.896116, 0.097343}, {0.639147, -0.727318}};
static const double OULG_STRUCT_DISC12[12][2] = {{0.073969, 0.190250}, {-0.317061, -0.156437}, {0.438244, -0.127576}, {-0.280388, 0.461572}, {-0.119102, -0.600678}, {0.545668, 0.400725}, {-0.731676, 0.079481}, {0.521861, -0.593852}, {0.017392, 0.841446}, {-0.614452, -0.643518}, {0.933324, 0.062505}, {-0.764416, 0.611556}};
static int oulg_struct_taps_ok(int n) { return n == 4 || n == 6 || n == 8 || n == 12; }

// Out of range: the defaults (off, 48 px, 0.08, 8 taps). The operator needs the refracting native
// path (shaderefract 1, srfilter 0): elsewhere the cards would show the panel blur without it and
// break the continuity, so it is not emitted.
static void oulg_fix_struct(struct oulg_clear *c) {
    c->sstruct = oulg_in(c->sstruct, 0.0f, 1.0f, 0.0f);
    c->sreach = oulg_in(c->sreach, 16.0f, 96.0f, 48.0f);
    c->slo = oulg_in(c->slo, 0.02f, 0.30f, 0.08f);
    if (!oulg_struct_taps_ok(c->staps)) c->staps = 8;
    if (c->smode != 1 || c->sfilter != 0) c->sstruct = 0.0f;
    if (c->stdiag != 1 || c->sstruct <= 0.0f) c->stdiag = 0;
}

static inline int oulg_struct_on(const struct oulg_clear *c) { return c && c->sstruct > 0.0f; }
static inline int oulg_struct_reads(const struct oulg_clear *c) { return oulg_struct_on(c) ? 1 + c->staps : 1; }

// The operator: N unrolled taps at compile-time offsets (no per-pixel trigonometry, no loop).
static int oulg_struct_text(char *out, size_t cap, size_t *at, const struct oulg_clear *c) {
    if (!oulg_append(out, cap, at, "%s",
            "mediump float oulg_sl(mediump vec4 t) { return dot(t.rgb, vec3(0.2126, 0.7152, 0.0722)) / max(t.a, 1e-3); }\n"
            "mediump vec4 oulg_struct(sampler2D s, highp vec2 uv, mediump vec4 c) {\n"
            "  mediump float m = 0.0, m2 = 0.0, l;\n")) return 0;
    for (int i = 0; i < c->staps; i++) {
        const double *u = c->staps == 4 ? OULG_STRUCT_DISC4[i] : c->staps == 6 ? OULG_STRUCT_DISC6[i]
                        : c->staps == 12 ? OULG_STRUCT_DISC12[i] : OULG_STRUCT_DISC8[i];
        if (!oulg_append(out, cap, at,
                "  l = oulg_sl(textureLod(s, uv + oulg_jx * %.3f + oulg_jy * %.3f, 0.0)); m += l; m2 += l * l;\n",
                c->sreach * u[0], c->sreach * u[1])) return 0;
    }
    double inv = 1.0 / c->staps;
    if (!oulg_append(out, cap, at,
            "  m *= %.6f;\n"
            "  mediump float d = sqrt(max(m2 * %.6f - m * m, 0.0));\n"
            "  mediump float w = %.4f * smoothstep(%.4f, %.4f, d / (m + 0.06));\n"
            "  c.rgb = clamp(c.rgb + (m - oulg_sl(c)) * w * c.a, vec3(0.0), vec3(c.a));\n",
            inv, inv, (double) c->sstruct, (double) c->slo, (double) (c->slo + OULG_STRUCT_REL_SPAN))) return 0;
    // Diagnostic (srstructdiag 1): red = w / k (where the operator acts), blue = the panel decode.
    if (c->stdiag == 1 && !oulg_append(out, cap, at, "  return vec4(mix(c.rgb, vec3(w / %.4f, 0.0, oulg_sp) * c.a, 0.6), c.a);\n",
                                       (double) c->sstruct)) return 0;
    return oulg_append(out, cap, at, "%s", "  return c;\n}\n");
}

// Card side: the read of oulg_shade (native or rim body, just appended at out + from) goes through
// the operator first.
static int oulg_struct_patch_shade(char *out, size_t cap, size_t *at, size_t from) {
    char *p = strstr(out + from, OULG_STRUCT_READ_AT);
    if (!p || strstr(p + 1, OULG_STRUCT_READ_AT)) return 0;
    size_t add = strlen(OULG_STRUCT_READ_TO) - strlen(OULG_STRUCT_READ_AT);
    if (*at + add + 1 > cap) return 0;
    size_t tail = *at - (size_t) (p - out) - strlen(OULG_STRUCT_READ_AT);
    memmove(p + strlen(OULG_STRUCT_READ_TO), p + strlen(OULG_STRUCT_READ_AT), tail + 1);
    memcpy(p, OULG_STRUCT_READ_TO, strlen(OULG_STRUCT_READ_TO));
    *at += add;
    return 1;
}

#endif
