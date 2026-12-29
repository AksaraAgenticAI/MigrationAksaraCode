package my.aksara.nativeapp.feature.chat;

import java.util.Arrays;
import java.util.Random;

import static java.lang.Math.*;

/** A bounded pane of water. Red is the height in 1/28 units, green the cleared condensation. */
final class RainField {
    private static final double STEP = 1.0 / 90;
    private static final int CELL = 28;
    private final Random random = new Random(12117);
    private final Drop[] drops = new Drop[3200];
    private final int columns;
    private final int[] buckets;
    private final float[] film, clear;
    final int[] pixels;
    final int width, height;
    private final float scale, w, h;
    private double last = Double.NaN, debt, time;
    private float lastX, lastY;
    private boolean pressed;
    private int count;

    private static final class Drop {
        float x, y, radius, vx, vy, phase, grip, age, run, wobble;
        int next;
    }

    RainField(int width, int height) {
        this.width = width;
        this.height = height;
        scale = (float)sqrt(width * height / 648000.0);
        w = width / scale;
        h = height / scale;
        columns = (int)ceil(w / CELL) + 4;
        buckets = new int[columns * ((int)ceil(h / CELL) + 4)];
        pixels = new int[width * height];
        film = new float[pixels.length];
        clear = new float[pixels.length];
        for (int i = 0; i < 1950; i++) {
            float u = random.nextFloat();
            spawn(random.nextFloat()*w, random.nextFloat()*h, .48f + u*u*u*4.65f, 0, 2);
        }
        for (int i = 0; i < 21; i++) {
            spawn(random.nextFloat()*w, random.nextFloat()*h, 5 + random.nextFloat()*5, random.nextFloat()*125, 2);
        }
    }

    private void spawn(float x, float y, float r, float speed, float age) {
        if (count == drops.length) return;
        Drop d = drops[count];
        if (d == null) drops[count] = d = new Drop();
        count++;
        d.x = x;
        d.y = y;
        d.radius = r;
        d.vy = speed;
        d.vx = d.run = 0;
        d.age = age;
        d.phase = random.nextFloat()*6.283f;
        d.grip = 5.6f + random.nextFloat()*3.5f;
        d.wobble = random.nextFloat()*2;
    }

    private static float square(float x) { return x*x; }

    // A swept contact pushes water to the rim even if drag events arrive far apart.
    private void wipe(float x, float y) {
        float dx = pressed ? x - lastX : 0, dy = pressed ? y - lastY : 0;
        float length = (float)hypot(dx, dy);
        int steps = max(1, (int)ceil(length / 9));
        for (int s = steps - 1; s >= 0; s--) {
            float cx = x - dx*s/steps, cy = y - dy*s/steps;
            float r = 48 + 2*(float)sin(.061*cx);
            stamp(cx, cy, r+3, r+3, 1, clear);
            for (int i = 0; i < count; i++) {
                Drop d = drops[i];
                float a = d.x-cx, b = d.y-cy, q = a*a+b*b;
                if (q >= r*r) continue;
                if (d.radius < 1.85f) {
                    d.radius = 0;
                    continue;
                }
                float push = r/(float)sqrt(q+.001f);
                d.x = cx+a*push;
                d.y = cy+b*push;
                d.vx = max(-105, min(105, dx*6));
                d.vy = max(-85, min(168, dy*5));
                d.wobble = 1;
            }
            if (length > 1) for (int side = -1; side <= 1; side += 2) {
                float k = side*(r+random.nextFloat()*4)/length;
                spawn(cx-dy*k, cy+dx*k, .7f+random.nextFloat()*2, 0, 1);
            }
        }
        lastX = x;
        lastY = y;
    }

    /** Fixed steps on both drawing clocks. A hidden window never builds a simulation backlog. */
    void advance(double seconds, float[] finger, float tilt) {
        double elapsed = Double.isNaN(last) ? 0 : max(0, min(.067, seconds-last));
        last = seconds;
        if (finger != null) wipe(max(0, min(1, finger[0]))*w, max(0, min(1, finger[1]))*h);
        pressed = finger != null;
        debt += elapsed;
        while (debt + 1e-9 >= STEP) {
            step(tilt);
            debt -= STEP;
        }
        float dry = (float)exp(-.93*elapsed), mist = (float)exp(-.23*elapsed);
        for (int k = 0; k < pixels.length; k++) {
            film[k] *= dry;
            clear[k] *= mist;
            pixels[k] = 0xff000000 | ((int)(film[k]*28) << 16) | ((int)(clear[k]*255) << 8);
        }
        for (int i = 0; i < count; i++) {
            Drop d = drops[i];
            float r = d.radius*min(1, .32f+d.age*10);
            if (r < .3f) continue;
            float stretch = 1+max(0,d.vy)*.00124f;
            if (d.wobble > .01f) stretch += .11f*d.wobble*(float)sin(d.age*29);
            stamp(d.x, d.y, r/(float)sqrt(stretch), r*stretch, .58f*r, null);
            if (d.vy > 40) stamp(d.x-d.vx*.019f, d.y-r*stretch*.75f, r*.64f, r*stretch*.96f, .38f*r, null);
        }
    }

