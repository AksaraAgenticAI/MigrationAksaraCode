"""What Bisik does, without Blender: every performance as curves at 32 fps.

An act says what Bisik wants at a moment. Springs turn that into movement: the eyes go first, the head follows, then
the body, and ears and tail trail behind and swing past their place. Loops close on themselves, so nothing returns to
an empty pose in the middle of a job; an entrance leads from rest into its loop, and a reaction ends in the rest.
"""
from math import pi, sin, tanh
import random

FPS = 32
SIDES = 'LR'  # As the viewer sees him: L is the upright ear, R the floppy one.
REST = dict(hipx=0, hipz=0, bp=0, br=0, bt=0, hp=0, hr=0, ht=0, air=1, lookx=0, lookz=0,
            happy=0, shutL=0, shutR=0, half=0, wide=0, sad=0, low=0, open=.83, frown=0, round=0, side=0, blush=0, tear=0,
            tool=-1.98, toolx=0, tooly=0, toolr=0, lens=0, penx=0, penz=0, desk=-1.1, lid=0, wag=5, tailup=0, cam=0,
            squash=0, bead=0, loose=0)  # wider and lower (below zero: taller); the eyes larger or smaller; ears that trail further
for _s, _i in zip(SIDES, (-1, 1)):
    REST.update({f'p{_s}x': .342 * _i, f'p{_s}y': -.57, f'p{_s}z': .628, f'head{_s}': 0, f'fix{_s}': 0, f'rim{_s}': 0, f'wrist{_s}': 22,
                 f'curl{_s}': 0, f'spread{_s}': 0, f'foot{_s}': 0, f'toes{_s}': 0, f'ear{_s}': 0, f'swivel{_s}': 0,
                 f'fold{_s}': 0, **{f'd{_n}{_s}': 0 for _n in range(3)}})  # an ear laid flat; each toe of a paw by itself

# How fast a thing follows (Hz) and how soon it comes to rest (1: without overshoot).
SPRING = dict(look=(6, .95), h=(1.75, .58), b=(1.15, .72), hip=(1.05, .8), p=(2.3, .72), shut=(14, 1), face=(3.6, .9), open=(8, .9),
              tool=(1.9, .74), pen=(5, .8), ear=(2.5, .5), swivel=(2.2, .55), foot=(1.8, .6), toes=(2.6, .6), wrist=(2.6, .6), curl=(3, .8), slow=(1.1, 1),
              squash=(2.4, .45), bead=(4.5, .6), fold=(2.1, .46), digit=(5, .8))


def spring(name):
    if name in ('squash', 'bead'): return SPRING[name]
    if name.startswith('fold'): return SPRING['fold']
    if name[0] == 'd' and name[1].isdigit(): return SPRING['digit']
    if name == 'loose': return SPRING['slow']
    if name.startswith('look'): return SPRING['look']
    if name[:4] in ('shut',): return SPRING['shut']
    if name in ('happy', 'half', 'wide', 'sad', 'low', 'frown', 'side'): return SPRING['face']
    if name in ('open', 'round'): return SPRING['open']
    if name in ('blush', 'tear', 'air', 'wag', 'tailup', 'cam'): return SPRING['slow']
    if name in ('hp', 'hr', 'ht'): return SPRING['h']
    if name in ('bp', 'br', 'bt'): return SPRING['b']
    if name.startswith('hip'): return SPRING['hip']
    if name.startswith('pen'): return SPRING['pen']
    if name.startswith('tool') or name in ('desk', 'lid', 'lens'): return SPRING['tool']
    for k in ('ear', 'swivel', 'foot', 'toes', 'wrist', 'curl'):
        if name.startswith(k): return SPRING[k]
    if name.startswith('spread'): return SPRING['curl']
    return SPRING['p']


def ease(x):
    x = min(1, max(0, x))
    return x * x * (3 - 2 * x)


def hold(t, a, b, rise=.22, fall=.3):
    """0, then 1 from a to b, then 0."""
    return ease((t - a) / rise + 1) * ease((b - t) / fall + 1) if a - rise <= t <= b + fall else 0


def pulse(t, at, width=.16):
    return ease(1 - abs(t - at) / width)


def track(t, keys):
    """The last value whose time has come: a look stays where it is and then jumps."""
    now = keys[0][1:]
    for k in keys:
        if t >= k[0]: now = k[1:]
    return now


class Act:
    """One performance. [turns] is how often he breathes in it; gaze, weight and blinks are written as times."""
    def __init__(self, play, seconds, loop, gaze=((0, 0, 0),), weight=((0, 0),), blinks=(), breaths=None, enter=0, wags=None, start=None, calm=1, end=None):
        self.play, self.seconds, self.loop, self.gaze, self.weight, self.blinks = play, seconds, loop, gaze, weight, blinks
        self.breaths = breaths or max(1, round(seconds / 3.4)); self.enter = enter; self.wags = wags or max(1, round(seconds / 1.1)); self.start = start; self.calm = calm; self.end = end

    def at(self, t, name=''):
        raw, T = t, self.seconds
        t = t % T if self.loop else min(max(t, 0), T)
        def late(keys, by):
            u = t - by
            return track(u % T if self.loop else max(u, 0), keys)
        c = dict(REST)
        x, z = track(t, self.gaze); c['lookx'], c['lookz'] = x, z
        x, z = late(self.gaze, .11); c['ht'] += 15 * x; c['hp'] -= 11 * z; c['hr'] += 3.5 * x
        x, z = late(self.gaze, .28); c['bt'] += 4 * x; c['bp'] -= 2 * z
        # Weight: the hips go over one foot, the back answers the other way, the head stays over both, and the free foot comes up.
        w = track(t, self.weight)[0]
        c['hipx'] += .055 * w; c['br'] -= 4.5 * w; c['hr'] += 5.5 * w; c['hipz'] -= .012 * abs(w)
        c['footL'] += 9 * max(0, w); c['footR'] += 9 * max(0, -w)
        self.play(t, c, T)
        for b in self.blinks:
            at, side = b if isinstance(b, tuple) else (b, 'LR')
            for s in side:
                # Lids fall faster than they rise.
                c['shut' + s] = max(c['shut' + s], ease((t - at + .05) / .05) * ease((at + .16 - t) / .12))
        return c


def simulate(act, state, seconds, begin=0., targets=None):
    """States at 32 fps from [state] on. A state is {name: [value, speed]}."""
    frames, sub = [], 4
    h = 1 / FPS / sub
    for n in range(round(seconds * FPS)):
        frames.append({k: v[0] for k, v in state.items()} | {'_v': {k: v[1] for k, v in state.items()}})
        for j in range(sub):
            t = begin + n / FPS + j * h
            goal = targets(t) if targets else act.at(t)
            turn = 2 * pi * t / act.seconds
            goal['_breath'] = sin(turn * act.breaths); goal['_wag'] = 13 * tanh(goal['wag'] / 13) * sin(turn * act.wags)
            move(state, goal, h, act.calm)
    return frames


