package ca.clk.sleepsounds;

/** Generates every sound live, in stereo. Plain Java (no Android), so it can be tested on a computer. */
public final class Synth {
    public static final int RATE = 48000;
    public static final String[] IDS = {"white", "pink", "brown", "grey", "green",
            "fan", "aircon", "plane", "rain", "ocean", "stream", "wind"};
    public static final String[] NAMES = {"White noise", "Pink noise", "Brown noise", "Grey noise", "Green noise",
            "Fan", "Air conditioner", "Plane cabin", "Rain", "Ocean waves", "Stream", "Wind"};
    /** Loudness matching between sounds; same values as synth.js. */
    static final float[] LEVEL = {0.57f, 0.31f, 0.61f, 1.26f, 0.85f, 0.44f, 0.52f, 0.71f, 0.35f, 0.64f, 1.05f, 0.74f};

    public static int indexOf(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return 2;
    }

    // ---- Player: volume, tone and crossfade between sounds ----

    private Sound now, old;
    private int nowIdx = -1;
    private float mix = 1f;                         // crossfade position, 1 = fully on the new sound
    private float vol = 0f, lowG = 1f, highG = 1f;
    private volatile float volT = 0.5f, toneT = 0f;
    private volatile int want;
    private final float[] lp = new float[2];
    private float[] tmp = new float[0];

    public Synth(int sound) { want = sound; }
    public void setSound(int i) { want = i; }
    /** 0..1 linear gain. */
    public void setGain(float g) { volT = g; }
    /** -1 (deeper) .. 1 (brighter). */
    public void setTone(float t) { toneT = Math.max(-1f, Math.min(1f, t)); }

    /** Fills out with interleaved stereo in -1..1. */
    public void render(float[] out, int frames) {
        int w = want;
        if (w != nowIdx && old == null) {
            old = now;
            now = create(w);
            nowIdx = w;
            now.level = LEVEL[w];
            mix = old == null ? 1f : 0f;
        }
        java.util.Arrays.fill(out, 0, frames * 2, 0f);
        now.render(out, frames, LEVEL[nowIdx]);
        if (old != null) {
            if (tmp.length < frames * 2) tmp = new float[frames * 2];
            java.util.Arrays.fill(tmp, 0, frames * 2, 0f);
            old.render(tmp, frames, 1f);
            float ol = old.level, step = 1f / (1.2f * RATE);
            for (int i = 0; i < frames; i++) {
                mix = Math.min(1f, mix + step);
                float a = (float) Math.sin(mix * Math.PI / 2), b = (float) Math.cos(mix * Math.PI / 2) * ol;
                out[2 * i] = out[2 * i] * a + tmp[2 * i] * b;
                out[2 * i + 1] = out[2 * i + 1] * a + tmp[2 * i + 1] * b;
            }
            if (mix >= 1f) old = null;
        }
        float t = toneT, lT = (float) Math.pow(10, -9 * t / 20), hT = (float) Math.pow(10, 9 * t / 20);
        float vT = volT, k = 0.0005f, c = 1f - (float) Math.exp(-2 * Math.PI * 700 / RATE);
        for (int i = 0; i < frames; i++) {
            vol += (vT - vol) * k; lowG += (lT - lowG) * k; highG += (hT - highG) * k;
            for (int ch = 0; ch < 2; ch++) {
                float x = out[2 * i + ch];
                lp[ch] += (x - lp[ch]) * c;
                out[2 * i + ch] = limit((lp[ch] * lowG + (x - lp[ch]) * highG) * vol);
            }
        }
    }

    /** Clean up to 0.7, then bends smoothly and never passes 1. */
    static float limit(float x) {
        float a = Math.abs(x);
        if (a <= 0.7f) return x;
        float y = 0.7f + 0.3f * (float) Math.tanh((a - 0.7f) / 0.3f);
        return x < 0 ? -y : y;
    }

    static Sound create(int i) {
        switch (i) {
            case 0: return new White();
            case 1: return new Pink();
            case 2: return new Brown();
            case 3: return new Grey();
            case 4: return new Green();
            case 5: return new Fan();
            case 6: return new AirCon();
            case 7: return new Plane();
            case 8: return new Rain();
            case 9: return new Ocean();
            case 10: return new Stream();
            default: return new Wind();
        }
    }

    // ---- Building blocks ----

