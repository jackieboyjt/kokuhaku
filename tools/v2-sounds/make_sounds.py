"""
The v2 horror sound pack, made from nothing.

Every sound is synthesised here with numpy (oscillators, noise, FFT filters,
convolution reverb) and finished through ffmpeg: some recipes run an ffmpeg
filter chain (aecho, highpass, lowpass, acompressor...), and every file is
encoded by ffmpeg to mono Ogg Vorbis, 44.1 kHz, -q:a 5. Nothing is sampled.

    python tools/v2-sounds/make_sounds.py            # make them all
    python tools/v2-sounds/make_sounds.py sting_slam # just one (or a few)

Output: src/main/resources/assets/kokuhaku/sounds/v2/<name>.ogg
Seeds are fixed, so the same recipe always gives the same file.

Mixing: one-shots are peak-normalised to about -3 dBFS (quieter for the
menu sounds and the tinnitus), every one-shot gets a short fade in and out so
nothing clicks, and the drones and the static loop are built on a circular
timeline (every oscillator and LFO completes whole cycles in the loop, and
filtering and reverb are circular), so they loop with no seam at all.
"""
import os
import subprocess
import sys

import numpy as np

SR = 44100
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
OUT = os.path.join(ROOT, "src", "main", "resources", "assets", "kokuhaku", "sounds", "v2")
TAU = 2 * np.pi


# ----------------------------------------------------------------------------
# Building blocks
# ----------------------------------------------------------------------------

def tt(dur):
    return np.arange(int(round(dur * SR))) / SR


def silence(dur):
    return np.zeros(int(round(dur * SR)))


def rng(seed):
    return np.random.default_rng(seed)


def white(n, r):
    return r.standard_normal(n)


def shape(x, gain):
    """Zero-phase (circular) FFT filter: gain(freqs) -> magnitude per bin."""
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    return np.fft.irfft(X * gain(f), len(x))


def _lp(f, fc, n=2):
    return 1 / np.sqrt(1 + (f / fc) ** (2 * n))


def _hp(f, fc, n=2):
    with np.errstate(divide="ignore"):
        g = 1 / np.sqrt(1 + (fc / np.maximum(f, 1e-3)) ** (2 * n))
    return g


def lp(x, fc, n=2):
    return shape(x, lambda f: _lp(f, fc, n))


def hp(x, fc, n=2):
    return shape(x, lambda f: _hp(f, fc, n))


def bp(x, lo, hi, n=2):
    return shape(x, lambda f: _hp(f, lo, n) * _lp(f, hi, n))


def peaks(f, centres, widths, amps, floor=0.0):
    g = np.full_like(f, floor)
    for c, w, a in zip(centres, widths, amps):
        g += a * np.exp(-0.5 * ((f - c) / w) ** 2)
    return g


def pink(n, r):
    return norm(shape(white(n, r), lambda f: 1 / np.sqrt(np.maximum(f, 20))))


def brown(n, r):
    return norm(shape(white(n, r), lambda f: 1 / np.maximum(f, 15)))


def norm(x, peak=1.0):
    m = np.max(np.abs(x))
    return x * (peak / m) if m > 0 else x


def rms(x):
    return float(np.sqrt(np.mean(x ** 2)))


def sat(x, drive=2.0):
    return np.tanh(drive * x) / np.tanh(drive)


def decay(t, tau):
    return np.exp(-np.maximum(t, 0) / tau) * (t >= 0)


def ar(t, a, tau):
    """Linear attack, exponential decay."""
    e = np.where(t < a, t / max(a, 1e-6), np.exp(-np.maximum(t - a, 0) / tau))
    return e * (t >= 0)


def fade_env(n, fin, fout):
    e = np.ones(n)
    a, b = int(fin * SR), int(fout * SR)
    if a > 0:
        e[:a] = 0.5 - 0.5 * np.cos(np.linspace(0, np.pi, a))
    if b > 0:
        e[-b:] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, b))
    return e


def place(buf, x, at):
    i = int(round(at * SR))
    if i >= len(buf):
        return buf
    j = min(len(buf), i + len(x))
    buf[i:j] += x[: j - i]
    return buf


def phase_of(freq):
    """Freq may be a scalar or an array over time; returns the running phase."""
    return TAU * np.cumsum(freq) / SR


def saw(freq, n=None, bright=6000.0, maxf=16000.0, tilt=1.0):
    """Additive band-limited saw. freq: array over time (or scalar with n)."""
    if np.isscalar(freq):
        freq = np.full(n, float(freq))
    ph = phase_of(freq)
    lo = max(float(np.min(freq)), 20.0)
    out = np.zeros_like(freq)
    for k in range(1, int(maxf / lo) + 1):
        a = (1 / k ** tilt) * np.exp(-k * freq / bright) * np.clip((maxf - k * freq) / 1500, 0, 1)
        if np.max(a) < 1e-4:
            break
        out += a * np.sin(k * ph)
    return out


def ir(rt60, r, length=None, damp=5000.0, predelay=0.01):
    length = length or rt60 * 1.1
    t = tt(length)
    h = white(len(t), r) * np.exp(-6.91 * t / rt60)
    # High frequencies die faster: blend a dark copy in as the tail grows.
    dark = lp(h, damp * 0.35, 1)
    mixw = np.clip(t / rt60, 0, 1)
    h = h * (1 - mixw) + dark * mixw * 1.6
    h = lp(h, damp, 1)
    h = np.concatenate([np.zeros(int(predelay * SR)), h])
    return h / np.sqrt(np.sum(h ** 2))


def reverb(x, rt60=1.5, mix=0.3, seed=7, damp=5000.0, predelay=0.012, circular=False):
    h = ir(rt60, rng(seed), damp=damp, predelay=predelay)
    if circular:
        H = np.fft.rfft(np.pad(h, (0, max(0, len(x) - len(h))))[: len(x)])
        wet = np.fft.irfft(np.fft.rfft(x) * H, len(x))
    else:
        n = len(x) + len(h)
        nfft = 1 << (n - 1).bit_length()
        wet = np.fft.irfft(np.fft.rfft(x, nfft) * np.fft.rfft(h, nfft), nfft)[: len(x)]
    return x * (1 - mix) + wet * mix