def follow(s, goal, h, hz, damp):
    w = 2 * pi * hz
    s[1] += ((goal - s[0]) * w * w - 2 * damp * w * s[1]) * h
    s[0] += s[1] * h


def move(state, goal, h, calm):
    for k, v in REST.items():
        hz, damp = spring(k); follow(state[k], goal[k], h, hz * calm, damp)
    # Ears: the root hears, the middle follows, the tip swings; a head that turns leaves them behind.
    roll, nod, turn = state['hr'][1], state['hp'][1], state['ht'][1]
    for s, i in zip(SIDES, (-1, 1)):
        drag = -.085 * roll * (1 + state['loose'][0])
        follow(state['mid' + s], state['ear' + s][0] * i * -1 * (.5 if i < 0 else 1) + drag, h, 2.3, .42)
        follow(state['tip' + s], state['mid' + s][0] + drag * .8, h, 2.0, .36)
        follow(state['flap' + s], (-.06 * nod - .03 * turn * i) * (1 + state['loose'][0]), h, 2.2, .4)
    follow(state['breath'], goal['_breath'], h, 2, 1)
    # Tail: a wave that runs to the tip. Hips that go one way send it the other.
    before = goal['_wag'] - 260 * state['hipx'][0] * .3 - .05 * state['bt'][1]
    for n in range(6):
        follow(state[f'tail{n}'], before, h, 3.1 - .28 * n, .6); before = state[f'tail{n}'][0]


def still():
    s = {k: [v, 0.] for k, v in REST.items()}
    for k in ('midL', 'midR', 'tipL', 'tipR', 'flapL', 'flapR', 'breath', *(f'tail{n}' for n in range(6))): s[k] = [0., 0.]
    return s


def state_of(frame):
    return {k: [v, frame['_v'][k]] for k, v in frame.items() if k != '_v'}


def mix(a, b, w):
    return {k: a[k] + (b[k] - a[k]) * w for k in a if k != '_v'} | {'_v': {k: a['_v'][k] + (b['_v'][k] - a['_v'][k]) * w for k in a['_v']}}


# ---------------------------------------------------------------- the performances

def paw(c, s, x, y, z, head=0., fix=0., wrist=None, curl=None, spread=None, w=1.):
    for k, v in (('x', x), ('y', y), ('z', z)): c[f'p{s}{k}'] += (v - c[f'p{s}{k}']) * w
    for k, v in (('head', head), ('fix', fix), ('wrist', wrist), ('curl', curl), ('spread', spread)):
        if v is not None: c[k + s] += (v - c[k + s]) * w


def both(c, x, y, z, **k):
    paw(c, 'L', -x, y, z, **k); paw(c, 'R', x, y, z, **k)


def ears(c, l, r=None):
    c['earL'] += l; c['earR'] += l if r is None else r


def fold(c, l, r=None):
    c['foldL'] += l; c['foldR'] += l if r is None else r


def hop(c, t, at, high=.07, much=1):
    """Gathers himself, stretches in the air, and the landing gives way once."""
    c['squash'] += much * (.5 * pulse(t, at - .19, .19) - .6 * pulse(t, at + .03, .18) + .7 * pulse(t, at + .30, .18))
    c['hipz'] += high * (-.5 * pulse(t, at - .19, .17) + pulse(t, at + .05, .17))


def toes(c, s, t, w, rate=1.15):
    """One toe after another bends and comes up again, like a wave through the paw."""
    for n in range(3): c[f'd{n}{s}'] += w * (30 + 44 * sin(2 * pi * (rate * t - .17 * (n if s == 'L' else 2 - n))))


def face(c, **k):
    c.update(k)


def idle(t, c, T):
    """Hears something far away, looks for it, rubs a cheek, and is content."""
    hear, seek, rub, glad = hold(t, 1.1, 2.9), hold(t, 4.2, 6.1), hold(t, 7.7, 9.5, .5, .5), hold(t, 10.3, 11.0)
    c['open'] = .83 - .73 * hear - .6 * seek - .5 * rub + .17 * glad
    c['round'] = .25 * seek; c['wide'] = .8 * hear; c['happy'] = .55 * glad; c['low'] = .5 * rub + .35 * glad; c['blush'] = .6 * rub
    c['hr'] += 7 * hear + 10 * rub - 4 * glad; c['hp'] += -4 * hear + 5 * rub; c['bp'] += 3 * seek; c['tailup'] = 8 * hear
    ears(c, 15 * hear - 6 * rub + 7 * glad, 34 * hear - 9 * rub + 9 * glad); c['swivelL'] = 14 * hear - 10 * seek
    ears(c, 16 * pulse(t, 3.5, .1), 0); ears(c, 0, 18 * pulse(t, 6.7, .1))
    paw(c, 'R', .60, -.66, 1.34 + .07 * sin(2 * pi * 2.1 * t), head=1, wrist=-30, curl=18, w=rub); c['shutR'] = .9 * rub
    c['toesL'] = 12 * pulse(t, 5.2, .4) + 12 * pulse(t, 5.9, .4); c['wag'] = 5 + 9 * glad


def stretch(t, c, T):
    """Yawns, stretches both arms, shakes the head awake and smiles."""
    yawn, up, shake, glad = hold(t, 1.6, 3.9, .6, .5), hold(t, 2.3, 3.9, .5, .45), hold(t, 5.6, 6.3, .1, .2), hold(t, 7.2, 8.7)
    c['open'] = .83 - .6 * hold(t, .6, 1.3) + .17 * yawn; c['round'] = .75 * yawn; c['half'] = .55 * hold(t, .4, 1.4); c['shutL'] = c['shutR'] = yawn
    c['hp'] += -13 * yawn + 6 * hold(t, .5, 1.3); c['bp'] += -5 * up; c['hipz'] += .035 * up; c['air'] = 1 + 1.1 * yawn
    both(c, .88, -.42, 1.38 + .03 * sin(20 * t) * up, wrist=-25, spread=1, w=up); c['footL'] += 20 * up; c['footR'] += 20 * up; c['toesL'] += 22 * up; c['toesR'] += 22 * up
    ears(c, -12 * yawn + 9 * glad, -12 * yawn + 14 * glad)
    c['hr'] += 13 * shake * sin(2 * pi * 2.6 * t); c['happy'] = glad; c['low'] = .3 * glad; c['wag'] = 5 + 13 * glad; c['blush'] = .4 * glad


