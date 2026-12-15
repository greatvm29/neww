package com.musicconverter.app.core;

/**
 * Real-time audio processing on interleaved 16-bit PCM: preamp, graphic EQ, parametric EQ,
 * bass / treble shelves, stereo balance and a look-free peak limiter. Pure Java so it is
 * unit-tested off-device; the Android side only feeds it the player's PCM.
 *
 * Filters are RBJ-cookbook biquads (peaking / low shelf / high shelf), run in double precision.
 */
public final class DspChain {

    /** Graphic EQ centre frequencies (Hz) for the 10-band layout. */
    public static final float[] GRAPHIC_10 = {31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f};
    /** Graphic EQ centre frequencies (Hz) for the 5-band layout. */
    public static final float[] GRAPHIC_5 = {60f, 230f, 910f, 3600f, 14000f};
    /** Graphic EQ centre frequencies (Hz) for the 15-band layout. */
    public static final float[] GRAPHIC_15 = {25f, 40f, 63f, 100f, 160f, 250f, 400f, 630f, 1000f, 1600f, 2500f, 4000f, 6300f, 10000f, 16000f};
    public static final int MAX_PARAMETRIC = 16;
    public static final float MAX_GAIN_DB = 15f;

    /** One parametric band. */
    public static final class Band {
        public boolean enabled = true;
        public float freqHz = 1000f;
        public float gainDb = 0f;
        public float q = 1.0f;
        public Band() {}
        public Band(float freqHz, float gainDb, float q) {
            this.freqHz = freqHz; this.gainDb = gainDb; this.q = q;
        }
    }

    /** Everything the chain needs; immutable snapshot semantics (the chain copies what it reads). */
    public static final class Params {
        public boolean enabled = true;
        public float preampDb = 0f;
        /** Graphic EQ centre frequencies; null/empty = graphic EQ off. */
        public float[] graphicHz = new float[0];
        public float[] graphicGainDb = new float[0];
        public boolean graphicEnabled = true;
        public Band[] parametric = new Band[0];
        public boolean parametricEnabled = true;
        public float bassDb = 0f;
        public float trebleDb = 0f;
        /** -1 (left only) .. 0 (centre) .. +1 (right only). */
        public float balance = 0f;
        public boolean limiter = true;
        /** Limiter ceiling in dBFS (negative). */
        public float limiterCeilingDb = -1f;
    }

    // ---- biquad -------------------------------------------------------------------------

    static final class Biquad {
        double b0 = 1, b1, b2, a1, a2;
        double x1, x2, y1, y2;
        boolean identity = true;

        double process(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return y;
        }

        void reset() { x1 = x2 = y1 = y2 = 0; }

        private void set(double nb0, double nb1, double nb2, double a0, double na1, double na2) {
            b0 = nb0 / a0; b1 = nb1 / a0; b2 = nb2 / a0; a1 = na1 / a0; a2 = na2 / a0;
            identity = false;
        }

        void setIdentity() { b0 = 1; b1 = b2 = a1 = a2 = 0; identity = true; }

        void peaking(double fs, double f, double gainDb, double q) {
            if (Math.abs(gainDb) < 0.01 || f <= 0 || f >= fs / 2) { setIdentity(); return; }
            double a = Math.pow(10, gainDb / 40.0);
            double w = 2 * Math.PI * f / fs;
            double alpha = Math.sin(w) / (2 * Math.max(q, 0.05));
            double cw = Math.cos(w);
            set(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a);
        }

        void lowShelf(double fs, double f, double gainDb) {
            if (Math.abs(gainDb) < 0.01 || f >= fs / 2) { setIdentity(); return; }
            double a = Math.pow(10, gainDb / 40.0);
            double w = 2 * Math.PI * f / fs;
            double cw = Math.cos(w), sw = Math.sin(w);
            double alpha = sw / 2 * Math.sqrt(2.0); // shelf slope S = 1
            double sq = 2 * Math.sqrt(a) * alpha;
            set(a * ((a + 1) - (a - 1) * cw + sq),
                2 * a * ((a - 1) - (a + 1) * cw),
                a * ((a + 1) - (a - 1) * cw - sq),
                (a + 1) + (a - 1) * cw + sq,
                -2 * ((a - 1) + (a + 1) * cw),
                (a + 1) + (a - 1) * cw - sq);
        }