def stft_filter(x, gain_at, n=2048, hop=512):
    """Time-varying filter: gain_at(t_seconds, freqs) -> gains for each frame."""
    w = np.hanning(n + 1)[:-1]
    pad = np.concatenate([np.zeros(n), x, np.zeros(n)])
    out = np.zeros_like(pad)
    wsum = np.zeros_like(pad)
    f = np.fft.rfftfreq(n, 1 / SR)
    for s in range(0, len(pad) - n, hop):
        fr = pad[s:s + n] * w
        tc = (s + n / 2 - n) / SR
        y = np.fft.irfft(np.fft.rfft(fr) * gain_at(tc, f), n) * w
        out[s:s + n] += y
        wsum[s:s + n] += w ** 2
    out = out / np.maximum(wsum, 1e-3)
    return out[n:n + len(x)]


def modal(freqs, decays, amps, dur):
    t = tt(dur)
    h = np.zeros_like(t)
    for f, d, a in zip(freqs, decays, amps):
        h += a * np.sin(TAU * f * t) * np.exp(-t / d)
    return h


def conv(x, h):
    n = len(x) + len(h)
    nfft = 1 << (n - 1).bit_length()
    return np.fft.irfft(np.fft.rfft(x, nfft) * np.fft.rfft(h, nfft), nfft)[: len(x)]


def cents(c):
    return 2 ** (c / 1200)


def midi(m):
    return 440.0 * 2 ** ((m - 69) / 12)


# ----------------------------------------------------------------------------
# Stings
# ----------------------------------------------------------------------------

def sting_slam():
    """Noise burst + falling sub boom + a brass-and-strings cluster in minor
    seconds and a tritone + an inharmonic metal strike, in a big hall."""
    r = rng(101)
    d = 5.0
    t = tt(d)
    n = len(t)
    # Sub boom: a sine falling from 62 Hz to 31 Hz, saturated so it has weight on small speakers.
    f = 31 + 31 * np.exp(-t / 0.18)
    boom = sat(np.sin(phase_of(f)) * ar(t, 0.004, 1.1) * 1.4, 1.6)
    # Burst: a slap of noise, bright for an instant, then dark.
    burst = white(n, r)
    burst = lp(burst, 7000) * ar(t, 0.002, 0.05) + lp(burst, 900) * ar(t, 0.003, 0.35)
    # Cluster: low brass (A1, Bb1, Eb2) and strings (A3, Bb3, E4, F4) with detuned pairs.
    cluster = np.zeros(n)
    for m, a, br in [(33, 0.55, 900), (34, 0.5, 900), (39, 0.45, 1100),
                     (57, 0.30, 2400), (58, 0.30, 2400), (64, 0.25, 3000), (65, 0.25, 3000), (70, 0.12, 3500)]:
        for dc in (-9, 7):
            fr = midi(m) * cents(dc) * (1 + 0.002 * np.sin(TAU * 5.3 * t + r.random() * 6))
            cluster += a * saw(fr, bright=br, maxf=12000) * ar(t, 0.008, 1.6 + r.random())
    cluster = lp(cluster, 5000)
    # Metal: a struck plate, inharmonic, short.
    metal = modal([187, 431, 788, 1243, 1719, 2410, 3355], [0.9, 0.7, 0.5, 0.4, 0.3, 0.2, 0.12],
                  [1, 0.8, 0.6, 0.5, 0.35, 0.25, 0.2], d)
    x = 1.0 * boom + 0.55 * norm(burst) + 0.75 * norm(cluster) + 0.22 * norm(metal)
    x = reverb(x, 2.8, 0.38, seed=11, damp=4500)
    return finish(x, fout=0.4)


def sting_screech():
    """Three violins bowed hard near the bridge, a semitone and a tritone apart,
    gliding up with a widening vibrato, then cut off."""
    r = rng(102)
    d = 4.2
    t = tt(d)
    n = len(t)
    rise = np.clip(t / 2.8, 0, 1)
    base = 640 * 2 ** (1.25 * rise ** 1.4)
    vib_depth = 0.002 + 0.018 * rise
    x = np.zeros(n)
    for ratio, a, ph in [(1.0, 1.0, 0.0), (cents(103), 0.8, 1.7), (cents(611), 0.6, 3.1)]:
        vib = 1 + vib_depth * np.sin(TAU * 6.3 * t + ph) + 0.004 * np.sin(TAU * 13.1 * t + ph * 2)
        x += a * saw(base * ratio * vib, bright=9000, maxf=15000, tilt=0.9)
    # Bow: rosin noise riding on the tone.
    bow = bp(white(n, r), 2500, 9000) * (0.6 + 0.4 * np.abs(np.sin(TAU * 7 * t)))
    x = norm(x) + 0.12 * norm(bow)
    # Violin body and the bridge hill.
    x = shape(x, lambda f: peaks(f, [290, 470, 1050, 2900, 3600], [60, 90, 250, 350, 500],
                                 [0.8, 0.6, 0.5, 1.0, 0.9], floor=0.25) * _hp(f, 180))
    env = np.clip(t / 0.35, 0, 1) ** 2 * (0.45 + 0.55 * rise) * (t < 3.0)
    env *= fade_env(n, 0, 0) * np.where(t < 2.92, 1, np.clip((3.0 - t) / 0.08, 0, 1))
    x = x * env
    x = reverb(x, 2.4, 0.32, seed=12, damp=6000)
    return finish(sat(norm(x) * 1.2, 1.3), fout=0.3)


def _stab(t, r, notes, tau=0.32, sub=True):
    x = np.zeros(len(t))
    for m, a in notes:
        for dc in (-6, 5):
            fr = midi(m) * cents(dc)
            x += a * saw(fr, len(t), bright=7000, maxf=14000) * ar(t, 0.006, tau)
    x = shape(x, lambda f: peaks(f, [300, 1100, 3000], [100, 300, 600], [0.6, 0.6, 1.0], 0.35))
    x = norm(x)
    x += 0.35 * norm(hp(white(len(t), r), 3000)) * ar(t, 0.001, 0.03)
    if sub:
        x += 0.8 * np.sin(phase_of(40 + 50 * np.exp(-t / 0.05))) * ar(t, 0.003, 0.25)
    return x


def sting_short():
    """A quick stab: high strings a semitone apart, a low thump, a click."""
    r = rng(103)
    t = tt(1.8)
    x = _stab(t, r, [(84, 1.0), (85, 0.9), (78, 0.5), (60, 0.4), (61, 0.4)])
    x = reverb(x, 1.6, 0.3, seed=13)
    return finish(x, fout=0.3)