    private void step(float tilt) {
        time += STEP;
        float dt = (float)STEP;
        int arrivals = (int)((200+30*sin(time*1.7)+18*sin(time*3.19))*dt + random.nextFloat());
        for (int i = 0; i < arrivals; i++) {
            float x = random.nextFloat()*w, y = random.nextFloat()*h;
            float r = .55f + square(square(random.nextFloat()))*5.15f;
            if (random.nextFloat() < .022f) {
                r = 6+random.nextFloat()*4.5f;
                y *= .78f;
            }
            spawn(x, y, r, 0, 0);
            if (r > 4.6f) for (int j = 0; j < 4; j++) {
                spawn(x+(random.nextFloat()-.5f)*r*5, y+(random.nextFloat()-.5f)*r*4, .45f+random.nextFloat()*.9f, 0, 0);
            }
        }
        if (random.nextFloat() < dt*2.4f) spawn(random.nextFloat()*w, -14, 7+random.nextFloat()*4, 45, 1);
        Arrays.fill(buckets, -1);
        int active = count;
        for (int i = 0; i < active; i++) {
            Drop d = drops[i];
            d.age += dt;
            d.wobble *= .9355f;
            if (d.radius < 2.7f && d.age > 2) d.radius -= dt*(.085f+.1f*(2.7f-d.radius));
            if (d.radius < .37f || d.x < -25 || d.x > w+25 || d.y < -25 || d.y > h+25) {
                d.radius = 0;
                continue;
            }
            if (d.radius > d.grip || abs(d.vy)+abs(d.vx) > .1f) flow(d, dt, tilt);
            int rowIndex = max(1, min(buckets.length/columns-2, (int)(d.y/CELL)+2));
            int cell = rowIndex*columns + max(1, min(columns-2, (int)(d.x/CELL)+2));
            for (int row = cell-columns; row <= cell+columns; row += columns) {
                for (int j = row-1; j <= row+1; j++) {
                    for (int k = buckets[j]; k >= 0; k = drops[k].next) {
                        Drop b = drops[k];
                        if (b.radius > 0 && square(b.x-d.x)+square(b.y-d.y) < square(.89f*(d.radius+b.radius))) merge(d,b);
                    }
                }
            }
            d.next = buckets[cell];
            buckets[cell] = i;
        }
        // Recycle inactive objects only after collision chains have finished using their indices.
        for (int i = count-1; i >= 0; i--) if (drops[i].radius <= 0) {
            Drop free = drops[i];
            drops[i] = drops[--count];
            drops[count] = free;
        }
    }

    private void flow(Drop d, float dt, float tilt) {
        boolean sliding = d.vy > 23 || d.radius > d.grip;
        float speed = sliding ? max(0, min(465, (d.radius-d.grip*.72f)*62*(.92f+.21f*(float)sin(d.y*.039+d.phase)))) : 0;
        d.vy += (speed-d.vy)*(sliding ? .04135f : .10516f);
        float slope = (float)(.185*sin(d.y*.023+d.phase)+.071*sin(d.y*.011+d.phase*2)+.083*sin(d.y*.14+time)+tilt*.21);
        d.vx += (slope*d.vy-d.vx)*.10516f;
        d.x += dt*d.vx;
        d.y += dt*d.vy;
        if (d.vy <= 25) return;
        float distance = d.vy*dt, r = d.radius;
        d.run += distance;
        stamp(d.x, d.y-r*.6f, r*.37f, r+distance, .45f+.16f*(float)sin(d.phase+d.y*.16), film);
        d.radius -= distance*.013f;
        if (d.run > 10+random.nextFloat()*12) {
            d.run = 0;
            float bead = .85f+random.nextFloat()*1.85f;
            spawn(d.x+random.nextFloat()*3-1.5f, d.y-r*1.85f-4, bead, 0, 1);
            d.radius = (float)cbrt(max(1, d.radius*d.radius*d.radius-bead*bead*bead));
        }
    }

    private static void merge(Drop a, Drop b) {
        float m = a.radius*a.radius*a.radius, n = b.radius*b.radius*b.radius, f = n/(m+n);
        a.x += (b.x-a.x)*f;
        a.y += (b.y-a.y)*f;
        a.vx += (b.vx-a.vx)*f;
        a.vy += (b.vy-a.vy)*f;
        if (f > .5f) {
            a.grip = b.grip;
            a.phase = b.phase;
        }
        a.radius = min(15, (float)cbrt(m+n));
        a.age = max(a.age,b.age);
        a.wobble = max(a.wobble,4*f*(1-f));
        b.radius = 0;
    }

    private void stamp(float x, float y, float rx, float ry, float value, float[] layer) {
        x *= scale;
        y *= scale;
        rx *= scale;
        ry *= scale;
        int left = max(0,(int)(x-rx)), right = min(width-1,(int)(x+rx));
        int top = max(0,(int)(y-ry)), bottom = min(height-1,(int)(y+ry));
        for (int j = top; j <= bottom; j++) {
            float a = 1-square((j-y)/ry);
            for (int i = left; i <= right; i++) {
                float weight = a-square((i-x)/rx);
                if (weight <= 0) continue;
                int k = j*width+i;
                if (layer == clear) {
                    film[k] = 0;
                    clear[k] = max(clear[k], min(1, weight*4));
                } else if (layer == film) {
                    film[k] = max(film[k], weight*value);
                } else {
                    int red = (int)(weight*value*28);
                    if (red > ((pixels[k] >> 16) & 255)) pixels[k] = (pixels[k] & 0xff00ffff) | (red << 16);
                }
            }
        }
    }
}