def play(t, c, T):
    """Finds the own tail, follows it, winks at who is watching and drums with both feet."""
    tail, wink, feet = hold(t, 1.0, 3.6), hold(t, 5.0, 6.2), hold(t, 7.2, 9.6)
    c['open'] = .83 - .65 * tail + .17 * feet; c['round'] = .3 * tail; c['wide'] = .6 * tail * (1 - ease((t - 2.4) * 2))
    c['wag'] = 5 + 17 * tail + 7 * feet; c['tailup'] = 14 * tail; c['bt'] -= 4 * tail
    paw(c, 'L', -.70, -.62, .86 + .08 * sin(2 * pi * 1.5 * t), wrist=5, spread=1, w=hold(t, 1.9, 3.3))
    c['shutR'] = hold(t, 5.1, 5.5, .07, .14); c['side'] = .9 * wink; c['hr'] += 9 * wink; c['blush'] = .5 * wink; paw(c, 'R', .66, -.72, 1.10, wrist=-15, curl=12, w=wink)
    beat = sin(2 * pi * 1.25 * t); c['footL'] += 20 * feet * max(0, beat); c['footR'] += 20 * feet * max(0, -beat); c['toesL'] += 14 * feet * max(0, beat); c['toesR'] += 14 * feet * max(0, -beat)
    c['hr'] += 6 * feet * beat; c['hipx'] += .03 * feet * -beat; c['hipz'] += .018 * feet * abs(beat); c['happy'] = .9 * hold(t, 8.2, 9.5)
    ears(c, 8 * tail + 6 * feet * beat, 20 * tail - 10 * feet * beat)


def nuzzle(t, c, T):
    """Both ears go flat with comfort; he rubs along his own paws, first one way and then the other, and one ear comes up to look."""
    cosy, a, z = hold(t, .8, 5.9, .7, .6), hold(t, 1.2, 2.9, .6, .55), hold(t, 3.5, 5.2, .6, .6); up = hold(t, 4.3, 5.3, .16, .5)
    both(c, .40, -.66, 1.06, head=.75, wrist=-4, curl=22, w=cosy); paw(c, 'L', -.52, -.70, 1.20, head=.9, w=a); paw(c, 'R', .52, -.70, 1.20, head=.9, w=z)
    rub = sin(2 * pi * 1.1 * t); c['hr'] += -19 * a + 19 * z + 2.5 * rub * cosy; c['ht'] += -5 * a + 5 * z; c['hp'] += 5 * cosy + 3 * a + 3 * z; c['hipx'] += .035 * z; c['br'] += -3 * a + 3 * z
    c['squash'] += .30 * cosy + .22 * pulse(t, 1.3, .3) + .22 * pulse(t, 3.6, .3); c['happy'] = hold(t, 1.1, 5.0, .3, .3); c['low'] = .45 * hold(t, .7, 6.3); c['blush'] = .9 * cosy; c['open'] = .83 - .45 * cosy; c['bead'] = .5 * hold(t, 5.2, 6.4)
    fold(c, 1.0 * cosy - .5 * a - 1.15 * up, .9 * cosy); c['cam'] = 1.5 * hold(t, .9, 2.8, .6, .6); ears(c, 13 * up, 0); c['loose'] = 1; c['wag'] = 5 + 9 * cosy; c['hr'] += 9 * hold(t, 6.1, 6.5); c['toesL'] += 14 * a; c['toesR'] += 14 * z


def startle(t, c, T):
    """A sound: one ear, then a start with tiny eyes; he looks for it on both sides, it was nothing, and everything lets go."""
    hear, fright, look, relief = hold(t, .6, 1.05), hold(t, 1.32, 2.0, .06, .5), hold(t, 1.9, 3.5, .3, .3), hold(t, 3.9, 5.2, .45, .5)
    c['open'] = .83 - .6 * hear - .3 * fright - .7 * look - .45 * relief; c['round'] = .9 * fright + .7 * hold(t, 3.9, 4.6, .3, .3); c['wide'] = .5 * fright + .3 * look
    c['bead'] = -1.0 * fright - .45 * look + .5 * relief; hop(c, t, 1.38, .055, .8); c['squash'] += -.25 * hold(t, 1.75, 2.1) + .5 * pulse(t, 4.2, .5)
    both(c, .30, -.74, 1.02 + .012 * sin(2 * pi * 9 * t) * fright, curl=26, wrist=6, w=max(fright, .85 * look)); paw(c, 'R', .14, -.72, .80, wrist=18, w=relief)
    ears(c, 15 * hear + 15 * fright + 6 * look, 30 * fright + 12 * look); fold(c, .75 * relief, .7 * relief - .8 * fright); c['swivelL'] = 16 * look * sin(2 * pi * .6 * t)
    c['hp'] += -7 * fright + 8 * relief; c['hr'] += 6 * hear + 9 * relief; c['happy'] = hold(t, 4.35, 5.15); c['blush'] = .8 * relief; c['air'] = 1 + 1.3 * relief; c['loose'] = .8; c['tailup'] = 18 * fright; c['wag'] = 5 - 3 * look + 7 * relief


def peek(t, c, T):
    """Hides behind his paws; one ear stands up, one eye looks out, the other too, and then he is there."""
    hide, one, two, boo = hold(t, .7, 4.0, .4, .16), hold(t, 2.0, 2.75, .25, .22), hold(t, 3.2, 4.0, .25, .3), hold(t, 4.25, 5.6, .14, .5)
    both(c, .385, -.80, 1.66, head=1, wrist=-14, curl=10, spread=.3, w=hide); c['pRz'] -= .30 * one * hide; c['pRx'] += .16 * one * hide
    for s, i in zip(SIDES, (-1, 1)): c[f'p{s}x'] += .26 * i * two * hide; c[f'p{s}z'] -= .26 * two * hide
    both(c, .86, -.56, 1.34, wrist=-30, spread=1, w=boo); c['shutL'] = c['shutR'] = .9 * hold(t, .55, 1.75, .12)
    c['hp'] += 8 * hide - 3 * boo; c['hr'] += -8 * one + 7 * two + 5 * boo; c['bp'] += 3 * hide; c['squash'] += .35 * hide * (1 - .5 * two); hop(c, t, 4.32, .05, .6)
    fold(c, .85 * hide - 1.0 * max(one, two), .8 * hide - .6 * max(two, boo)); ears(c, 15 * one + 10 * two + 8 * boo, 20 * two + 22 * boo); c['hp'] += 3 * pulse(t, 4.45, .3)
    c['open'] = .83 - .55 * hide + .17 * boo; c['bead'] = .6 * max(one, two) + .4 * boo; c['happy'] = hold(t, 4.75, 5.5); c['blush'] = .7 * boo; c['side'] = .5 * one; c['loose'] = .8; c['wag'] = 5 + 8 * two + 12 * boo