def sting_reverse():
    """A cluster with a long tail, played backwards into a slam."""
    r = rng(104)
    # The thing to reverse: cluster plus cymbal-wash, with lots of reverb.
    t = tt(4.0)
    src = _stab(t, r, [(57, 0.6), (58, 0.6), (64, 0.5), (69, 0.4), (70, 0.4)], tau=1.2, sub=False)
    wash = bp(white(len(t), r), 3000, 12000) * ar(t, 0.002, 1.0)
    src = reverb(norm(src) + 0.35 * norm(wash), 3.5, 0.65, seed=14)
    swell = src[::-1][int(0.7 * SR):]  # about 3.3 s of rise
    swell = swell * np.linspace(0.3, 1, len(swell)) ** 1.5
    hit_t = tt(3.0)
    hit = _stab(hit_t, r, [(45, 0.7), (46, 0.6), (81, 0.5), (82, 0.5), (75, 0.4)], tau=0.6)
    hit += 0.6 * norm(lp(white(len(hit_t), r), 1500)) * ar(hit_t, 0.002, 0.25)
    hit = reverb(hit, 2.2, 0.35, seed=15)
    lead = len(swell) / SR
    x = np.zeros(len(swell) + len(hit_t))
    place(x, 0.85 * norm(swell), 0)
    x[len(swell) - int(0.015 * SR):len(swell)] *= np.linspace(1, 0, int(0.015 * SR))  # the suck before the hit
    place(x, norm(hit), lead)
    return finish(x, fin=0.3, fout=0.4)


# ----------------------------------------------------------------------------
# Body
# ----------------------------------------------------------------------------

def _heart(bpm, beats, gap, seed, rush=0.0):
    r = rng(seed)
    period = 60.0 / bpm
    d = beats * period + 1.0
    t = tt(d)
    x = np.zeros(len(t))
    for i in range(beats):
        at = i * period + 0.05 + r.uniform(-0.012, 0.012)
        s = 1.0 - 0.06 * (i % 2)
        lt = t - at
        lub = np.sin(phase_of(42 + 24 * np.exp(-np.maximum(lt, 0) / 0.03))) * ar(lt, 0.006, 0.08)
        dt = t - (at + gap)
        dub = np.sin(phase_of(55 + 25 * np.exp(-np.maximum(dt, 0) / 0.025))) * ar(dt, 0.005, 0.06)
        thud = lp(white(len(t), r), 160) * ar(lt, 0.004, 0.05)
        x += s * (lub + 0.62 * dub + 0.25 * norm(thud))
    x = sat(x * 1.3, 1.8)  # harmonics, so it reads on laptop speakers
    x = lp(x, 320, 2)
    if rush:
        # Blood in the ears: dark noise that surges with each beat.
        b = lp(brown(len(t), r), 260)
        surge = np.zeros(len(t))
        for i in range(beats):
            surge += ar(t - (i * period + 0.08), 0.06, 0.18)
        x = norm(x) + rush * norm(b) * (0.3 + surge)
    return finish(x, fout=0.5)


def heartbeat_slow():
    return _heart(54, 4, 0.30, 201)


def heartbeat_fast():
    return _heart(132, 8, 0.19, 202, rush=0.18)


def breath_close():
    """Three ragged breaths right by your ear: a shuddering in, a shaky out."""
    r = rng(301)
    plan = [(0.15, 1.15, 1.0), (2.6, 0.95, 0.9), (4.85, 1.25, 1.1)]
    d = 7.4
    t = tt(d)
    n = len(t)
    x = np.zeros(n)
    for start, inlen, outlen in plan:
        # Inhale: high, narrow, whistling a little through the teeth, shuddering.
        it = t - start
        env_in = np.clip(it / inlen, 0, 1) ** 0.7 * (it >= 0) * (it < inlen) * np.sin(np.pi * np.clip(it / inlen, 0, 1)) ** 0.6
        shud = 1 - 0.55 * (0.5 + 0.5 * np.sign(np.sin(TAU * (7.5 + r.random() * 2) * it + r.random() * 6))) * (it > inlen * 0.3)
        nin = white(n, r)
        nin = shape(nin, lambda f: peaks(f, [1700, 2600, 4200], [500, 300, 900], [0.8, 1.0, 0.5], 0.05) * _hp(f, 500))
        x += 0.75 * norm(nin) * env_in * lp(shud, 60)
        # Exhale: lower and wider, a mouth sound, with a catch of voice in the throat.
        et = t - (start + inlen + 0.08)
        env_out = (et >= 0) * np.where(et < 0.08, et / 0.08, np.exp(-(et - 0.08) / (outlen * 0.4))) * (et < outlen + 0.6)
        jit = 1 + 0.35 * lp(white(n, r), 18)
        nout = shape(white(n, r), lambda f: peaks(f, [650, 1150, 2400], [250, 350, 700], [1.0, 0.8, 0.3], 0.04) * _hp(f, 140))
        fry = np.zeros(n)
        k = start + inlen + 0.1
        while k < start + inlen + 0.1 + outlen * 0.5:
            place(fry, modal([110, 700, 1200], [0.004, 0.003, 0.002], [1, 0.4, 0.3], 0.02), k)
            k += 1 / (55 + r.random() * 25)
        x += norm(nout) * env_out * jit + 0.12 * norm(fry) * (env_out > 0.2)
    # Close to the mic: a touch of chest.
    x = shape(x, lambda f: 1 + 0.6 * np.exp(-0.5 * ((f - 260) / 120) ** 2))
    return finish(x, fin=0.05, fout=0.6)


VOWELS = {
    "a": (800, 1250, 2600), "i": (310, 2250, 3000), "u": (360, 1350, 2400),
    "e": (500, 1850, 2550), "o": (520, 900, 2450),
}


