"""Makes the soft sound of moving on My Websites (app/src/main/res/raw/tick.wav): python3 art/make_tick.py

A short wooden "tok": a low note and a little of the one above it, gone in a twentieth of a second. No other files used."""
import math, os, struct, wave

RATE, LONG = 48000, 0.07
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app/src/main/res/raw/tick.wav')
frames = []
for i in range(int(RATE * LONG)):
    t = i / RATE
    rise = min(1, t / 0.0015)                                   # (no click at the start)
    fade = min(1, (LONG - t) / 0.01)                            # (nor at the end)
    v = math.sin(2 * math.pi * 540 * t) * math.exp(-t / 0.013) + 0.28 * math.sin(2 * math.pi * 1370 * t) * math.exp(-t / 0.005)
    frames.append(int(32767 * 0.3 * v * rise * fade))
with wave.open(OUT, 'wb') as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(RATE)
    w.writeframes(struct.pack('<%dh' % len(frames), *frames))
print(OUT, len(frames) * 2 + 44, 'bytes, loudest', max(map(abs, frames)))