def wave(t, c, T):
    """Finds his toes: lets them go one after another, then the other paw too, opens and closes them in turn, and winks."""
    left, right, turns, wink = hold(t, .7, 4.95, .5, .5), hold(t, 2.3, 4.95, .5, .5), hold(t, 3.5, 4.8), hold(t, 5.3, 6.0)
    beat = sin(2 * pi * 1.2 * (t - 3.3)); alone = left * (1 - right)
    for s, i, w, b in (('L', -1, left, beat), ('R', 1, right, -beat)):
        shut = turns * (1 + b) / 2
        paw(c, s, .62 * i, -.84, 1.14 + .05 * turns * b, wrist=-12 + 14 * shut, spread=.9 - .9 * shut, curl=62 * shut, w=w); toes(c, s, t, w * (1 - turns))
    c['hr'] += -10 * alone + 9 * wink + 6 * beat * turns; c['hp'] += 2 * left; c['open'] = .83 - .6 * alone + .1 * right; c['round'] = .45 * alone; c['bead'] = .7 * left * (1 - wink)
    c['squash'] += .18 * abs(beat) * turns; c['shutL'] = hold(t, 5.4, 5.8, .07, .14); c['side'] = -.9 * wink; c['blush'] = .6 * wink; c['low'] = .3 * right
    ears(c, 12 * alone, 18 * right); fold(c, .45 * right * (1 - wink), 0); c['loose'] = .8; c['wag'] = 5 + 9 * right


def ambient(t, c, T):
    """Something nice came up: one ear, both eyes, then a small hop of gladness."""
    see, glad = hold(t, .25, 1.0), hold(t, 1.0, 2.0)
    c['wide'] = .9 * see; c['open'] = .83 - .5 * see + .17 * glad; c['round'] = .5 * see; c['happy'] = glad; c['blush'] = .4 * glad; c['wag'] = 5 + 14 * glad
    ears(c, 15 * see + 8 * glad, 40 * see + 14 * glad); c['hp'] -= 6 * see; c['hr'] += 7 * glad
    c['hipz'] += .05 * pulse(t, 1.15, .18) - .035 * pulse(t, .9, .16) + .03 * pulse(t, 1.6, .16); both(c, .50, -.70, .86, spread=1, wrist=0, w=glad)


def greeting(t, c, T):
    """Recognises the person, waves from the whole arm, and is a little shy afterwards."""
    see, wave, shy = hold(t, .1, .45), hold(t, .6, 2.05, .28, .35), hold(t, 2.25, 2.7)
    c['wide'] = .9 * see; c['open'] = .83 + .17 * wave - .5 * shy; c['happy'] = hold(t, 1.0, 1.9) ; c['blush'] = .7 * shy; c['low'] = .5 * shy
    swing = sin(2 * pi * 2.1 * (t - .6)); paw(c, 'R', .93 + .13 * swing, -.60, 1.30 + .03 * abs(swing), wrist=-34, spread=1, w=wave); c['hr'] -= 8 * wave + 2 * swing * wave; c['br'] -= 3 * wave; c['hipx'] -= .04 * wave
    paw(c, 'L', -.22, -.74, .74, w=.8 * wave); c['hp'] += 7 * shy; hop(c, t, .62, .05); c['bead'] = .5 * hold(t, .1, 2.0); fold(c, .7 * shy, .5 * shy); c['loose'] = .6; ears(c, 14 * see + 6 * wave, 30 * see + 20 * wave - 10 * shy); c['wag'] = 5 + 15 * wave


def thinking(t, c, T):
    """Paw at the chin, eyes up and away; weighs two answers, doubts one, and nearly has it."""
    doubt, near = hold(t, 2.6, 3.6), hold(t, 4.5, 5.3)
    c['open'] = .12 * near; c['side'] = .75 - 1.5 * hold(t, 1.9, 3.7); c['half'] = .42 * doubt; c['wide'] = .8 * near; c['frown'] = .35 * doubt
    tap = pulse(t % .5, .25, .12) * hold(t, .7, 1.9)
    paw(c, 'R', .22, -.80, 1.15 + .05 * tap, head=.9, wrist=-8 + 8 * tap, curl=32); paw(c, 'L', .10, -.74, .70, wrist=30, curl=14)
    c['hr'] += 6 - 9 * doubt; c['hp'] -= 2; ears(c, 3 - 12 * doubt + 16 * near, 6 - 14 * doubt + 34 * near); c['swivelL'] = 10 * sin(2 * pi * t / T); c['wag'] = 3; c['tailup'] = 10 * near


def waiting(t, c, T):
    """Looks for it on both sides, drums with a paw, sighs, and stays friendly."""
    drum, sigh = hold(t, 3.1, 4.7), hold(t, 5.5, 6.7, .5, .5)
    c['open'] = .10 + .25 * sigh; c['round'] = .6 * sigh; c['half'] = .35 * sigh; c['hp'] += 5 * sigh; c['hipz'] -= .03 * sigh; c['air'] = 1 + .9 * sigh; c['side'] = .4
    paw(c, 'R', .36, -.60, .56 + .07 * max(0, sin(2 * pi * 2.5 * t)) * drum, wrist=32, curl=10); paw(c, 'L', -.24, -.72, .72)
    c['footR'] += 16 * max(0, sin(2 * pi * 1.25 * t)) * hold(t, .6, 2.2); ears(c, 4 - 10 * sigh + 9 * drum, 8 - 12 * sigh + 20 * drum); c['wag'] = 4


def reading(t, c, T):
    """Eyes run along the lines and jump back; something surprises him, something amuses him; he turns the page."""
    wow, fun, page = hold(t, 2.5, 3.3), hold(t, 3.7, 4.7), hold(t, 5.2, 5.75, .25, .25)
    c['tool'] = .02 * sin(2 * pi * t / T); c['toolr'] = 2 * sin(2 * pi * t / T + 1)
    both(c, .58, -.90, .58, fix=1, wrist=20, curl=26); paw(c, 'R', .05, -.98, .80, fix=1, wrist=10, curl=10, w=page)
    c['hp'] += 10 - 5 * wow; c['open'] = .06 + .5 * wow + .6 * fun; c['round'] = .9 * wow; c['wide'] = .9 * wow; c['happy'] = .85 * hold(t, 4.0, 4.6); c['low'] = .4 * fun; c['half'] = .16 * (1 - wow)
    c['hr'] += 5 * fun; ears(c, -6 + 20 * wow + 6 * fun, -4 + 36 * wow); c['wag'] = 3 + 8 * fun


def writing(t, c, T):
    """Writes three strokes, looks up for the word, finds it and goes on faster."""
    seek, found = hold(t, 2.4, 3.5), hold(t, 3.8, 4.2)
    stroke = (1 - seek); u = (t % 1.25) / 1.25; c['tool'] = 0
    c['penx'] = -.02 + (.19 * (2 * min(u / .8, 1) - 1) if u < .8 else .19 - .38 * ease((u - .8) / .2)) * stroke; c['penz'] = .03 * sin(2 * pi * 5 * t) * stroke * (u < .8) + .05 * ease((u - .8) / .08) * ease((1 - u) / .08) * stroke + .10 * seek
    paw(c, 'L', -.41, -.66, .47, fix=1, wrist=26, curl=12); c['hp'] += 12 - 9 * seek - 3 * found; c['hr'] += -5 * seek + 4; c['open'] = .05 + .5 * found; c['side'] = .6 * stroke * (1 - found); c['low'] = .22 * stroke
    c['wide'] = .8 * found; ears(c, -5 + 24 * found + 5 * seek, -5 + 36 * found); c['wag'] = 3 + 6 * found