def _whisper_voice(seed, dur, rate=1.0, phrases=3):
    r = rng(seed)
    n = int(dur * SR)
    x = np.zeros(n)
    at = 0.15
    for _ in range(phrases):
        count = int(r.integers(3, 8))
        phrase_amp = r.uniform(0.6, 1.0)
        for s in range(count):
            # A consonant, maybe.
            c = r.random()
            if c < 0.3:
                cl = r.uniform(0.05, 0.12)
                seg = bp(white(int(cl * SR), r), 4200, 10000)
                seg *= fade_env(len(seg), cl * 0.4, cl * 0.5)
                place(x, 0.5 * phrase_amp * norm(seg), at)
                at += cl * 0.8
            elif c < 0.5:
                cl = r.uniform(0.06, 0.12)
                seg = shape(white(int(cl * SR), r), lambda f: peaks(f, [2900], [900], [1.0], 0.05) * _hp(f, 1500))
                seg *= fade_env(len(seg), cl * 0.4, cl * 0.5)
                place(x, 0.45 * phrase_amp * norm(seg), at)
                at += cl * 0.8
            elif c < 0.65:
                seg = hp(white(int(0.012 * SR), r), 1500) * np.exp(-tt(0.012) / 0.004)
                place(x, 0.5 * phrase_amp * norm(seg), at)
                at += 0.03
            # The vowel.
            v = VOWELS["aiueo"[int(r.integers(0, 5))]]
            vl = r.uniform(0.07, 0.2) / rate
            seg = shape(white(int(vl * SR) + 1, r),
                        lambda f: peaks(f, v, [90, 140, 220], [1.0, 0.7, 0.35], 0.02) * _hp(f, 200) * _lp(f, 7000))
            seg *= fade_env(len(seg), min(0.025, vl * 0.3), min(0.05, vl * 0.4))
            amp = phrase_amp * r.uniform(0.55, 1.0) * (1 - 0.35 * s / count)
            place(x, amp * norm(seg), at)
            at += vl * r.uniform(0.85, 1.05)
        at += r.uniform(0.18, 0.45)
        if at > dur - 0.6:
            break
    return x


def whisper(seed, dur, layers):
    x = np.zeros(int(dur * SR))
    for i, (gain, rate, rv) in enumerate(layers):
        v = _whisper_voice(seed * 10 + i, dur, rate)
        v = reverb(v, 0.5 + rv, 0.15 + rv * 0.5, seed=seed + i)
        x += gain * norm(v)
    x = hp(x, 160)
    return finish(x, fin=0.05, fout=0.35)


def whisper_1():
    return whisper(41, 3.6, [(1.0, 1.0, 0.0)])


def whisper_2():
    return whisper(42, 4.0, [(1.0, 0.85, 0.1)])


def whisper_3():
    # Two of them, one close and quick, one further off.
    return whisper(43, 4.4, [(1.0, 1.15, 0.0), (0.55, 0.8, 0.9)])


# ----------------------------------------------------------------------------
# Static
# ----------------------------------------------------------------------------

def _static(n, r, circular=True):
    t = np.arange(n) / SR
    s = white(n, r)
    s = s * (1 + 0.25 * np.sin(TAU * 60 * t))  # field buzz
    crack = np.zeros(n)
    for _ in range(int(n / SR * 35)):
        i = int(r.integers(0, n - 200))
        crack[i] += r.choice([-1, 1]) * r.uniform(2, 9)
    s = bp(s, 180, 8500, 2) + bp(crack, 400, 6000, 1)
    s += 0.02 * np.sin(TAU * 15734 * t)  # the set's line whine, barely there
    return s


def static_burst():
    r = rng(501)
    d = 1.3
    t = tt(d)
    s = _static(len(t), r)
    # Signal fighting through: a few bars of buzz and dropouts.
    gate = 0.65 + 0.35 * np.sign(np.sin(TAU * 9 * t + np.sin(TAU * 3 * t) * 2))
    buzz = sat(np.sin(TAU * 120 * t) * 2, 3) * 0.12 * (t > 0.3) * (t < 0.55)
    x = norm(s) * lp(gate, 200) + buzz
    x *= np.where(t < 0.02, t / 0.02, 1) * np.where(t > 1.0, np.exp(-(t - 1.0) / 0.08), 1)
    return finish(x, fin=0.003, fout=0.06)


def static_loop():
    r = rng(502)
    L = 8.0
    t = tt(L)
    s = _static(len(t), r)
    wav = 1 + 0.15 * np.sin(TAU * t / 4) + 0.08 * np.sin(TAU * 3 * t / 8)
    return finish_loop(norm(s) * wav)


# ----------------------------------------------------------------------------
# Drones: 16 s loops. Every frequency is a multiple of 1/16 Hz.
# ----------------------------------------------------------------------------

LOOP = 16.0


def q(f):
    """Snap a frequency onto the loop's grid so it repeats exactly."""
    return round(f * LOOP) / LOOP


def lfo(t, cycles, ph=0.0):
    return 0.5 + 0.5 * np.sin(TAU * cycles / LOOP * t + ph)


def drone_dread():
    r = rng(601)
    t = tt(LOOP)
    n = len(t)
    x = np.zeros(n)
    for f, a, c, ph in [(41.25, 1.0, 1, 0), (41.5, 0.9, 1, 2), (55.0, 0.55, 2, 1), (55.3125, 0.5, 2, 3),
                        (58.3125, 0.45, 3, 4), (82.5, 0.35, 1, 5), (82.875, 0.3, 3, 1)]:
        x += a * np.sin(TAU * q(f) * t + ph) * (0.55 + 0.45 * lfo(t, c, ph))
    x = sat(x * 0.6, 2.2)  # overtones, so the dread has a voice and not just a weight
    # A thin, sick whine high above it, swelling once a loop.
    whine = (np.sin(TAU * q(311.0) * t) + 0.8 * np.sin(TAU * q(311.75) * t) + 0.5 * np.sin(TAU * q(440.0) * t))
    whine *= lfo(t, 1, -1.6) ** 3
    rumble = lp(brown(n, r), 140) * (0.5 + 0.5 * lfo(t, 2, 0.4))
    air = bp(pink(n, r), 300, 2500) * lfo(t, 1, 1.0) ** 2
    x = norm(x) + 0.08 * norm(whine) + 0.45 * norm(rumble) + 0.05 * norm(air)
    x = reverb(x, 3.0, 0.35, seed=61, circular=True)
    return finish_loop(x)


def drone_school_night():
    r = rng(602)
    t = tt(LOOP)
    n = len(t)
    # A fluorescent tube somewhere down the corridor, never quite steady.
    hum = sum((1 / k ** 1.4) * np.sin(TAU * 100 * k * t + k) for k in range(1, 14))
    flick = 1 - 0.3 * lfo(t, 7, 0.3) ** 8 - 0.4 * lfo(t, 3, 2.0) ** 16
    hum = bp(hum, 90, 3000) * flick
    # Empty rooms: air that has nowhere to go.
    room = bp(pink(n, r), 120, 2200)
    # A pad that is almost a chord: A, C, E, and the E going flat.
    pad = np.zeros(n)
    for f, c in [(110.0, 1), (130.8125, 2), (164.8125, 1), (162.9375, 3)]:
        for dt in (0.0, 0.1875):
            pad += saw(np.full(n, q(f + dt)), bright=500, maxf=3000) * (0.4 + 0.6 * lfo(t, c, f))
    # Wind finding a gap in a window frame.
    whistle = np.sin(TAU * q(742.0) * t + 0.004 * 742 / 0.25 * np.sin(TAU * 0.25 * t)) * lfo(t, 1, 0.7) ** 6
    x = 0.25 * norm(hum) + 0.35 * norm(room) + 0.55 * norm(pad) + 0.05 * norm(whistle)
    x = reverb(x, 3.2, 0.45, seed=62, circular=True)
    return finish_loop(x)


