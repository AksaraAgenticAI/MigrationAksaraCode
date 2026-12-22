package my.aksara.nativeapp.feature.chat

/**
 * GLSL ES 3.00 programs of the Liquid Touch fluid. The method is the incompressible Navier–Stokes solver on a grid
 * described by Jos Stam ("Stable Fluids") and used by WebGL-Fluid-Simulation (Copyright (c) 2017 Pavel Dobryakov, MIT
 * License, see THIRD_PARTY_NOTICES.md), whose curl, vorticity, divergence, pressure and advection steps these are
 * adapted from. Written for Aksara: finger drag as a moving body over a line segment, colour taken from the wallpaper,
 * and a translucent relief as the display.
 *
 * uv has its origin at the bottom left. Velocity is in layer heights per second on both axes; `aspect` is width/height.
 */
internal object LiquidShaders {
    /** One triangle that covers the target; no vertex buffer is needed. */
    const val VERTEX = """#version 300 es
precision highp float;
out vec2 uv;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    uv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}"""

    private const val HEAD = """#version 300 es
precision highp float;
precision highp sampler2D;
in vec2 uv;
"""

    /** Coverage of the finger's path since the last frame: soft, and equal along the whole segment. */
    private const val STROKE = """
uniform vec2 from;
uniform vec2 to;
uniform float radius;
uniform float aspect;
float stroke(vec2 at) {
    vec2 k = vec2(aspect, 1.0);
    vec2 p = (at - from) * k;
    vec2 s = (to - from) * k;
    float t = clamp(dot(p, s) / max(dot(s, s), 1e-8), 0.0, 1.0);
    vec2 d = p - s * t;
    return exp(-dot(d, d) / (radius * radius));
}
"""

    /** The finger is a body moving through the water: nearby water takes on its velocity. A touch adds a slight swirl. */
    const val DRAG = HEAD + STROKE + """
uniform sampler2D velocity;
uniform vec2 speed;
uniform float hold;
uniform float swirl;
out vec4 result;
void main() {
    vec2 v = texture(velocity, uv).xy;
    float g = stroke(uv);
    v = mix(v, speed, g * hold);
    vec2 r = (uv - to) * vec2(aspect, 1.0) / radius;
    v += vec2(-r.y, r.x) * g * swirl;
    result = vec4(v, 0.0, 1.0);
}"""

    /**
     * Dye takes the wallpaper's own colour where it is stirred up. It enters uneven, like foam or pigment, so the flow
     * has something to stretch and curl into threads. Coverage never exceeds one, and no stroke adds more than `amount`.
     */
    const val DYE = HEAD + STROKE + """
uniform sampler2D dye;
uniform sampler2D palette;
uniform float amount;
out vec4 result;
float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
float grain(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
void main() {
    vec4 d = texture(dye, uv);
    vec3 c = texture(palette, vec2(uv.x, 1.0 - uv.y)).rgb;
    // The pattern moves with the finger, so it never prints a fixed texture on the wallpaper.
    vec2 p = (uv - to * 0.6) * vec2(aspect, 1.0);
    float n = smoothstep(0.25, 0.75, 0.65 * grain(p * 34.0) + 0.35 * grain(p * 79.0));
    result = mix(d, vec4(c * (0.86 + 0.2 * n), 1.0), stroke(uv) * amount * (0.22 + 0.78 * n));
}"""

    const val CURL = HEAD + """
uniform sampler2D velocity;
uniform vec2 texel;
out vec4 result;
void main() {
    float l = texture(velocity, uv - vec2(texel.x, 0.0)).y;
    float r = texture(velocity, uv + vec2(texel.x, 0.0)).y;
    float b = texture(velocity, uv - vec2(0.0, texel.y)).x;
    float t = texture(velocity, uv + vec2(0.0, texel.y)).x;
    result = vec4(0.5 * (r - l - t + b), 0.0, 0.0, 1.0);
}"""

    /** Vorticity confinement returns the small eddies that a coarse grid would smooth away. */
    const val VORTICITY = HEAD + """
uniform sampler2D velocity;
uniform sampler2D curl;
uniform vec2 texel;
uniform float strength;
uniform float dt;
out vec4 result;
void main() {
    float l = abs(texture(curl, uv - vec2(texel.x, 0.0)).x);
    float r = abs(texture(curl, uv + vec2(texel.x, 0.0)).x);
    float b = abs(texture(curl, uv - vec2(0.0, texel.y)).x);
    float t = abs(texture(curl, uv + vec2(0.0, texel.y)).x);
    float c = texture(curl, uv).x;
    vec2 slope = vec2(r - l, t - b);
    vec2 n = slope / (length(slope) + 1e-4);
    vec2 v = texture(velocity, uv).xy + vec2(n.y, -n.x) * c * strength * dt;
    result = vec4(clamp(v, -6.0, 6.0), 0.0, 1.0);
}"""