def searching(t, c, T):
    """The glass goes ahead of the eye; he leans after it, finds something and looks closer."""
    close = hold(t, 3.9, 5.1); c['tool'] = 0; c['lens'] = .55 + .45 * close
    sweep = .17 * sin(2 * pi * t / T * 2) * (1 - close); c['toolx'] = sweep; c['tooly'] = -.05 * close; c['toolr'] = 5 * sin(2 * pi * t / T * 2 - .5) * (1 - close)
    paw(c, 'L', -.56, -.89, 1.13, fix=1, wrist=8, curl=34); paw(c, 'R', .36, -.66, .56, wrist=26)
    c['bp'] += 2 + 4 * close; c['hr'] += 30 * sweep - 6 * close; c['open'] = .08 + .62 * close; c['round'] = .8 * close; c['wide'] = .5 + .5 * close; c['shutR'] = .55 * close
    c['hipx'] += .22 * sweep; ears(c, 8 + 10 * close, 14 + 24 * close); c['wag'] = 4 + 9 * close


def splash(t, c, T):
    """The launch has under two seconds: the glass comes up, one large eye looks through it, and he is glad to see you."""
    up = ease((t - .10) / .30); look = hold(t, .62, 1.22, .24, .26); glad = ease((t - 1.24) / .22)
    c['tool'] = -2.65 * (1 - up); c['lens'] = (.55 + .45 * look) * up; c['tooly'] = -.05 * look; c['toolr'] = 6 * (1 - up) - 3 * glad
    c['pLx'] += (-.56 - c['pLx']) * up; c['pLy'] += (-.89 - c['pLy']) * up; c['pLz'] += (1.13 - c['pLz']) * up; c['fixL'] = up; c['wristL'] += (8 - c['wristL']) * up; c['curlL'] = 34 * up
    c['bp'] += 4 * hold(t, .0, .14, .1, .2) + 4 * look - 2 * glad; c['hr'] += -5 * look + 7 * glad; c['hp'] -= 3 * glad
    c['open'] = .5 - .1 * look + .6 * glad; c['round'] = .8 * look; c['wide'] = look; c['shutR'] = .5 * look; c['happy'] = .9 * glad; c['blush'] = .5 * glad
    ears(c, 8 + 12 * look + 6 * glad, 12 + 26 * look + 10 * glad); c['wag'] = 5 + 9 * glad


def listening(t, c, T):
    """A paw behind the upright ear; nods when something is clear, and the ear turns to the voice."""
    nod = pulse(t, 2.0, .22) + .7 * pulse(t, 2.5, .2) + pulse(t, 5.1, .22); more = hold(t, 3.3, 4.3)
    paw(c, 'L', -.90, -.42, 1.60 + .03 * more, head=.8, wrist=-20, curl=16, spread=.6); paw(c, 'R', .30, -.70, .68)
    c['hr'] += 9 + 4 * more; c['bp'] += 3 * more; c['hp'] += 9 * nod; c['open'] = .10 + .3 * hold(t, 4.9, 5.6); c['wide'] = .25 + .5 * more; c['low'] = .3 * hold(t, 4.9, 5.7); c['side'] = .25
    ears(c, 17 + 6 * sin(2 * pi * t / T * 2), 24 + 16 * more); c['swivelL'] = 16 * sin(2 * pi * t / T + .6); c['wag'] = 4 + 5 * nod


WORDS = []
def words(T):
    """Syllables with pauses between the phrases, the same in every round."""
    if WORDS: return WORDS
    r = random.Random(7); t = .12
    for phrase in (9, 6, 10):
        for k in range(phrase):
            d = r.uniform(.12, .19); WORDS.append((t, d, r.choice((.45, .7, .95, .35, .6)), r.choice((0, 0, .75, 0, .4)), k % 3 == 0)); t += d
        t += .42
    f = (T - .05) / t
    WORDS[:] = [(a * f, d * f, o, q, s) for a, d, o, q, s in WORDS]
    return WORDS


def speaking(t, c, T):
    """Tells it with the mouth, the paws and the brows of his ears: a beat on every stress, rest between phrases."""
    c['open'] = .04; stress = 0
    for a, d, o, q, s in words(T):
        k = sin(pi * (t - a) / d) if a <= t < a + d else 0
        c['open'] += o * k; c['round'] += q * k; stress += pulse(t, a + .05, .15) if s else 0
    first, second = hold(t, .1, 1.7), hold(t, 3.6, 5.5)
    paw(c, 'R', .70, -.68, .86 + .12 * stress, wrist=-6 - 14 * stress, spread=.8, w=max(first, second)); paw(c, 'L', -.66, -.68, .84 + .12 * stress, wrist=-4 - 14 * stress, spread=.8, w=max(hold(t, 2.0, 3.2), second))
    c['hp'] += 5 * stress; c['hipz'] -= .01 * stress; c['low'] = .25; c['happy'] = .8 * hold(t, 5.5, 5.8, .12, .12); ears(c, 5 + 7 * stress, 8 + 15 * stress); c['wag'] = 7


def translating(t, c, T):
    """Hears the one card, says it over on the other."""
    say = hold(t, 3.15, 5.5); c['tool'] = .03 * sin(2 * pi * t / T * 2)
    both(c, .44, -.94, .52, fix=1, wrist=12, curl=20); c['pRz'] += .10 * say; c['pLz'] += .10 * hold(t, .2, 2.6); c['toolr'] = 3 * sin(2 * pi * t / T)
    k = sin(2 * pi * 3.5 * t); c['open'] = .06 + say * (.45 + .4 * k); c['round'] = .4 * say * max(0, sin(2 * pi * 1.5 * t)); c['hr'] += 5 - 9 * say
    ears(c, 15 - 10 * say, 6 + 12 * say); c['wag'] = 5


def dreaming(t, c, T):
    """Eyes shut and smiling; the paws hold a dream, the ears follow it."""
    far = sin(2 * pi * t / T); c['shutL'] = c['shutR'] = 0; c['happy'] = 1; c['open'] = .42 + .22 * hold(t, 4.8, 6.0, .5, .6); c['blush'] = .55
    both(c, .19, -.72, .87 + .03 * far, wrist=12, curl=24); c['hp'] += 7 - 3 * far; c['hr'] += 8 * far; c['br'] += 3 * sin(2 * pi * t / T - .7)
    ears(c, -7 + 6 * far + 12 * pulse(t, 5.1, .14), -12 + 8 * far); c['footR'] += 8 * hold(t, 2.5, 3.4, .5, .5); c['toesR'] = 14 * hold(t, 2.6, 3.3, .4, .4); c['wag'] = 6; c['air'] = 1.5