def drone_forest():
    r = rng(603)
    t = tt(LOOP)
    n = len(t)
    low = bp(pink(n, r), 80, 450)
    high = bp(pink(n, r), 600, 2600)
    gust_a = 0.3 + 0.7 * lfo(t, 2, 0.0) ** 2 * (0.6 + 0.4 * lfo(t, 5, 1.0))
    gust_b = 0.15 + 0.85 * lfo(t, 3, 2.1) ** 4
    wind = low * gust_a + 0.55 * high * gust_b
    # The ground: a very low, hollow tone.
    deep = (np.sin(TAU * q(36.875) * t) + 0.9 * np.sin(TAU * q(37.0625) * t) + 0.3 * np.sin(TAU * q(73.75) * t))
    # Crickets, far off and sparse: suzumushi rings at about 4.5 kHz.
    crick = np.zeros(n)
    k = 0.4
    while k < LOOP - 0.5:
        for p in range(3):
            pt = t - (k + p * 0.028)
            crick += np.sin(TAU * 4500 * t) * ar(pt, 0.003, 0.009) * (pt < 0.03)
        k += r.uniform(0.35, 1.6)
    crick = reverb(crick, 1.2, 0.6, seed=64, circular=True)
    x = norm(wind) + 0.45 * norm(deep) + 0.06 * norm(crick)
    x = reverb(x, 2.0, 0.25, seed=63, circular=True)
    return finish_loop(x)


def drone_home():
    r = rng(604)
    t = tt(LOOP)
    n = len(t)
    fridge = (np.sin(TAU * 50 * t) + 0.6 * np.sin(TAU * q(50.125) * t) + 0.5 * np.sin(TAU * 100 * t)
              + 0.25 * np.sin(TAU * 150 * t) + 0.12 * np.sin(TAU * 250 * t)) * (0.75 + 0.25 * lfo(t, 1, 0.3))
    room = lp(pink(n, r), 700)
    # The kitchen clock. One tick goes missing, and the next one is late.
    clock = np.zeros(n)
    times = [float(i) for i in range(16) if i != 11]
    times[times.index(12.0)] = 12.33
    for i, at in enumerate(times):
        f = 2100 if i % 2 == 0 else 1550
        click = modal([f, f * 2.7, 900], [0.006, 0.003, 0.01], [1, 0.4, 0.3], 0.06)
        place(clock, click, at)
    pad = (np.sin(TAU * q(87.3125) * t) + np.sin(TAU * q(123.5) * t) + 0.6 * np.sin(TAU * q(123.6875) * t)) \
        * lfo(t, 1, 2.5) ** 2
    x = 0.4 * norm(fridge) + 0.3 * norm(room) + 0.14 * norm(clock) + 0.3 * norm(pad)
    x = reverb(x, 0.9, 0.25, seed=65, circular=True)
    return finish_loop(x)


def rumble_sub():
    r = rng(701)
    d = 6.5
    t = tt(d)
    env = np.clip(t / 4.2, 0, 1) ** 2.2 * np.where(t > 4.4, np.exp(-(t - 4.4) / 0.7), 1)
    f = 34 + 6 * np.clip(t / 4.2, 0, 1)
    x = np.sin(phase_of(f)) + 0.6 * np.sin(phase_of(f * 1.02)) + 0.4 * norm(lp(brown(len(t), r), 90))
    x = sat(x * env * 1.4, 1.8)
    x = lp(x, 220, 2)
    return finish(x, fin=0.3, fout=0.8)


# ----------------------------------------------------------------------------
# Her music box
# ----------------------------------------------------------------------------

# Her tune: A minor, with the F and the G sharp leaning on it. (MIDI, beats)
TUNE = [(76, 1), (77, 0.5), (76, 0.5), (72, 1), (69, 1), (71, 1), (72, 0.5), (71, 0.5), (68, 1), (69, 2)]
BASS = [(57, 0), (52, 4), (56, 6), (45, 7)]
# Each pitch is out by its own few cents, as old combs are.
OUT_OF_TUNE = {76: 14, 77: -22, 72: 9, 69: -6, 71: 18, 68: -27, 57: 11, 52: -15, 56: 23, 45: -8}


def _tine(t, f, warp, amp, ring=2.4):
    """One comb tooth: a cantilever's partials plus a small bell, and the pluck."""
    on = t >= 0
    w = warp
    x = (1.0 * np.sin(TAU * f * w) * decay(t, ring)
         + 0.12 * np.sin(TAU * f * 2.0 * w) * decay(t, ring * 0.4)
         + 0.22 * np.sin(TAU * f * 6.27 * w) * decay(t, 0.25)
         + 0.07 * np.sin(TAU * f * 17.55 * w) * decay(t, 0.06)
         + 0.10 * np.sin(TAU * f * 2.76 * w) * decay(t, ring * 0.6)  # bell
         + 0.05 * np.sin(TAU * f * 5.40 * w) * decay(t, ring * 0.3))  # bell
    return amp * x * on * np.clip(t / 0.0015, 0, 1)


