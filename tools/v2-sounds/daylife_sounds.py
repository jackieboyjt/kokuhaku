"""
The everyday sounds, for the parts between the scares: the soft tick of a line
being typed out, the evening cicadas, and a room full of people talking.

Made the same way as make_sounds.py (numpy, then ffmpeg to Ogg Vorbis), and
with its building blocks:

    python tools/v2-sounds/daylife_sounds.py             # all three
    python tools/v2-sounds/daylife_sounds.py cicadas     # just one

Output: src/main/resources/assets/kokuhaku/sounds/v2/<name>.ogg

The two loops are built on a circular timeline, like the drones: every voice
and every call that runs off the end comes back in at the start, and the
reverb wraps round, so they loop with no seam.
"""
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_sounds as m  # noqa: E402

SR = m.SR
TAU = m.TAU


def wrap(buf, x, at):
    """Adds x into buf from sample `at`, the part that runs off the end coming back in at the start."""
    n = len(buf)
    idx = (int(at) + np.arange(len(x))) % n
    np.add.at(buf, idx, x)


def text_tick():
    """One letter of a line coming up: a dry little tap, felt more than heard."""
    r = m.rng(2101)
    t = m.tt(0.05)
    body = np.sin(TAU * 1450 * t) * m.ar(t, 0.0008, 0.006)
    grain = m.norm(m.bp(m.white(len(t), r), 1800, 5200)) * m.ar(t, 0.0003, 0.0025)
    x = 0.8 * body + 0.35 * grain
    return m.finish(x, peak_db=-18, fin=0.0004, fout=0.02)


def _higurashi(r, dur, f0):
    """The evening cicada: a run of 'kana-kana' pulses, each one a buzzing note, falling and fading away."""
    n = int(dur * SR)
    t = np.arange(n) / SR
    x = np.zeros(n)
    rate = r.uniform(7.0, 8.5)
    count = int(dur * rate * 0.92)
    for k in range(count):
        at = k / rate
        p = at / dur
        f = f0 * (1.0 - 0.07 * p) * (1.0 + (0.012 if k % 2 == 0 else -0.012))
        ln = 1 / rate * 0.78
        seg_t = np.arange(int(ln * SR)) / SR
        # A note that swells and dies, buzzed at a few hundred hertz by the tymbal.
        env = np.sin(np.pi * np.clip(seg_t / ln, 0, 1)) ** 1.6
        buzz = 0.55 + 0.45 * np.sin(TAU * r.uniform(330, 420) * seg_t)
        tone = np.sin(TAU * f * seg_t) + 0.3 * np.sin(TAU * 2 * f * seg_t + 0.7)
        amp = (min(1.0, (k + 1) / 4.0)) * (1.0 - 0.75 * p) ** 1.4
        m.place(x, amp * env * buzz * tone, at)
    return x


def cicadas():
    """A summer evening: higurashi calling from the trees, near and far, over the hiss of the rest of them."""
    r = m.rng(2201)
    L = 16.0
    n = int(L * SR)
    t = np.arange(n) / SR
    # The chorus underneath: a high band of noise that breathes in and out, whole cycles to the loop.
    hiss = m.shape(m.white(n, r), lambda f: m.peaks(f, [4300, 6100], [700, 900], [1.0, 0.6], 0.0))
    breathe = 0.6 + 0.25 * np.sin(TAU * 1 / L * t) + 0.15 * np.sin(TAU * 3 / L * t + 1.1)
    chorus = 0.10 * m.norm(hiss) * breathe
    calls = np.zeros(n)
    # (start, length, pitch, loudness, how far off: 0 near, 1 far)
    for start, ln, f0, amp, far in [(0.6, 4.6, 4650, 1.0, 0.15), (5.2, 3.8, 5150, 0.55, 0.7), (8.9, 5.0, 4420, 0.8, 0.35),
                                    (13.4, 4.2, 4900, 0.45, 0.9)]:
        c = _higurashi(r, ln, f0)
        c = m.lp(c, 9000 - 5000 * far)
        wrap(calls, amp * m.norm(c) * (1.0 - 0.5 * far), start * SR)
    x = chorus + 0.5 * calls
    x = m.reverb(x, 1.8, 0.35, seed=221, damp=6000, circular=True)
    return m.finish_loop(x, peak_db=-6)


def _voice(r, dur, pitch):
    """Somebody talking, a room away: voiced syllables with the words lost, rising and falling."""
    n = int(dur * SR)
    x = np.zeros(n)
    at = r.uniform(0.0, 0.2)
    while at < dur - 0.3:
        words = int(r.integers(4, 11))
        for w in range(words):
            vl = r.uniform(0.08, 0.22)
            seg_t = np.arange(int(vl * SR)) / SR
            f = pitch * (1 + 0.12 * np.sin(TAU * r.uniform(0.5, 1.5) * (at + seg_t)) - 0.08 * w / words)
            ph = np.cumsum(TAU * f / SR)
            # A rough glottal buzz: a handful of harmonics falling away.
            g = sum(np.sin(h * ph) / h ** 1.3 for h in range(1, 14))
            v = m.VOWELS["aiueo"[int(r.integers(0, 5))]]
            g = m.shape(g, lambda fr: m.peaks(fr, v, [110, 160, 240], [1.0, 0.6, 0.25], 0.03))
            g *= m.fade_env(len(g), min(0.03, vl * 0.3), min(0.05, vl * 0.4))
            m.place(x, r.uniform(0.5, 1.0) * m.norm(g), at)
            at += vl * r.uniform(0.95, 1.25)
        at += r.uniform(0.3, 1.1)
    return x


def chatter():
    """A room full of people at lunch: a dozen conversations at once, none of them about you. Probably."""
    r = m.rng(2301)
    L = 12.0
    n = int(L * SR)
    x = np.zeros(n)
    for i in range(14):
        pitch = r.uniform(185, 270) if i % 4 else r.uniform(110, 150)
        ln = r.uniform(3.0, 6.5)
        v = _voice(r, ln, pitch)
        v *= m.fade_env(len(v), 0.15, 0.3)
        wrap(x, r.uniform(0.35, 1.0) * m.norm(v), r.uniform(0, L) * SR)
    # Laughter somewhere, and a chair.
    x = m.shape(x, lambda f: m._hp(f, 160) * m._lp(f, 2600, 2))
    x = m.reverb(x, 1.2, 0.45, seed=231, damp=3500, circular=True)
    return m.finish_loop(x, peak_db=-8)


SOUNDS = {"text_tick": text_tick, "cicadas": cicadas, "chatter": chatter}


if __name__ == "__main__":
    os.makedirs(m.OUT, exist_ok=True)
    for name in sys.argv[1:] or list(SOUNDS):
        x = SOUNDS[name]()
        if not np.all(np.isfinite(x)):
            raise ValueError(name + " has NaNs")
        m.encode(x, os.path.join(m.OUT, name + ".ogg"))
        print(f"{name:12s} {len(x) / SR:5.2f} s  peak {20 * np.log10(np.max(np.abs(x))):6.2f} dBFS  rms {20 * np.log10(m.rms(x)):6.1f} dBFS", flush=True)