def sleeping(t, c, T):
    """Head sinks with every breath; an ear and a paw twitch; he nearly wakes and sleeps on."""
    stir = hold(t, 4.9, 5.7, .35, .6); c['shutL'] = c['shutR'] = 1; c['open'] = .05 + .10 * sin(2 * pi * t / T * 2); c['round'] = .35
    both(c, .20, -.72, .86, wrist=22, curl=34); c['hp'] += 13 - 6 * stir; c['hr'] += -13 + 5 * stir; c['br'] -= 3; c['hipz'] -= .03; c['air'] = 2.1; c['cam'] = 1
    ears(c, -14 + 14 * pulse(t, 2.4, .1) + 10 * stir, -14 + 20 * pulse(t, 2.55, .1)); c['curlR'] += 18 * pulse(t, 2.9, .14); c['toesL'] = 16 * pulse(t, 3.4, .2); c['wag'] = 2


def remembering(t, c, T):
    """Searches above for it, there it is, and keeps it against the heart."""
    seek, got, keep = hold(t, .2, 1.2), hold(t, 1.4, 1.9, .12), hold(t, 2.0, 2.8)
    paw(c, 'L', -.72, -.60, 1.58, head=.8, wrist=-10, curl=20, w=seek); both(c, .13, -.66, .80, wrist=20, curl=16, w=max(.0, keep))
    c['open'] = .83 - .75 * seek + .1 * got - .3 * keep; c['side'] = .7 * seek; c['wide'] = got; c['round'] = .4 * got; c['happy'] = keep; c['blush'] = .7 * keep
    ears(c, 3 * seek + 20 * got, 4 * seek + 42 * got + 4 * keep); c['hr'] += 7 * seek - 6 * keep; c['hp'] += 4 * keep; c['hipz'] += .04 * pulse(t, 1.45, .15); c['wag'] = 5 + 14 * keep


def completed(t, c, T):
    """Crouches, throws both arms up, lands softly and beams."""
    down, up, glad = pulse(t, .22, .22), hold(t, .45, 1.7, .2, .4), hold(t, 1.9, 2.5)
    hop(c, t, .52, .06, .75); hop(c, t, 1.18, .05, .55); c['hipz'] += .03 * pulse(t, 1.72, .16); c['squash'] += .25 * glad; fold(c, .9 * down + .45 * glad, .6 * down); c['loose'] = .8; c['bead'] = .5 * up; c['bp'] += 4 * down
    swing = sin(2 * pi * 2 * t); paw(c, 'L', -.90, -.48, 1.42 + .05 * swing, wrist=-30, spread=1, w=up); paw(c, 'R', .90, -.48, 1.42 - .05 * swing, wrist=-30, spread=1, w=up); both(c, .24, -.72, .80, w=glad)
    c['open'] = .83 + .17 * up; c['happy'] = hold(t, .5, 2.4); c['blush'] = .8 * max(up, glad); c['hp'] += 7 * down - 7 * up; c['hr'] += 4 * swing * up + 6 * glad; ears(c, -9 * down + 15 * up, -12 * down + 36 * up); c['wag'] = 5 + 18 * up; c['footL'] += 14 * up; c['footR'] += 14 * up


def error(t, c, T):
    """Startled, then sorry: ears fall, a paw goes to the head, and he looks up to see whether it is all right."""
    jolt, sorry, ask = hold(t, .12, .5, .1, .2), hold(t, .9, 2.35, .5, .5), hold(t, 1.7, 2.45)
    c['wide'] = jolt; c['round'] = .8 * jolt; c['open'] = .83 - .75 * sorry - .2 * jolt; c['frown'] = .9 * sorry * (1 - .5 * ask); c['sad'] = sorry; c['tear'] = hold(t, 1.2, 2.3, .4, .3)
    c['bead'] = -.9 * jolt + .35 * ask; fold(c, .95 * sorry - .25 * ask, .8 * sorry); c['squash'] = -.5 * jolt + .30 * sorry; c['loose'] = .7
    c['hipz'] += .05 * pulse(t, .18, .14) - .03 * sorry; c['hp'] += -8 * jolt + 8 * sorry * (1 - ask); c['hr'] += -8 * sorry; c['cam'] = .5 * sorry
    paw(c, 'R', .62, -.50, 2.03 + .04 * sin(2 * pi * 2.2 * t), head=1, wrist=-24, curl=24, w=sorry); paw(c, 'L', -.16, -.74, .74, curl=20, w=sorry); ears(c, 14 * jolt - 19 * sorry, 36 * jolt - 20 * sorry); c['wag'] = 5 - 4 * sorry; c['tailup'] = -10 * sorry


def cancelled(t, c, T):
    """All right: lets go, a small nod, and is there again."""
    stop, nod = hold(t, .15, 1.5), pulse(t, .75, .25) + .7 * pulse(t, 1.2, .2)
    both(c, .17, -.76, .72, wrist=24, curl=18, w=stop); c['open'] = .83 - .78 * stop; c['side'] = -.5 * stop; c['half'] = .22 * stop; c['hp'] += 9 * nod; c['hipz'] -= .02 * stop; ears(c, -7 * stop, -7 * stop); fold(c, .5 * stop, .4 * stop); c['squash'] = .22 * stop; c['wag'] = 5 - 2 * stop; c['low'] = .25 * hold(t, 1.2, 1.8)


def typing(t, c, T):
    """Types in bursts, looks along the screen, stops to read, and smiles at a line that works."""
    read, works = hold(t, 2.5, 3.4), hold(t, 4.6, 5.3); c['desk'] = 0; c['lid'] = 104; busy = 1 - read
    for s, i, off in (('L', -1, 0), ('R', 1, .5)):
        u = (t * 3.5 + off) % 1; n = int(t * 3.5 + off); x = .30 + .09 * sin(n * 2.4)
        paw(c, s, i * x, -.56, .34 + .09 * sin(pi * u) * busy, fix=1, wrist=24 - 16 * sin(pi * u) * busy, curl=12)
    c['hp'] += 6 - 4 * read; c['open'] = .07 + .5 * works; c['low'] = .3 * busy; c['side'] = .35 * busy; c['wide'] = .5 * read; c['happy'] = .9 * hold(t, 4.75, 5.15); c['hr'] += 5 * read; ears(c, 2 + 12 * works, 4 + 10 * read + 20 * works); c['wag'] = 3 + 9 * works


def opening(t, c, T):
    """The laptop comes up, he leans in and lifts the lid."""
    typing(0, c, T); c['lid'] = 104 * ease((t - .42) / .42); w = 1 - ease((t - .86) / .2); c['desk'] = -1.1 * (1 - ease(t / .3)); c['rimL'] = hold(t, .36, .86, .16, .16); paw(c, 'L', -.45, -.72, .60, fix=1, w=w * (1 - c['rimL'])); paw(c, 'R', .40, -.62, .52, w=w); c['bp'] += 5 * w; c['wide'] = .5 * w