def _music_box(seed, beat, detune_grow, wow, drop, slow_end, dur):
    r = rng(seed)
    t = tt(dur)
    n = len(t)
    # Wow and flutter: the drum doesn't turn quite evenly.
    m = wow * 0.004 * np.sin(TAU * 0.55 * t) + 0.0012 * np.sin(TAU * 6.8 * t) + 0.0006 * np.sin(TAU * 11.3 * t + 1)
    if slow_end:
        # The spring running out: everything sags at the end.
        m -= slow_end * np.clip((t - dur * 0.45) / (dur * 0.5), 0, 1) ** 2
    M = np.cumsum(1 + m) / SR
    x = np.zeros(n)
    events = []
    b = 0.0
    for i, (mm, length) in enumerate(TUNE):
        events.append((b, mm, 0.9 if i % 2 == 0 else 0.75))
        b += length
    for mm, at in BASS:
        events.append((at, mm, 0.5))
    for at_beat, mm, amp in events:
        # The beat grows longer as it goes, if the box is winding down.
        at = at_beat * beat * (1 + slow_end * 0.8 * (at_beat / 9) ** 2)
        if at > dur - 1:
            continue
        if drop and r.random() < drop * (at_beat / 9):
            continue  # a missing tooth
        frac = at / dur
        f = midi(mm) * cents(OUT_OF_TUNE[mm] * (1 + detune_grow * frac) + r.uniform(-4, 4))
        i0 = int(at * SR)
        tw = M - M[i0]
        a = amp * (r.uniform(0.85, 1.0) if not drop else r.uniform(0.45, 1.0))
        x += _tine(t - at, f, tw, a, ring=2.6)
    x = lp(x, 9000, 1)
    hiss = 0.006 * bp(white(n, r), 2000, 9000)
    x = x / np.max(np.abs(x)) + hiss
    x = reverb(x, 1.3, 0.28, seed=seed + 1, damp=6000)
    return x


def her_lullaby():
    return finish(_music_box(801, 1.0, 0.0, 1.0, 0.0, 0.0, 12.0), fout=1.2)


def her_lullaby_broken():
    x = _music_box(802, 1.45, 1.6, 2.6, 0.55, 0.06, 17.0)
    x = lp(x, 5200, 1)
    return finish(x, fout=1.5)


# ----------------------------------------------------------------------------
# Things in the house
# ----------------------------------------------------------------------------

def phone_ring_wrong():
    """A house phone, three rings. Each is slower and flatter than the last,
    a second voice creeps in out of tune, and the third is cut off."""
    r = rng(901)
    d = 8.2
    t = tt(d)
    n = len(t)
    x = np.zeros(n)
    rings = [(0.1, 1.0, 16.0, 1.0, 0.0), (2.6, 1.0, 13.0, cents(-38), 0.35), (5.1, 0.72, 9.5, cents(-90), 0.6)]
    for start, length, rate, pitch, ghost in rings:
        rt = t - start
        on = (rt >= 0) & (rt < length)
        sag = 1 - (0.07 if ghost > 0.5 else 0.0) * np.clip(rt / length, 0, 1) ** 2
        trill = np.sign(np.sin(TAU * rate * np.maximum(rt, 0) * sag))
        f = np.where(trill > 0, 1180.0, 1420.0) * pitch * sag
        f = lp(f, 400, 1)  # glide between the two tones a little
        tone = np.sin(phase_of(f)) + 0.35 * np.sin(3 * phase_of(f)) + 0.15 * np.sin(5 * phase_of(f))
        tone2 = np.sin(phase_of(f * cents(31))) + 0.3 * np.sin(3 * phase_of(f * cents(31)))
        env = on * np.clip(rt / 0.01, 0, 1) * np.clip((length - rt) / 0.015, 0, 1)
        x += (tone + ghost * tone2) * env
    x = bp(x, 380, 4200, 2)
    x = sat(norm(x) * 1.3, 1.4)
    x = reverb(x, 0.9, 0.3, seed=91)
    return finish(x, fout=0.6)


def door_slam():
    r = rng(902)
    d = 2.6
    t = tt(d)
    n = len(t)
    boom = np.sin(phase_of(44 + 34 * np.exp(-t / 0.05))) * ar(t, 0.002, 0.22)
    crack = bp(white(n, r), 180, 3500) * ar(t, 0.001, 0.05)
    panel = modal([96, 151, 233, 377], [0.12, 0.09, 0.07, 0.05], [1, 0.7, 0.5, 0.3], d)
    x = 1.0 * boom + 0.7 * norm(crack) + 0.5 * norm(panel) * (t >= 0)
    # The frame and the latch, rattling.
    for at, a in [(0.055, 0.35), (0.11, 0.2), (0.16, 0.12), (0.24, 0.07)]:
        place(x, a * modal([1900, 2700, 4100], [0.01, 0.008, 0.005], [1, 0.6, 0.3], 0.05), at)
    x = sat(x, 1.5)
    x = reverb(x, 1.6, 0.33, seed=92, damp=4000)
    return finish(x, fout=0.5)


def knock_three():
    """Three heavy knocks on a wooden door, the last one harder."""
    r = rng(903)
    d = 2.4
    t = tt(d)
    x = np.zeros(len(t))
    for at, a in [(0.05, 0.8), (0.52, 0.85), (1.02, 1.0)]:
        kt = t - at
        thump = lp(white(len(t), r), 800) * ar(kt, 0.002, 0.03)
        body = modal([118, 176, 262, 410], [0.09, 0.07, 0.05, 0.03], [1, 0.7, 0.45, 0.25], d)
        body = np.roll(body, int(at * SR)) * (t >= at)
        knuckle = hp(white(len(t), r), 1500) * ar(kt, 0.0005, 0.004)
        x += a * (0.8 * norm(thump) * (kt >= 0) + norm(body) + 0.18 * norm(knuckle))
    x = sat(x, 1.4)
    return finish(x, fout=0.4)


def scrape_metal():
    """Something metal dragged along something metal: stick-slip into plate modes, and a squeal."""
    r = rng(904)
    d = 3.6
    t = tt(d)
    n = len(t)
    pressure = np.clip(t / 0.35, 0, 1) * np.where(t > 2.6, np.exp(-(t - 2.6) / 0.25), 1) \
        * (0.7 + 0.3 * np.sin(TAU * 1.3 * t) ** 2)
    imp = np.zeros(n)
    k = 0.0
    while k < d - 0.01:
        rate = 140 + 220 * (0.5 + 0.5 * np.sin(TAU * 0.7 * k)) + r.uniform(-60, 60)
        imp[int(k * SR)] = r.uniform(0.4, 1.0)
        k += 1 / rate
    base = 290
    ratios = [1, 2.32, 4.25, 6.63, 9.38, 12.5, 15.9, 19.7]
    plate = modal([base * q for q in ratios], [0.9, 0.7, 0.55, 0.45, 0.35, 0.3, 0.25, 0.2],
                  [0.5, 0.7, 0.9, 1.0, 0.8, 0.6, 0.4, 0.3], 1.5)
    x = conv(imp * pressure, plate)
    grit = bp(white(n, r), 2000, 9000) * pressure
    squeal = np.sin(phase_of(1870 * (1 + 0.01 * np.sin(TAU * 5.1 * t) + 0.03 * np.sin(TAU * 0.4 * t)))) \
        * pressure * np.clip((t - 0.7) / 0.5, 0, 1) * (0.5 + 0.5 * np.sin(TAU * 0.9 * t))
    x = norm(x) + 0.3 * norm(grit) + 0.12 * squeal
    x = reverb(x, 1.4, 0.3, seed=94)
    return finish(x, fin=0.02, fout=0.5)


