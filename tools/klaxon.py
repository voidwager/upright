"""Generates app/src/main/res/raw/klaxon.wav: the built-in alarm sound.

Two rising triplets of square-ish beeps (fundamental + 3rd and 5th harmonics) around 1.8-2.6 kHz,
the band people hear best and sleep through least. Loops cleanly; MediaPlayer plays it on repeat.
Run: python tools/klaxon.py
"""
import math
import os
import struct
import wave

SR = 44100
PEAK = 1 + 1 / 3 + 1 / 5


def beep(freq, dur, vol=0.92):
    n = int(SR * dur)
    edge = 0.004 * SR
    out = []
    for i in range(n):
        t = i / SR
        s = (math.sin(2 * math.pi * freq * t)
             + math.sin(2 * math.pi * 3 * freq * t) / 3
             + math.sin(2 * math.pi * 5 * freq * t) / 5)
        env = min(1.0, i / edge, (n - i) / edge)
        out.append(s / PEAK * env * vol)
    return out


def silence(dur):
    return [0.0] * int(SR * dur)


samples = []
for _ in range(2):
    for f in (1800, 2200, 2600):
        samples += beep(f, 0.11) + silence(0.05)
    samples += silence(0.12)
samples += silence(0.25)

here = os.path.dirname(os.path.abspath(__file__))
dest = os.path.join(here, "..", "app", "src", "main", "res", "raw", "klaxon.wav")
with wave.open(dest, "wb") as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, s)) * 32767)) for s in samples))
print(dest, len(samples) / SR, "s")