def closing(t, c, T):
    """Reads the last line, puts the lid down and is free again."""
    gone = ease((t - .62) / .25); c['lid'] = 104 * (1 - ease((t - .14) / .36)); c['desk'] = -1.1 * gone; c['rimL'] = hold(t, .1, .52, .1, .14); c['hp'] += 5 * (1 - gone); c['open'] = .5; c['bp'] += 4 * hold(t, .1, .5)
    for s in SIDES: paw(c, s, (-1 if s == 'L' else 1) * .36, -.58, .52, w=1 - gone)


def web(t, c, T):
    """In Graph he leaps from thread to thread: gathers himself, flies with everything spread, gives way and is glad. The app moves him."""
    down, fly, glad = hold(t, .28, .40, .14, .1), hold(t, .60, .84, .16, .14), hold(t, 1.25, 1.75, .2, .25)
    c['squash'] += .55 * down - .55 * fly + .6 * pulse(t, 1.06, .16); c['hp'] += 8 * down - 8 * fly; c['loose'] = .8
    both(c, .80, -.50, 1.36, wrist=-28, spread=1, w=fly); both(c, .88, -.48, 1.42, wrist=-30, spread=1, w=glad)
    c['footL'] += 30 * fly + 8 * glad; c['footR'] += 30 * fly + 8 * glad; c['toesL'] += 16 * fly; c['toesR'] += 16 * fly
    fold(c, .7 * down - .2 * fly, .5 * down); ears(c, -10 * fly + 9 * glad, 24 * fly + 18 * glad); c['tailup'] = 16 * fly
    c['open'] = .83 + .17 * max(fly, glad); c['wide'] = .5 * fly; c['happy'] = glad; c['blush'] = .5 * glad; c['wag'] = 5 + 9 * glad


# One picture for Graph, twenty moments in rows of five: 0 rest, 1-3 a blink, 4-15 the leap, 16-19 glad.
WEB = Act(web, 3, True, blinks=(2.5,), breaths=1)
WEB_MOMENTS = (0, 79, 81, 84, *range(8, 44, 3), 44, 48, 52, 56)


ACTS = dict(
    Idle=Act(idle, 12, True, gaze=((0, 0, 0), (1.0, -.55, .25), (3.0, 0, 0), (4.1, .9, .1), (5.3, .7, -.45), (6.3, 0, 0), (9.9, -.15, .1), (10.9, 0, 0)), weight=((0, 0), (1.3, -.8), (3.7, .9), (6.9, 0), (7.6, -.7), (10.2, 0)), blinks=(.5, 3.02, 4.08, 6.3, 9.95, 11.3)),
    IdleStretch=Act(stretch, 10, False, gaze=((0, 0, 0), (.5, .3, -.5), (1.5, 0, .3), (4.4, 0, 0), (7.0, -.35, .2), (9, 0, 0)), weight=((0, 0), (.6, .5), (2.1, 0), (6.8, -.8), (9, 0)), blinks=(.35, 4.7, 5.0, 6.6, 9.1), breaths=3),
    IdlePlay=Act(play, 10.5, False, gaze=((0, 0, 0), (.9, -1, -.15), (1.9, -.7, -.7), (2.7, -1, 0), (3.8, 0, 0), (7.0, .25, -.6), (8.1, 0, 0)), weight=((0, 0), (1.0, .8), (3.9, 0), (4.9, -.8), (6.5, 0)), blinks=(.6, 3.82, 6.8, 10.0), breaths=3),
    IdleNuzzle=Act(nuzzle, 7, False, gaze=((0, 0, 0), (.6, -.3, -.3), (5.3, .3, .2), (6.2, 0, 0)), weight=((0, 0), (1.0, -.5), (3.4, .5), (5.6, 0)), blinks=(.62, 5.35, 6.5), breaths=2),
    IdleStartle=Act(startle, 6, False, gaze=((0, 0, 0), (.6, .7, .4), (1.3, 0, .1), (1.95, -1, .1), (2.75, 1, .1), (3.6, 0, 0)), weight=((0, 0), (1.9, .6), (2.75, -.6), (3.7, 0)), blinks=(.55, 2.74, 3.65, 5.45), breaths=2),
    IdlePeek=Act(peek, 6.5, False, gaze=((0, 0, 0), (2.0, .2, 0), (3.1, -.1, .1), (4.2, 0, .1)), weight=((0, 0), (1.9, -.5), (4.1, 0)), blinks=(.5, 2.4, 3.6, 5.8), breaths=2),
    IdleWave=Act(wave, 6.75, False, gaze=((0, 0, 0), (.6, -.9, -.35), (2.4, .9, -.35), (3.4, 0, 0), (4.0, -.5, -.3), (4.5, .5, -.3), (5.1, 0, 0)), weight=((0, 0), (.6, .5), (2.4, -.5), (5.0, 0)), blinks=(.58, 2.38, 5.05, 6.3), breaths=2),
    Ambient=Act(ambient, 2.5, False, gaze=((0, 0, 0), (.15, .4, .7), (1.0, 0, .1), (2.0, 0, 0)), blinks=(.12, 2.15)),
    Greeting=Act(greeting, 3.25, False, gaze=((0, 0, .1), (2.3, -.4, -.4), (2.75, 0, 0)), weight=((0, 0), (.6, -.7), (2.1, 0)), blinks=(.5, 2.3)),
    Thinking=Act(thinking, 6, True, gaze=((0, .55, .8), (1.3, .2, .95), (2.4, -.7, .55), (3.7, -.2, .9), (4.4, 0, .5), (5.4, .55, .8)), weight=((0, .5), (2.3, -.6), (4.2, .5)), blinks=(1.28, 2.4, 3.72, 5.4), enter=.875),
    Waiting=Act(waiting, 8, True, gaze=((0, 0, 0), (.7, -.95, .1), (2.3, .95, .1), (3.9, .3, -.5), (5.2, 0, .7), (6.9, 0, 0)), weight=((0, 0), (.6, -.9), (2.4, .9), (5.3, 0)), blinks=(.68, 2.32, 3.9, 6.9, 7.5), enter=.75),
    Reading=Act(reading, 6.5, True, gaze=tuple((a, x, -.62) for a, x in ((0, -.5), (.35, -.15), (.7, .2), (1.0, .5), (1.35, -.5), (1.7, -.1), (2.05, .35), (2.4, -.1))) + ((3.5, -.4, -.6), (3.9, .1, -.5), (4.8, -.5, -.66), (5.2, .5, -.5), (5.8, -.5, -.5)), weight=((0, .25), (3.4, -.35)), blinks=(1.36, 3.5, 5.2, 6.1), enter=1.),
    Writing=Act(writing, 5, True, gaze=((0, .2, -.75), (2.35, -.55, .85), (3.1, -.2, .95), (3.7, .2, -.6)), weight=((0, .5), (2.3, -.4), (3.8, .5)), blinks=(1.1, 2.36, 3.7), enter=1.),
    Searching=Act(searching, 6, True, gaze=((0, -.25, -.1), (.5, .5, -.1), (1.6, -.8, 0), (2.8, .5, .1), (3.7, -.6, -.15), (5.3, -.25, -.1)), weight=((0, -.3),), blinks=(1.6, 3.68, 5.3), enter=1.125),
    Splash=Act(splash, 2.5, False, gaze=((0, 0, 0), (.08, -.5, -.5), (.5, -.1, 0), (1.2, 0, 0)), weight=((0, 0), (.3, -.35), (1.24, .2)), blinks=(.5,), wags=5, end='Searching'),
    Listening=Act(listening, 6, True, gaze=((0, .25, .1), (1.7, 0, 0), (3.2, -.35, .25), (4.6, .15, 0)), weight=((0, -.7), (3.1, -.25)), blinks=(1.68, 3.3, 5.0), enter=.875),
    Speaking=Act(speaking, 6, True, gaze=((0, 0, 0), (1.9, -.4, .15), (3.0, 0, 0), (4.4, .35, .1), (5.3, 0, 0)), weight=((0, .6), (1.9, -.6), (3.6, 0)), blinks=(1.9, 3.3), enter=.5),
    Translating=Act(translating, 6, True, gaze=((0, -.8, -.45), (2.0, -.5, -.3), (2.9, .8, -.4), (4.0, 0, 0), (5.0, .6, -.3)), weight=((0, -.6), (2.9, .6)), blinks=(2.9, 4.0, 5.8), enter=1.),
    Dreaming=Act(dreaming, 8, True, weight=((0, .3), (4, -.3)), breaths=2, enter=1., wags=5),
    Sleeping=Act(sleeping, 8, True, weight=((0, -.3),), breaths=2, enter=1.25, wags=3, calm=.8),
    Remembering=Act(remembering, 3.25, False, gaze=((0, 0, 0), (.1, -.6, .9), (.8, .3, .95), (1.35, 0, .2), (2.9, 0, 0)), weight=((0, 0), (.2, .6), (1.4, 0)), blinks=(.1, 1.3)),
    Completed=Act(completed, 3., False, gaze=((0, 0, 0), (.4, 0, .4), (1.8, 0, 0))),
    Error=Act(error, 3.25, False, gaze=((0, 0, 0), (.1, 0, .2), (.7, -.5, -.7), (1.7, .1, .45), (2.7, 0, 0)), weight=((0, 0), (.7, .5), (2.6, 0)), blinks=(.62, 1.68, 2.75)),
    Cancelled=Act(cancelled, 2.25, False, gaze=((0, 0, 0), (.15, .4, -.3), (.9, 0, 0)), blinks=(.15, 1.5)),
    Typing=Act(typing, 6, True, gaze=((0, -.4, -.6), (.8, .1, -.6), (1.7, .45, -.6), (2.5, -.4, -.3), (2.9, .3, -.3), (3.5, -.3, -.6), (4.5, 0, -.5), (5.4, .3, -.6)), weight=((0, .2), (3, -.2)), blinks=(1.7, 2.5, 3.5, 5.4)),
    Open=Act(opening, 1.25, False, gaze=((0, -.2, -.6),), blinks=(.2,), end='Typing'),
    Close=Act(closing, 1., False, gaze=((0, -.2, -.5), (.55, 0, 0)), blinks=(.5,), start='Typing'),
)