        void highShelf(double fs, double f, double gainDb) {
            if (Math.abs(gainDb) < 0.01 || f >= fs / 2) { setIdentity(); return; }
            double a = Math.pow(10, gainDb / 40.0);
            double w = 2 * Math.PI * f / fs;
            double cw = Math.cos(w), sw = Math.sin(w);
            double alpha = sw / 2 * Math.sqrt(2.0);
            double sq = 2 * Math.sqrt(a) * alpha;
            set(a * ((a + 1) + (a - 1) * cw + sq),
                -2 * a * ((a - 1) + (a + 1) * cw),
                a * ((a + 1) + (a - 1) * cw - sq),
                (a + 1) - (a - 1) * cw + sq,
                2 * ((a - 1) - (a + 1) * cw),
                (a + 1) - (a - 1) * cw - sq);
        }

        /** Magnitude response in dB at frequency f. */
        double magnitudeDb(double fs, double f) {
            double w = 2 * Math.PI * f / fs;
            double c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
            double nr = b0 + b1 * c1 + b2 * c2, ni = -(b1 * s1 + b2 * s2);
            double dr = 1 + a1 * c1 + a2 * c2, di = -(a1 * s1 + a2 * s2);
            double num = nr * nr + ni * ni, den = dr * dr + di * di;
            return 10 * Math.log10(Math.max(num, 1e-30) / Math.max(den, 1e-30));
        }
    }

    // ---- state --------------------------------------------------------------------------

    private final int channels;
    private final double fs;
    private final java.util.ArrayList<Biquad[]> stages = new java.util.ArrayList<Biquad[]>(); // [channel] per stage
    private double preampLin = 1.0;
    private double gainL = 1.0, gainR = 1.0;
    private boolean limiter;
    private double ceiling = 0.89;
    private double envelope = 1.0; // current limiter gain
    private boolean enabled;

    public DspChain(int sampleRate, int channels) {
        this.fs = sampleRate;
        this.channels = Math.max(1, channels);
    }

    public static double dbToLin(double db) { return Math.pow(10.0, db / 20.0); }

    /** Rebuilds all filters from [p]. Safe to call between buffers. */
    public void configure(Params p) {
        stages.clear();
        enabled = p.enabled;
        preampLin = dbToLin(clamp(p.preampDb, -24f, 24f));
        limiter = p.limiter;
        ceiling = dbToLin(clamp(p.limiterCeilingDb, -12f, 0f));
        double bal = clamp(p.balance, -1f, 1f);
        gainL = bal > 0 ? 1.0 - bal : 1.0;
        gainR = bal < 0 ? 1.0 + bal : 1.0;

        if (p.graphicEnabled && p.graphicHz != null) {
            for (int i = 0; i < p.graphicHz.length && i < p.graphicGainDb.length; i++) {
                float g = clamp(p.graphicGainDb[i], -MAX_GAIN_DB, MAX_GAIN_DB);
                if (Math.abs(g) < 0.01f) continue;
                // Octave-ish bands: Q chosen from spacing so neighbours overlap smoothly.
                double q = graphicQ(p.graphicHz, i);
                addStage(Kind.PEAK, p.graphicHz[i], g, q);
            }
        }
        if (p.parametricEnabled && p.parametric != null) {
            for (int i = 0; i < p.parametric.length && i < MAX_PARAMETRIC; i++) {
                Band b = p.parametric[i];
                if (b == null || !b.enabled || Math.abs(b.gainDb) < 0.01f) continue;
                addStage(Kind.PEAK, clamp(b.freqHz, 20f, 20000f), clamp(b.gainDb, -MAX_GAIN_DB, MAX_GAIN_DB), clamp(b.q, 0.1f, 18f));
            }
        }
        if (Math.abs(p.bassDb) >= 0.01f) addStage(Kind.LOW, 110f, clamp(p.bassDb, -MAX_GAIN_DB, MAX_GAIN_DB), 0.707);
        if (Math.abs(p.trebleDb) >= 0.01f) addStage(Kind.HIGH, 8000f, clamp(p.trebleDb, -MAX_GAIN_DB, MAX_GAIN_DB), 0.707);
    }

