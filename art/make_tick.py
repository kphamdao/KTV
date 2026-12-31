"""Makes the soft sound of moving on My Websites (app/src/main/res/raw/tick.wav): python3 art/make_tick.py

A muffled "thut": a puff of dull noise, like a fingertip on felt, over a low bump that sinks as it lands and stops short.
(A clear note with a sharp start, and another pitch for up and down, sounded like bongos; a bump much lower than this
one can't be heard from a TV's own speakers.) No other files used. The file
is louder than it's played: Sounds.java sets how loud."""
import math, os, random, struct, wave

RATE, LONG = 48000, 0.095
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app/src/main/res/raw/tick.wav')


def lowpass(x, hz, times):
    a = 1 - math.exp(-2 * math.pi * hz / RATE)
    for _ in range(times):
        y, out = 0, []
        for v in x:
            y += a * (v - y)
            out.append(y)
        x = out
    return x


def loudest(x):
    return max(map(abs, x))


def shape(t, rise, fade):                                       # eases in, dies away, and eases out at the very end
    return ((0.5 - 0.5 * math.cos(math.pi * min(1, t / rise))) * math.exp(-max(0, t - rise) / fade)
            * (0.5 - 0.5 * math.cos(math.pi * min(1, max(0, LONG - t) / 0.012))))


def sound():
    random.seed(4)                                              # (the same noise every time)
    n = int(RATE * LONG)
    noise = lowpass([random.uniform(-1, 1) for _ in range(n)], 760, 3)
    noise = [a - b for a, b in zip(noise, lowpass(noise, 120, 1))]
    top, turn, out = loudest(noise), 0, []
    for i in range(n):
        t = i / RATE
        turn += 2 * math.pi * 205 * (1 + 0.3 * math.exp(-t / 0.012)) / RATE
        bump = (math.sin(turn) + 0.2 * math.sin(2 * turn)) * shape(t, 0.006, 0.018)
        puff = noise[i] / top * shape(t, 0.005, 0.009)
        out.append(0.66 * bump + 0.34 * puff)
    top = loudest(out)
    return [0.5 * v / top for v in out]


if __name__ == '__main__':
    x = sound()
    with wave.open(OUT, 'wb') as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(struct.pack('<%dh' % len(x), *[int(32767 * v) for v in x]))
    print(OUT, len(x) * 2 + 44, 'bytes')