def clips():
    """{clip: frames}. Every clip begins where the one before it can end."""
    out = {}
    def loop(name):
        act = ACTS[name]; state = still()
        simulate(act, state, act.seconds * 2)
        # Two rounds are enough for the slowest spring; what is left goes over the last half second.
        a = simulate(act, state, act.seconds); tail = simulate(act, state, .5); n, m = len(a), len(tail)
        gap = {k: tail[0][k] - a[0][k] for k in a[0] if k != '_v'}
        for k in range(m):
            w = ease((k + 1) / (m + 1)); f = a[n - m + k]
            for q, d in gap.items(): f[q] -= d * w
        return a
    out['Idle'] = loop('Idle'); rest = out['Idle'][0]
    def until(frames, goal, seconds):
        """The last moments melt into the first picture of what follows."""
        m, n = round(seconds * FPS), len(goal)
        for k in range(m):
            i = len(frames) - m + k; frames[i] = mix(frames[i], goal[(k - m) % n], ease((k + 1) / (m + 1)))
        return frames
    for name, act in ACTS.items():
        if name == 'Idle': continue
        if act.loop:
            out[name] = loop(name)
            if act.enter:
                # The magnifying glass is the tallest tool and waits deeper below the picture.
                low = -2.65 if name == 'Searching' else REST['tool']
                def coming(t, act=act, low=low):
                    w = ease(t / (act.enter * .45)); a, r = act.at(t - act.enter), dict(REST, tool=low)
                    return {k: r[k] + (a[k] - r[k]) * w for k in r}
                out[name + 'In'] = until(simulate(act, state_of(rest) | {'tool': [low, 0.]}, act.enter, -act.enter, lambda t, c=coming, e=act.enter: c(t + e)), out[name], min(.5, act.enter * .55))
    for name, act in ACTS.items():
        if name == 'Idle' or act.loop: continue
        first = out[act.start][0] if act.start else rest
        begin = state_of(first) | ({'tool': [-2.65, 0.]} if name == 'Splash' else {})
        out[name] = until(simulate(act, begin, act.seconds), out[act.end or 'Idle'], .35 if act.end or act.start else .5)
    return out


def check(out):
    """No joint jumps, neither in a clip nor from one clip to the next."""
    size = dict(p=.16, h=6, b=3, hip=.03, tool=.42, desk=.35, ear=14, fold=.3, squash=.3, tip=16, mid=14, tail=14)
    worst = {}
    def step(a, b, where):
        for k in a:
            if k == '_v': continue
            for p, most in size.items():
                if (k == p or k.startswith(p)) and k not in ('happy', 'half', 'bead', 'headL', 'headR', 'blush', 'penx', 'penz', 'toolr', 'breath'):
                    d = abs(a[k] - b[k]); worst[p] = max(worst.get(p, (0,)), (d / most, where, k)); assert d < most, (where, k, d)
                    break
    for name, f in out.items():
        for k in range(1, len(f)): step(f[k - 1], f[k], f'{name} {k}')
        act = ACTS.get(name)
        step(f[-1], out[name[:-2] if name.endswith('In') else name if act and act.loop else (act.end or 'Idle')][0], name + ' end')
    return worst


if __name__ == '__main__':
    made = clips(); print({k: len(v) for k, v in made.items()}, sum(map(len, made.values()))); print(check(made))