    private static double graphicQ(float[] hz, int i) {
        // Bandwidth in octaves from neighbour spacing -> Q = sqrt(2^bw) / (2^bw - 1).
        double bw = 1.0;
        if (hz.length > 1) {
            int a = Math.max(0, i - 1), b = Math.min(hz.length - 1, i + 1);
            bw = Math.log(hz[b] / hz[a]) / Math.log(2.0) / Math.max(1, (b - a));
        }
        bw = Math.max(0.25, bw * 0.7); // narrower than spacing: cascaded neighbours add up, this keeps a flat boost near its set value
        double p = Math.pow(2.0, bw);
        return Math.sqrt(p) / (p - 1.0);
    }

    private enum Kind { PEAK, LOW, HIGH }

    private void addStage(Kind kind, double f, double gainDb, double q) {
        Biquad[] perChannel = new Biquad[channels];
        for (int c = 0; c < channels; c++) {
            Biquad bq = new Biquad();
            if (kind == Kind.PEAK) bq.peaking(fs, f, gainDb, q);
            else if (kind == Kind.LOW) bq.lowShelf(fs, f, gainDb);
            else bq.highShelf(fs, f, gainDb);
            perChannel[c] = bq;
        }
        stages.add(perChannel);
    }

    /** Combined EQ magnitude response (dB) at [hz]; used to draw the response curve. */
    public double responseDb(double hz) {
        double sum = 0;
        for (Biquad[] st : stages) sum += st[0].magnitudeDb(fs, hz);
        return sum;
    }

    public void reset() {
        for (Biquad[] st : stages) for (Biquad b : st) b.reset();
        envelope = 1.0;
    }

    /** True when processing would leave the signal untouched (so the caller can skip it). */
    public boolean isBypass() {
        if (!enabled) return true;
        return stages.isEmpty() && Math.abs(preampLin - 1.0) < 1e-6 && gainL == 1.0 && gainR == 1.0 && !limiter;
    }

    /**
     * Processes [frames] interleaved 16-bit frames in place, starting at sample index [offset].
     * Returns the peak output level reached (0..1) for metering. The limiter reacts instantly
     * to overs and releases over roughly 80 ms, so output never exceeds the ceiling.
     */
    public float process(short[] data, int offset, int frames) {
        if (isBypass()) return 0f;
        double peak = 0;
        double release = 1.0 - Math.exp(-1.0 / (0.08 * fs));
        double[] frame = new double[channels];
        int idx = offset;
        for (int f = 0; f < frames; f++) {
            double framePeak = 0;
            for (int c = 0; c < channels; c++) {
                double x = data[idx + c] / 32768.0 * preampLin;
                for (int s = 0; s < stages.size(); s++) {
                    Biquad bq = stages.get(s)[c];
                    if (!bq.identity) x = bq.process(x);
                }
                if (channels == 2) x *= (c == 0 ? gainL : gainR);
                frame[c] = x;
                double ax = Math.abs(x);
                if (ax > framePeak) framePeak = ax;
            }
            if (limiter) {
                double target = framePeak > ceiling ? ceiling / framePeak : 1.0;
                if (target < envelope) envelope = target; // instant attack
                else envelope += (1.0 - envelope) * release;
                // Envelope may still be recovering while the new frame is louder: keep it safe.
                if (framePeak * envelope > ceiling) envelope = ceiling / framePeak;
            } else {
                envelope = 1.0;
            }
            for (int c = 0; c < channels; c++) {
                double y = frame[c] * envelope;
                data[idx + c] = toShort(y);
                double ay = Math.abs(y);
                if (ay > peak) peak = ay;
            }
            idx += channels;
        }
        return (float) Math.min(1.0, peak);
    }

    private static short toShort(double x) {
        double v = x * 32768.0;
        if (v > 32767.0) v = 32767.0;
        if (v < -32768.0) v = -32768.0;
        return (short) Math.round(v);
    }

    private static float clamp(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