def glass_crack():
    """A pane giving way: a crunch, a run of cracks speeding up, the ring of the glass."""
    r = rng(905)
    d = 1.8
    t = tt(d)
    n = len(t)
    imp = np.zeros(n)
    imp[int(0.02 * SR)] = 1.0
    k = 0.05
    gap = 0.07
    while k < 0.5:
        imp[int(k * SR)] = r.uniform(0.25, 0.8) * (1 - k)
        k += gap * r.uniform(0.5, 1.3)
        gap = max(gap * 0.82, 0.012)
    for _ in range(4):  # little bits settling
        imp[int(r.uniform(0.6, 1.2) * SR)] = r.uniform(0.06, 0.15)
    modes = modal([2810, 4630, 7120, 9870, 12450], [0.12, 0.08, 0.05, 0.035, 0.025], [0.6, 1, 0.8, 0.6, 0.4], 0.5)
    snap = hp(white(int(0.004 * SR), r), 2500) * np.exp(-tt(0.004) / 0.001)
    x = 0.6 * norm(conv(imp, modes)) + 0.8 * norm(conv(imp, snap))
    crunch = bp(white(n, r), 400, 2500) * ar(t - 0.02, 0.001, 0.06) * (0.5 + 0.5 * np.sign(np.sin(TAU * 90 * t)))
    x += 0.35 * norm(crunch)
    x = reverb(x, 0.8, 0.22, seed=95)
    return finish(x, fout=0.3)


def giggle_distant():
    """Not quite a laugh: a soft, high, breathy flutter falling away, a long way off."""
    r = rng(906)
    d = 3.4
    t = tt(d)
    n = len(t)
    f0 = 470 * (1 - 0.22 * np.clip(t / 1.4, 0, 1)) * (1 + 0.015 * np.sin(TAU * 5 * t))
    ph = phase_of(f0)
    voice = sum((1 / k ** 1.3) * np.sin(k * ph) for k in range(1, 18))
    breath = white(n, r)
    src = norm(voice) + 0.25 * norm(breath)
    src = shape(src, lambda f: peaks(f, [850, 1350, 2800], [120, 160, 300], [1.0, 0.8, 0.3], 0.03))
    env = np.zeros(n)
    at = 0.12
    for i in range(7):
        env += (0.95 ** i) * ar(t - at, 0.02, 0.05) * (t - at < 0.13)
        at += 0.155 + 0.012 * i
    x = norm(src) * lp(env, 40)
    x = lp(x, 2400, 2)
    return finish(x, fout=0.6)


def tinnitus():
    """The ring after something loud. It starts piercing, then thins out to nothing."""
    d = 7.0
    t = tt(d)
    x = (np.sin(TAU * 4180 * t) + 0.5 * np.sin(TAU * 4183.2 * t)) * np.exp(-t / 2.4)
    x += 0.15 * np.sin(TAU * 8360 * t) * np.exp(-t / 0.9)
    x *= np.clip(t / 0.03, 0, 1)
    return finish(x, peak_db=-9, fin=0.03, fout=1.0)


# ----------------------------------------------------------------------------
# Menu
# ----------------------------------------------------------------------------

def ui_hover():
    t = tt(0.1)
    x = np.sin(TAU * 2350 * t) * ar(t, 0.002, 0.014) + 0.25 * np.sin(TAU * 4700 * t) * ar(t, 0.001, 0.006)
    return finish(x, peak_db=-16, fin=0.001, fout=0.03)


def ui_click():
    r = rng(1002)
    t = tt(0.16)
    x = (np.sin(TAU * 1250 * t) * ar(t, 0.001, 0.022) + 0.7 * np.sin(TAU * 310 * t) * ar(t, 0.001, 0.02)
         + 0.4 * norm(hp(white(len(t), r), 2500)) * ar(t, 0.0003, 0.002))
    return finish(x, peak_db=-10, fin=0.0005, fout=0.04)


def _chime(t, f, at, amp=1.0):
    k = t - at
    return amp * (np.sin(TAU * f * t) * ar(k, 0.004, 0.25) + 0.2 * np.sin(TAU * f * 2.76 * t) * ar(k, 0.002, 0.08))


def _air(t, r, lo, hi, rising):
    n = len(t)
    d = t[-1]
    def g(tc, f):
        p = np.clip(tc / (d * 0.6), 0, 1)
        c = lo * (hi / lo) ** (p if rising else 1 - p)
        return np.exp(-0.5 * (np.log(np.maximum(f, 1) / c) / 0.35) ** 2)
    return stft_filter(white(n, r), g, n=1024, hop=256)


def ui_open():
    r = rng(1003)
    t = tt(0.65)
    air = _air(t, r, 900, 3200, True) * np.sin(np.pi * np.clip(t / 0.35, 0, 1)) ** 2
    x = 0.12 * norm(air) + _chime(t, 784, 0.03, 0.8) + _chime(t, 1175, 0.11, 0.7)
    return finish(x, peak_db=-11, fin=0.004, fout=0.15)


def ui_close():
    r = rng(1004)
    t = tt(0.6)
    air = _air(t, r, 900, 3200, False) * np.sin(np.pi * np.clip(t / 0.3, 0, 1)) ** 2
    x = 0.12 * norm(air) + _chime(t, 1175, 0.02, 0.7) + _chime(t, 784, 0.09, 0.8)
    return finish(x, peak_db=-11, fin=0.004, fout=0.15)


def ui_page():
    """A page turning: a soft slide, then the flick as it falls."""
    r = rng(1005)
    d = 0.7
    t = tt(d)
    n = len(t)
    paper = bp(white(n, r), 1400, 8000)
    crinkle = np.zeros(n)
    for _ in range(60):
        i = int(r.uniform(0.02, 0.45) * SR)
        crinkle[i:i + 60] += r.uniform(0.2, 1.0)
    slide = np.clip(t / 0.28, 0, 1) ** 1.5 * (t < 0.3)
    flick = ar(t - 0.3, 0.008, 0.06)
    env = 0.35 * slide * (0.6 + 0.4 * lp(crinkle, 300) / max(np.max(lp(crinkle, 300)), 1e-6)) + flick
    x = norm(paper) * env + 0.25 * norm(lp(white(n, r), 400)) * flick
    return finish(x, peak_db=-9, fin=0.01, fout=0.15)