    /** Water does not pass through the edge of the screen: across it the velocity is mirrored. */
    const val DIVERGENCE = HEAD + """
uniform sampler2D velocity;
uniform vec2 texel;
out vec4 result;
void main() {
    vec2 c = texture(velocity, uv).xy;
    float l = uv.x - texel.x < 0.0 ? -c.x : texture(velocity, uv - vec2(texel.x, 0.0)).x;
    float r = uv.x + texel.x > 1.0 ? -c.x : texture(velocity, uv + vec2(texel.x, 0.0)).x;
    float b = uv.y - texel.y < 0.0 ? -c.y : texture(velocity, uv - vec2(0.0, texel.y)).y;
    float t = uv.y + texel.y > 1.0 ? -c.y : texture(velocity, uv + vec2(0.0, texel.y)).y;
    result = vec4(0.5 * (r - l + t - b), 0.0, 0.0, 1.0);
}"""

    /** One Jacobi iteration of the pressure equation. */
    const val PRESSURE = HEAD + """
uniform sampler2D pressure;
uniform sampler2D divergence;
uniform vec2 texel;
uniform float keep;
out vec4 result;
void main() {
    float l = texture(pressure, uv - vec2(texel.x, 0.0)).x;
    float r = texture(pressure, uv + vec2(texel.x, 0.0)).x;
    float b = texture(pressure, uv - vec2(0.0, texel.y)).x;
    float t = texture(pressure, uv + vec2(0.0, texel.y)).x;
    result = vec4(((l + r + b + t) * keep - texture(divergence, uv).x) * 0.25, 0.0, 0.0, 1.0);
}"""

    const val PROJECT = HEAD + """
uniform sampler2D pressure;
uniform sampler2D velocity;
uniform vec2 texel;
out vec4 result;
void main() {
    float l = texture(pressure, uv - vec2(texel.x, 0.0)).x;
    float r = texture(pressure, uv + vec2(texel.x, 0.0)).x;
    float b = texture(pressure, uv - vec2(0.0, texel.y)).x;
    float t = texture(pressure, uv + vec2(0.0, texel.y)).x;
    result = vec4(texture(velocity, uv).xy - 0.5 * vec2(r - l, t - b), 0.0, 1.0);
}"""

    /** Semi-Lagrangian transport: look back along the flow. [fade] is the share that is left, [loss] ends the tail. */
    const val ADVECT = HEAD + """
uniform sampler2D velocity;
uniform sampler2D source;
uniform float aspect;
uniform float dt;
uniform float fade;
uniform float loss;
out vec4 result;
void main() {
    vec2 back = uv - dt * texture(velocity, uv).xy / vec2(aspect, 1.0);
    vec4 s = texture(source, back) * fade;
    // Only dye carries coverage in alpha; colour and coverage leave together, so the hue never shifts.
    if (loss > 0.0) s *= max(s.a - loss, 0.0) / max(s.a, 1e-4);
    result = s;
}"""

    /**
     * A thin translucent film over the wallpaper: the dye's colour, with soft light where its surface slopes. Alpha
     * stays well below one and is exactly zero without dye, so the wallpaper is always visible and never tinted.
     */
    const val DISPLAY = HEAD + """
uniform sampler2D dye;
uniform vec2 texel;
uniform float opacity;
const float relief = 7.0;
out vec4 result;
void main() {
    vec4 d = texture(dye, uv);
    if (d.a < 0.003) { result = vec4(0.0); return; }
    float l = texture(dye, uv - vec2(texel.x, 0.0)).a;
    float r = texture(dye, uv + vec2(texel.x, 0.0)).a;
    float b = texture(dye, uv - vec2(0.0, texel.y)).a;
    float t = texture(dye, uv + vec2(0.0, texel.y)).a;
    vec3 n = normalize(vec3((l - r) * relief, (b - t) * relief, 1.0));
    float lit = dot(n, normalize(vec3(-0.45, 0.7, 0.9)));
    float glint = pow(max(lit, 0.0), 18.0) * (1.0 - n.z) * 1.7;
    vec3 c = d.rgb / d.a;
    c = clamp(c * (1.0 + (lit - 0.734) * 0.6) + vec3(glint), 0.0, 1.0);
    float a = (1.0 - exp(-1.9 * d.a)) * opacity + glint * 0.22 * d.a;
    a = min(a, 0.6);
    // Half a step of noise hides 8-bit banding in the long soft tails.
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
    a = clamp(a + noise / 255.0 * smoothstep(0.0, 0.05, d.a), 0.0, 1.0);
    result = vec4(c * a, a);
}"""
}
