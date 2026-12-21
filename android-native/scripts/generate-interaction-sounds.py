"""Original Aksara interaction sounds, synthesised from first principles (no samples). Deterministic seed."""
import numpy as np, wave, sys, os
SR = 48000
rng = np.random.default_rng(20261221)
def t(sec): return np.arange(int(SR*sec))/SR
def onepole_lp(x, fc):
    a = np.exp(-2*np.pi*fc/SR); y = np.empty_like(x); s = 0.0
    for i, v in enumerate(x): s = (1-a)*v + a*s; y[i] = s
    return y
def bandpass(x, lo, hi): return onepole_lp(x, hi) - onepole_lp(x, lo)
def env(n, attack, decay, sus=0.0):
    tt = np.arange(n)/SR; a = np.clip(tt/max(attack,1e-4), 0, 1)
    return a*np.exp(-np.maximum(tt-attack,0)/decay)*(1-sus)+sus*a
def fade(x, ms=6):
    n = int(SR*ms/1000); x[-n:] *= np.linspace(1, 0, n); return x
def norm(x, peak_db, rms_db=None):
    x = x - np.mean(x)
    x = x/np.max(np.abs(x))*10**(peak_db/20)
    return fade(x)
out = {}
# Message sent: a soft breath of air, rising then settling.
n = int(SR*.24); noise = rng.standard_normal(n)
air = bandpass(noise, 500, 3200)*env(n, .05, .06)
out["aksara_sfx_send"] = norm(air, -16)
# Response completed: a delicate glass tap (inharmonic partials, quick attack, natural decay).
tt = t(.42); parts = [(1760, 1.0, .16), (2793, .42, .11), (4219, .18, .07), (5650, .07, .05)]
glass = sum(a*np.sin(2*np.pi*f*tt+rng.uniform(0, 6))*np.exp(-tt/d) for f, a, d in parts)
glass *= np.clip(tt/.0015, 0, 1)
click = bandpass(rng.standard_normal(len(tt)), 2000, 9000)*np.exp(-tt/.002)*.25
out["aksara_sfx_complete"] = norm(glass+click, -17)
# Dashboard: a short sliding texture, like a page brushing over glass.
n = int(SR*.26); tt = np.arange(n)/SR; noise = rng.standard_normal(n)
slide = bandpass(noise, 900, 2600)*np.sin(np.pi*np.clip(tt/.26, 0, 1))**2
out["aksara_sfx_dashboard"] = norm(slide, -19)
# Dialog opening: a soft natural pop (short pitch-rising body, rounded).
tt = t(.12); f = 280+260*(1-np.exp(-tt/.02)); phase = 2*np.pi*np.cumsum(f)/SR
pop = np.sin(phase)*np.clip(tt/.002, 0, 1)*np.exp(-tt/.028)
out["aksara_sfx_dialog_open"] = norm(onepole_lp(pop, 2400), -15)
# Dialog closing: a muted soft tap.
tt = t(.09); tap = np.sin(2*np.pi*210*tt)*np.clip(tt/.0015, 0, 1)*np.exp(-tt/.018)
tap += onepole_lp(rng.standard_normal(len(tt)), 1200)*np.exp(-tt/.004)*.6
out["aksara_sfx_dialog_close"] = norm(onepole_lp(tap, 1800), -18)
# Chat / Code transition: a gentle brushing movement.
n = int(SR*.2); tt = np.arange(n)/SR; noise = rng.standard_normal(n)
brush = bandpass(noise, 300, 1500)*np.sin(np.pi*np.clip(tt/.2, 0, 1))**1.5
out["aksara_sfx_switch"] = norm(brush, -20)
# Copy: a short crisp tactile tick.
tt = t(.04); tick = np.sin(2*np.pi*1900*tt)*np.exp(-tt/.004)+bandpass(rng.standard_normal(len(tt)), 1500, 7000)*np.exp(-tt/.0012)*.5
out["aksara_sfx_copy"] = norm(tick, -18)
# Toggle: a soft mechanical click (two closely spaced contacts).
tt = t(.06); c = bandpass(rng.standard_normal(len(tt)), 700, 4000)
k = c*(np.exp(-tt/.0018) + .55*np.exp(-np.maximum(tt-.011, 0)/.0022)*(tt > .011))
k += np.sin(2*np.pi*620*tt)*np.exp(-tt/.006)*.35
out["aksara_sfx_toggle"] = norm(k, -17)
# Error: a short, subdued low tone.
tt = t(.24); low = (np.sin(2*np.pi*174.6*tt)+.5*np.sin(2*np.pi*233.1*tt))*np.clip(tt/.012, 0, 1)*np.exp(-tt/.07)
out["aksara_sfx_error"] = norm(onepole_lp(low, 900), -16)
dest = sys.argv[1]; os.makedirs(dest, exist_ok=True)
for name, x in out.items():
    pcm = (np.clip(x, -1, 1)*32767).astype("<i2")
    path = os.path.join(dest, name+".wav")
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
    print(name, round(len(x)/SR*1000), "ms", "rms_db", round(20*np.log10(np.sqrt(np.mean(x**2))), 1))