def transition_whoosh():
    """For fades: air rushing up past you to a peak, and a low swell under it."""
    r = rng(1006)
    d = 2.4
    t = tt(d)
    n = len(t)
    peak_t = 1.45

    def g(tc, f):
        p = np.clip(tc / peak_t, 0, 1)
        c = 220 * (3600 / 220) ** p if tc < peak_t else 3600 * (600 / 3600) ** np.clip((tc - peak_t) / 0.8, 0, 1)
        return np.exp(-0.5 * (np.log(np.maximum(f, 1) / c) / 0.55) ** 2)

    air = stft_filter(pink(n, r) + 0.4 * white(n, r) / 3, g)
    env = np.where(t < peak_t, (t / peak_t) ** 2.4, np.exp(-(t - peak_t) / 0.25))
    sub = np.sin(phase_of(38 + 14 * np.clip(t / peak_t, 0, 1))) * env
    x = norm(air) * env + 0.5 * sub
    x = reverb(x, 1.5, 0.3, seed=106)
    return finish(x, fin=0.02, fout=0.4)


# ----------------------------------------------------------------------------
# Finishing and writing
# ----------------------------------------------------------------------------

def finish(x, peak_db=-3.0, fin=0.004, fout=0.05):
    x = np.asarray(x, dtype=np.float64)
    x = x - np.mean(x)
    x = hp(x, 18, 2)  # nothing below hearing
    x = x * fade_env(len(x), fin, fout)
    return norm(x, 10 ** ((peak_db - 0.3) / 20))  # a little headroom for the encoder


def finish_loop(x, peak_db=-3.0):
    x = np.asarray(x, dtype=np.float64)
    x = shape(x - np.mean(x), lambda f: _hp(f, 18, 2))  # circular, so the seam stays clean
    # Start the loop at its quietest, flattest moment: the encoder smears the
    # very first and last samples a little, and there that can't be heard.
    smooth = np.abs(x) + 8 * np.abs(np.gradient(x))
    k = int(np.argmin(np.convolve(smooth, np.ones(64) / 64, mode="same")))
    x = np.roll(x, -k)
    return norm(x, 10 ** ((peak_db - 0.3) / 20))


# Optional ffmpeg filter chains run on the finished signal before encoding.
# (Loops are left alone: a filter with memory would put a seam in them.)
POST = {
    "giggle_distant": "aecho=0.8:0.6:180|370|610:0.35|0.22|0.12,highpass=f=300,lowpass=f=2600",
    "knock_three": "aecho=0.85:0.5:38|95:0.3|0.15",
    "whisper_3": "aecho=0.9:0.5:240:0.18",
    "static_burst": "acompressor=threshold=-18dB:ratio=4:attack=2:release=60",
    "door_slam": "acompressor=threshold=-14dB:ratio=3:attack=5:release=120",
}

SOUNDS = {
    # name: (function, subtitle)
    "sting_slam": (sting_slam, "Something slams"),
    "sting_screech": (sting_screech, "Strings shriek"),
    "sting_short": (sting_short, "A sharp sting"),
    "sting_reverse": (sting_reverse, "Something rushes in"),
    "heartbeat_slow": (heartbeat_slow, "Heartbeat"),
    "heartbeat_fast": (heartbeat_fast, "Heart pounding"),
    "breath_close": (breath_close, "Breathing, close"),
    "whisper_1": (whisper_1, "Whispering"),
    "whisper_2": (whisper_2, "Whispering"),
    "whisper_3": (whisper_3, "Whispering"),
    "static_burst": (static_burst, "Static"),
    "static_loop": (static_loop, "Static hisses"),
    "drone_dread": (drone_dread, "A low drone"),
    "drone_school_night": (drone_school_night, "The school hums"),
    "drone_forest": (drone_forest, "Wind in the trees"),
    "drone_home": (drone_home, "The house is quiet"),
    "rumble_sub": (rumble_sub, "A deep rumble"),
    "her_lullaby": (her_lullaby, "A music box plays"),
    "her_lullaby_broken": (her_lullaby_broken, "A music box winds down"),
    "phone_ring_wrong": (phone_ring_wrong, "A phone rings"),
    "door_slam": (door_slam, "A door slams"),
    "knock_three": (knock_three, "Three knocks"),
    "scrape_metal": (scrape_metal, "Metal scrapes"),
    "glass_crack": (glass_crack, "Glass cracks"),
    "giggle_distant": (giggle_distant, "Someone giggles, far off"),
    "tinnitus": (tinnitus, "Ears ringing"),
    "ui_hover": (ui_hover, None),
    "ui_click": (ui_click, None),
    "ui_open": (ui_open, None),
    "ui_close": (ui_close, None),
    "ui_page": (ui_page, "A page turns"),
    "transition_whoosh": (transition_whoosh, "A rush of air"),
}


def ffmpeg_filter(x, chain):
    p = subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "f32le", "-ar", str(SR), "-ac", "1",
                        "-i", "pipe:0", "-af", chain, "-f", "f32le", "-ar", str(SR), "-ac", "1", "pipe:1"],
                       input=x.astype(np.float32).tobytes(), capture_output=True, check=True)
    return np.frombuffer(p.stdout, dtype=np.float32).astype(np.float64)


def encode(x, path):
    subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "1",
                    "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", "-ar", str(SR), "-ac", "1", path],
                   input=x.astype(np.float32).tobytes(), check=True)


def make(name):
    fn, _ = SOUNDS[name]
    x = fn()
    if name in POST:
        peak = np.max(np.abs(x))
        x = ffmpeg_filter(x, POST[name])
        x = x * fade_env(len(x), 0.002, 0.05)
        x = norm(x, peak)
    if not np.all(np.isfinite(x)):
        raise ValueError(name + " has NaNs")
    encode(x, os.path.join(OUT, name + ".ogg"))
    print(flush=True, *[f"{name:22s} {len(x) / SR:5.2f} s  peak {20 * np.log10(np.max(np.abs(x))):6.2f} dBFS  rms {20 * np.log10(rms(x)):6.1f} dBFS"])


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    names = sys.argv[1:] or list(SOUNDS)
    for nm in names:
        make(nm)