    static final class Rng {
        private long s = System.nanoTime() * 0x9E3779B97F4A7C15L | 1L;
        float next() {                              // -1..1
            s ^= s << 13; s ^= s >>> 7; s ^= s << 17;
            return (int) (s >>> 32) * 4.6566129e-10f;
        }
        float range(float a, float b) { return a + (b - a) * (next() * 0.5f + 0.5f); }
    }

    static final class PinkF {
        float a, b, c, d, e, f, g;
        float run(float w) {
            a = 0.99886f * a + w * 0.0555179f; b = 0.99332f * b + w * 0.0750759f;
            c = 0.96900f * c + w * 0.1538520f; d = 0.86650f * d + w * 0.3104856f;
            e = 0.55000f * e + w * 0.5329522f; f = -0.7616f * f - w * 0.0168980f;
            float o = a + b + c + d + e + f + g + w * 0.5362f;
            g = w * 0.115926f;
            return o * 0.2f;
        }
    }

    static final class BrownF {
        float y;
        float run(float w) { y = 0.9965f * y + 0.05f * w; return y; }
    }

    static final class Biquad {
        double b0, b1, b2, a1, a2, x1, x2, y1, y2;
        float run(float x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2 + 1e-20;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return (float) y;
        }
        private Biquad set(double B0, double B1, double B2, double A0, double A1, double A2) {
            b0 = B0 / A0; b1 = B1 / A0; b2 = B2 / A0; a1 = A1 / A0; a2 = A2 / A0; return this;
        }
        static Biquad low(double f, double q) {
            double w = 2 * Math.PI * f / RATE, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            return new Biquad().set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al);
        }
        static Biquad high(double f, double q) {
            double w = 2 * Math.PI * f / RATE, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            return new Biquad().set((1 + c) / 2, -1 - c, (1 + c) / 2, 1 + al, -2 * c, 1 - al);
        }
        static Biquad band(double f, double q) {
            double w = 2 * Math.PI * f / RATE, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            return new Biquad().set(al, 0, -al, 1 + al, -2 * c, 1 - al);
        }
        static Biquad peak(double f, double q, double db) {
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * f / RATE, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            return new Biquad().set(1 + al * A, -2 * c, 1 - al * A, 1 + al / A, -2 * c, 1 - al / A);
        }
        static Biquad lowShelf(double f, double db) {
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * f / RATE, c = Math.cos(w);
            double s = 2 * Math.sqrt(A) * Math.sin(w) / 2 * Math.sqrt(2);
            return new Biquad().set(A * (A + 1 - (A - 1) * c + s), 2 * A * (A - 1 - (A + 1) * c), A * (A + 1 - (A - 1) * c - s),
                    A + 1 + (A - 1) * c + s, -2 * (A - 1 + (A + 1) * c), A + 1 + (A - 1) * c - s);
        }
        static Biquad highShelf(double f, double db) {
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * f / RATE, c = Math.cos(w);
            double s = 2 * Math.sqrt(A) * Math.sin(w) / 2 * Math.sqrt(2);
            return new Biquad().set(A * (A + 1 + (A - 1) * c + s), -2 * A * (A - 1 + (A + 1) * c), A * (A + 1 + (A - 1) * c - s),
                    A + 1 - (A - 1) * c + s, 2 * (A - 1 - (A + 1) * c), A + 1 - (A - 1) * c - s);
        }
    }

    /** Filter whose frequency can move while it runs. */
    static final class Svf {
        float ic1, ic2, low, band;
        void run(float x, float g, float k) {
            float a1 = 1f / (1f + g * (g + k)), v3 = x - ic2;
            float v1 = a1 * ic1 + g * a1 * v3, v2 = ic2 + g * v1;
            ic1 = 2 * v1 - ic1; ic2 = 2 * v2 - ic2; low = v2; band = v1;
        }
        /** Close to tan(pi*hz/RATE) at the low frequencies used here, and cheap. */
        static float g2(float hz) { float x = (float) Math.PI * hz / RATE; return x + x * x * x / 3; }
    }

    /** Slow random drift between a and b: glides to a new random target every few seconds. */
    static final class Drift {
        final Rng r; final float a, b, minS, maxS; float from, to; int n, len;
        Drift(Rng r, float a, float b, float minS, float maxS) {
            this.r = r; this.a = a; this.b = b; this.minS = minS; this.maxS = maxS;
            from = to = r.range(a, b);
        }
        /** Moves on by the given number of samples. */
        float step(int samples) {
            n += samples;
            if (n >= len) { from = to; to = r.range(a, b); n = 0; len = (int) (r.range(minS, maxS) * RATE); }
            float p = (float) n / len;
            return from + (to - from) * p * p * (3 - 2 * p);
        }
    }

    abstract static class Sound {
        final Rng r = new Rng();
        float level = 1f;
        float l, rr;
        /** Produces one stereo sample in l and rr. */
        abstract void tick();
        void render(float[] o, int frames, float g) {
            for (int i = 0; i < frames; i++) { tick(); o[2 * i] += l * g; o[2 * i + 1] += rr * g; }
        }
    }

    // ---- Noise colours ----

    static final class White extends Sound {
        void tick() { l = r.next() * 0.3f; rr = r.next() * 0.3f; }
    }

    static final class Pink extends Sound {
        final PinkF a = new PinkF(), b = new PinkF();
        void tick() { l = a.run(r.next()); rr = b.run(r.next()); }
    }

    static final class Brown extends Sound {
        final BrownF a = new BrownF(), b = new BrownF();
        final Biquad ha = Biquad.high(22, 0.7), hb = Biquad.high(22, 0.7);
        void tick() { l = ha.run(a.run(r.next())); rr = hb.run(b.run(r.next())); }
    }

    /** White noise bent to follow the ear, so all pitches seem equally loud. */
    static final class Grey extends Sound {
        final Biquad[][] f = new Biquad[2][];
        Grey() {
            for (int c = 0; c < 2; c++) f[c] = new Biquad[]{Biquad.high(30, 0.7), Biquad.lowShelf(110, 17),
                    Biquad.lowShelf(400, 5), Biquad.peak(3300, 0.8, -6), Biquad.highShelf(9500, 6)};
        }
        void tick() {
            float x = r.next() * 0.1f, y = r.next() * 0.1f;
            for (int i = 0; i < 5; i++) { x = f[0][i].run(x); y = f[1][i].run(y); }
            l = x; rr = y;
        }
    }

    static final class Green extends Sound {
        final Biquad a = Biquad.band(500, 0.55), b = Biquad.band(500, 0.55), a2 = Biquad.low(1800, 0.6), b2 = Biquad.low(1800, 0.6);
        void tick() { l = a2.run(a.run(r.next())); rr = b2.run(b.run(r.next())); }
    }

    // ---- Machines ----

    static final class Fan extends Sound {
        final PinkF a = new PinkF(), b = new PinkF();
        final Biquad la = Biquad.low(1100, 0.6), lb = Biquad.low(1100, 0.6), pa = Biquad.peak(260, 1.1, 6), pb = Biquad.peak(260, 1.1, 6);
        final Biquad aa = Biquad.band(2600, 0.6), ab = Biquad.band(2600, 0.6);
        final Drift speed = new Drift(r, 21.6f, 22.4f, 4, 9);
        double ph; float hz = 22; int n;
        void tick() {
            if ((n++ & 255) == 0) hz = speed.step(256);
            ph += hz / RATE; if (ph >= 1) ph -= 1;
            double w = 2 * Math.PI * ph;
            float chop = 1f + 0.13f * (float) Math.sin(w), hum = 0.022f * (float) Math.sin(3 * w) + 0.03f * (float) Math.sin(5 * w + 1);
            float x = a.run(r.next()), y = b.run(r.next());
            l = (pa.run(la.run(x)) + 0.22f * aa.run(x)) * chop + hum;
            rr = (pb.run(lb.run(y)) + 0.22f * ab.run(y)) * chop + hum;
        }
    }

    static final class AirCon extends Sound {
        final BrownF a = new BrownF(), b = new BrownF();
        final PinkF c = new PinkF(), d = new PinkF();
        final Biquad ha = Biquad.high(45, 0.7), hb = Biquad.high(45, 0.7), va = Biquad.band(900, 0.45), vb = Biquad.band(900, 0.45);
        final Drift air = new Drift(r, 0.85f, 1.1f, 3, 8);
        double ph; float g = 1; int n;
        void tick() {
            if ((n++ & 255) == 0) g = air.step(256);
            ph += 60.0 / RATE; if (ph >= 1) ph -= 1;
            double w = 2 * Math.PI * ph;
            float hum = 0.018f * (float) Math.sin(w) + 0.035f * (float) Math.sin(2 * w) + 0.010f * (float) Math.sin(4 * w + 0.6);
            l = 0.55f * ha.run(a.run(r.next())) + 0.9f * g * va.run(c.run(r.next())) + hum;
            rr = 0.55f * hb.run(b.run(r.next())) + 0.9f * g * vb.run(d.run(r.next())) + hum;
        }
    }

    static final class Plane extends Sound {
        final BrownF a = new BrownF(), b = new BrownF();
        final PinkF c = new PinkF(), d = new PinkF();
        final Biquad ha = Biquad.high(40, 0.7), hb = Biquad.high(40, 0.7), pa = Biquad.peak(110, 1.2, 7), pb = Biquad.peak(110, 1.2, 7);
        final Biquad ca = Biquad.low(2400, 0.5), cb = Biquad.low(2400, 0.5);
        double p1, p2;
        void tick() {
            p1 += 87.0 / RATE; if (p1 >= 1) p1 -= 1;
            p2 += 87.23 / RATE; if (p2 >= 1) p2 -= 1;       // two engines slightly apart: slow throb
            float e = 0.02f * (float) (Math.sin(2 * Math.PI * p1) + Math.sin(2 * Math.PI * p2));
            l = 0.6f * pa.run(ha.run(a.run(r.next()))) + 0.35f * ca.run(c.run(r.next())) + e;
            rr = 0.6f * pb.run(hb.run(b.run(r.next()))) + 0.35f * cb.run(d.run(r.next())) + e;
        }
    }

    // ---- Nature ----

    /** Short ringing tones used for raindrops and water bubbles. */
    static final class Drops {
        final int n; final double[] re, im, cr, ci, rise; final float[] pl, pr, on; int next;
        Drops(int n) { this.n = n; re = new double[n]; im = new double[n]; cr = new double[n]; ci = new double[n]; rise = new double[n]; pl = new float[n]; pr = new float[n]; on = new float[n]; }
        void add(float hz, float decaySec, float amp, float pan, float risePerSec) {
            int i = next; next = (next + 1) % n;
            double w = 2 * Math.PI * hz / RATE, k = Math.exp(-1 / (decaySec * RATE));
            cr[i] = Math.cos(w) * k; ci[i] = Math.sin(w) * k;
            re[i] = amp; im[i] = 0; rise[i] = w * risePerSec / RATE;
            pl[i] = (float) Math.sqrt(0.5 - pan * 0.5); pr[i] = (float) Math.sqrt(0.5 + pan * 0.5); on[i] = 1;
        }
        float l, r;
        void tick() {
            l = r = 0;
            for (int i = 0; i < n; i++) {
                if (on[i] == 0) continue;
                double c = cr[i], s = ci[i], x = re[i] * c - im[i] * s, y = re[i] * s + im[i] * c;
                re[i] = x; im[i] = y;
                if (rise[i] != 0) { double d = rise[i]; cr[i] = c - s * d; ci[i] = s + c * d; double m = 1 - 0.5 * d * d; cr[i] *= m; ci[i] *= m; }
                l += (float) y * pl[i]; r += (float) y * pr[i];
                if (x * x + y * y < 1e-9) on[i] = 0;
            }
        }
    }

    static final class Rain extends Sound {
        final PinkF a = new PinkF(), b = new PinkF();
        final Biquad ha = Biquad.high(350, 0.6), hb = Biquad.high(350, 0.6), sa = Biquad.highShelf(3000, 5), sb = Biquad.highShelf(3000, 5);
        final BrownF c = new BrownF(), d = new BrownF();
        final Drift heavy = new Drift(r, 0.8f, 1.15f, 5, 14);
        final Drops drops = new Drops(40);
        float g = 1; int n;
        void tick() {
            if ((n++ & 255) == 0) g = heavy.step(256);
            float p = r.next() * 0.5f + 0.5f;
            if (p < 170f * g / RATE) {
                float q = r.range(0, 1), amp = 0.03f + 0.16f * q * q * q * q;
                drops.add(r.range(900, 5200), r.range(0.0015f, 0.006f), amp, r.range(-0.9f, 0.9f), 0);
            }
            drops.tick();
            l = 0.75f * g * sa.run(ha.run(a.run(r.next()))) + 0.10f * c.run(r.next()) + drops.l;
            rr = 0.75f * g * sb.run(hb.run(b.run(r.next()))) + 0.10f * d.run(r.next()) + drops.r;
        }
    }

    static final class Ocean extends Sound {
        final PinkF a = new PinkF(), b = new PinkF();
        final BrownF c = new BrownF(), d = new BrownF();
        final Svf fa = new Svf(), fb = new Svf();
        final float[] t = new float[3], len = new float[3], size = new float[3], pan = new float[3];
        float wait, gl, gr, tl, trr, cut = 400, cutT = 400; int n, slot;
        Ocean() {
            for (int i = 0; i < 3; i++) t[i] = 2;            // 2 = idle
            start(0.12f); wait = 7f;
        }
        void start(float at) {
            t[slot] = at; len[slot] = r.range(11, 16); size[slot] = r.range(0.7f, 1f); pan[slot] = r.range(-0.3f, 0.3f);
            slot = (slot + 1) % 3;
        }
        void tick() {
            if ((n++ & 63) == 0) {
                float dt = 64f / RATE;
                wait -= dt;
                if (wait <= 0) { start(0); wait = r.range(7.5f, 11.5f); }
                tl = trr = 0; float bright = 0;
                for (int i = 0; i < 3; i++) {
                    if (t[i] >= 1) continue;
                    t[i] += dt / len[i];
                    float x = Math.min(1, t[i]), e;
                    if (x < 0.36f) { float u = x / 0.36f; e = u * u * (3 - 2 * u); e *= e; }   // swell builds
                    else { float u = (x - 0.36f) / 0.64f; e = (1 - u) * (1 - u) * (float) Math.exp(-1.2 * u); }  // washes back
                    e *= size[i];
                    tl += e * (1 - pan[i]); trr += e * (1 + pan[i]); bright = Math.max(bright, e);
                }
                cutT = 350 + 4200 * bright;
                cut += (cutT - cut) * 0.05f;
            }
            gl += (tl - gl) * 0.0008f; gr += (trr - gr) * 0.0008f;
            float g = Svf.g2(cut);
            fa.run(a.run(r.next()), g, 1.4f); fb.run(b.run(r.next()), g, 1.4f);
            l = fa.low * (0.12f + gl) + c.run(r.next()) * (0.10f + 0.16f * gl);
            rr = fb.low * (0.12f + gr) + d.run(r.next()) * (0.10f + 0.16f * gr);
        }
    }

    static final class Stream extends Sound {
        final PinkF a = new PinkF(), b = new PinkF();
        final Biquad ba = Biquad.band(1100, 0.5), bb = Biquad.band(1100, 0.5), la = Biquad.low(3800, 0.6), lb = Biquad.low(3800, 0.6);
        final Drift flow = new Drift(r, 0.5f, 1.4f, 0.4f, 1.8f);
        final Drops bub = new Drops(48);
        float g = 1; int n;
        void tick() {
            if ((n++ & 255) == 0) g = flow.step(256);
            if (r.next() * 0.5f + 0.5f < 75f * g / RATE) {
                float q = r.range(0, 1), hz = 380 + 1500 * q * q;
                bub.add(hz, r.range(0.008f, 0.03f), r.range(0.015f, 0.075f), r.range(-0.8f, 0.8f), r.range(1f, 9f));
            }
            bub.tick();
            l = 0.55f * la.run(ba.run(a.run(r.next()))) * (0.85f + 0.15f * g) + bub.l;
            rr = 0.55f * lb.run(bb.run(b.run(r.next()))) * (0.85f + 0.15f * g) + bub.r;
        }
    }

    static final class Wind extends Sound {
        final PinkF a = new PinkF(), b = new PinkF();
        final BrownF c = new BrownF(), d = new BrownF();
        final Svf fa = new Svf(), fb = new Svf();
        final Drift gust = new Drift(r, 0.15f, 1f, 2.5f, 7f), side = new Drift(r, -0.25f, 0.25f, 3, 8);
        float v = 0.5f, vT = 0.5f, p; int n;
        void tick() {
            if ((n++ & 63) == 0) { vT = gust.step(64); p = side.step(64); }
            v += (vT - v) * 0.0005f;
            float g = Svf.g2(220 + 480 * v), amp = 0.18f + 0.95f * v * v;
            fa.run(a.run(r.next()), g, 0.7f); fb.run(b.run(r.next()), g * 1.06f, 0.7f);
            l = fa.band * amp * (1 - p) + 0.16f * c.run(r.next()) * (0.5f + v);
            rr = fb.band * amp * (1 + p) + 0.16f * d.run(r.next()) * (0.5f + v);
        }
    }
}
