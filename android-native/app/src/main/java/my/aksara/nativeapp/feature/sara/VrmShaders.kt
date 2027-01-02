package my.aksara.nativeapp.feature.sara

/**
 * Toon shading after MToon, the material of VRM: a surface has a lit and a shaded colour and a soft or hard border
 * between them, a shine that follows the view, light of its own, and an ink line around it. Colours are computed in
 * linear light and leave premultiplied, so the figure can stand on any wallpaper.
 */
internal object VrmShaders {
    const val VERTEX = """#version 300 es
precision highp float;
precision highp sampler2D;
layout(location=0) in vec3 position;
layout(location=1) in vec3 normal;
layout(location=2) in vec2 uv;
layout(location=3) in uvec4 joints;
layout(location=4) in vec4 weights;
uniform mat4 camera;
uniform mat4 view;
uniform mat4 place;
uniform sampler2D bones;
uniform sampler2D widthMap;
uniform bool skinned;
uniform float outline;
uniform int widthChannel;
uniform mat4 lightMatrix;
uniform bool depthPass;
uniform vec4 face;
uniform float behind; // Metres that an iris and what it mirrors lie deeper than drawn, so a lid that rises covers them.
uniform float puff; // Cheeks full of air.
uniform float twist; // The mouth pulled to her left, or to her right below zero.
uniform bool wire;
out vec4 lightClip;
out vec3 vNormal;
out vec3 vPosition;
out vec2 vUv;
out vec3 vRest;
mat4 bone(uint i) { int y = int(i); return mat4(texelFetch(bones, ivec2(0, y), 0), texelFetch(bones, ivec2(1, y), 0), texelFetch(bones, ivec2(2, y), 0), texelFetch(bones, ivec2(3, y), 0)); }
void main() {
  mat4 m = place;
  if (skinned) {
    vec4 w = weights / max(weights.x + weights.y + weights.z + weights.w, 1e-5);
    m = bone(joints.x) * w.x + bone(joints.y) * w.y + bone(joints.z) * w.z + bone(joints.w) * w.w;
  }
  vec3 at = position;
  if (face.w != 0.0 && puff > 0.0) { vec2 d = (vec2(abs(position.x - face.x), position.y - face.z) / face.y - vec2(0.92, -1.02)) / vec2(0.52, 0.50); at += normal * face.y * 0.34 * puff * exp(-dot(d, d)); }
  if (face.w != 0.0 && twist != 0.0) { vec2 d = vec2(position.x - face.x, position.y - face.z) / face.y - vec2(0.0, -1.58); at += vec3(face.w * twist, 0.25 * abs(twist), 0.0) * face.y * 0.20 * exp(-3.2 * dot(d, d)); }
  vec4 p = m * vec4(at, 1.0);
  vec3 n = normalize(mat3(m) * normal);
  if (outline > 0.0) { vec4 t = textureLod(widthMap, uv, 0.0); p.xyz += n * outline * (widthChannel == 1 ? t.g : t.r); }
  vNormal = mat3(view) * n;
  vPosition = (view * p).xyz;
  vUv = uv;
  vRest = position;
  lightClip = lightMatrix * p;
  gl_Position = depthPass ? lightClip : camera * view * p;
  if (behind > 0.0 && !depthPass) { vec4 b = camera * (view * p - vec4(0.0, 0.0, behind, 0.0)); gl_Position.z = b.z / b.w * gl_Position.w; }
  if (wire) gl_Position.z -= 0.00025 * gl_Position.w;
}
"""
    const val FRAGMENT = """#version 300 es
precision highp float;
in vec4 lightClip;
uniform bool depthPass;
uniform bool wire;
uniform bool checker;
uniform bool shadows;
uniform highp sampler2D shadowMap;
in vec3 vNormal;
in vec3 vPosition;
in vec2 vUv;
in vec3 vRest;
uniform vec4 face; // Where her eyes are at rest: middle, half of the way between them, height; and 1 or -1 for the way she faces. 0: no face.
uniform vec4 mien; // Blush, tears, and how far the tear of each eye has run.
uniform sampler2D baseMap;
uniform sampler2D shadeMap;
uniform sampler2D glowMap;
uniform sampler2D normalMap;
uniform sampler2D matcap;
uniform vec4 base;
uniform vec3 shade;
uniform vec3 glow;
uniform float bump;
uniform bool shiny;
uniform vec2 edge;
uniform float cutoff;
uniform bool solid;
uniform bool line;
uniform vec4 lineColour;
uniform vec3 toLight;
uniform vec3 light;
uniform vec3 rim;
uniform float fall;
uniform sampler2D detailMap;
uniform int detail; // VrmDetail: 1 an eye, 2 cloth
uniform vec2 slide;
uniform vec2 fade;
out vec4 colour;
vec3 encode(vec3 c) { c = clamp(c, 0.0, 1.0); return mix(c * 12.92, 1.055 * pow(max(c, vec3(1e-5)), vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
// Over the iris: the lid shades it from above, light gathers in it below, and the mirrored window lies on top of both.
vec4 eye(vec4 window, vec4 map) {
  vec2 q = (map.rg - 0.5) / 0.45;
  float lid = 0.70 * (1.0 - smoothstep(-1.0, 0.35, q.y));
  vec2 pool = (q - vec2(-toLight.x * 0.35, 0.55)) * vec2(1.0, 1.5);
  float deep = 0.50 * exp(-dot(pool, pool) * 3.2);
  vec4 c = vec4(vec3(0.030, 0.018, 0.120) * lid, lid);
  c = (c * (1.0 - deep) + vec4(vec3(0.30, 0.78, 0.86) * deep, deep)) * map.a;
  c = c * (1.0 - window.a) + vec4(window.rgb * window.a, window.a);
  return vec4(c.rgb / max(c.a, 1e-4), c.a);
}
// Warmth under the skin, strongest below the eyes, and a little over the nose when there is much of it.
float blush(vec2 q) {
  vec2 d = (vec2(abs(q.x), q.y) - vec2(1.22, -0.72)) / vec2(0.50, 0.26);
  return clamp(mien.x * (exp(-dot(d, d)) + 0.35 * mien.x * exp(-d.y * d.y * 1.6 - q.x * q.x * 1.5)), 0.0, 1.0) * (1.0 - smoothstep(-0.50, -0.34, q.y));
}
// A drop that runs from the lower lid down the cheek with a wet way behind it.
vec2 tear(vec2 q) {
  float run = q.x > 0.0 ? mien.z : mien.w;
  float on = mien.y * smoothstep(0.0, 0.12, run) * (1.0 - smoothstep(0.80, 1.0, run));
  float top = -0.40, low = top - 1.05 * run * run;
  float x = abs(q.x) - 1.0 - 0.10 * sin((q.y - top) * 2.2);
  vec2 d = vec2(x, q.y - low) / vec2(0.072, q.y > low ? 0.13 : 0.072);
  float drop = 1.0 - smoothstep(0.75, 1.0, length(d));
  float way = (1.0 - smoothstep(0.016, 0.034, abs(x))) * step(low, q.y) * (1.0 - smoothstep(top - 0.03, top, q.y));
  vec2 s = (vec2(x, q.y - low) - vec2(-0.018, 0.015)) / 0.022;
  return vec2(max(drop * 0.75, way * 0.35), drop * exp(-dot(s, s))) * on;
}
float visibility(vec3 n) {
  if (!shadows) return 1.0;
  vec3 p = lightClip.xyz / lightClip.w * 0.5 + 0.5;
  if (any(lessThan(p, vec3(0))) || any(greaterThan(p, vec3(1)))) return 1.0;
  vec2 stepUV = 1.0 / vec2(textureSize(shadowMap, 0));
  float bias = 0.00045 + 0.0015 * (1.0 - max(dot(n,toLight),0.0));
  float sum = 0.0;
  for (int y=-1;y<=1;++y) for (int x=-1;x<=1;++x)
    sum += step(p.z-bias, textureLod(shadowMap, p.xy+vec2(x,y)*stepUV, 0.0).r);
  return sum / 9.0;
}
float ggx(vec3 n, vec3 v, float roughness) {
  vec3 h = normalize(v+toLight);
  float nl=max(dot(n,toLight),0.0), nv=max(dot(n,v),0.001);
  float nh=max(dot(n,h),0.0), vh=clamp(dot(v,h),0.0,1.0);
  float a2=pow(roughness,4.0), d=nh*nh*(a2-1.0)+1.0;
  float k=(roughness+1.0)*(roughness+1.0)/8.0;
  float g=nl/(nl*(1.0-k)+k)*nv/(nv*(1.0-k)+k);
  float fresnel=0.04+0.96*pow(1.0-vh,5.0);
  return fresnel*g*a2/(12.56637*d*d*nv);
}
void main() {
  vec4 t = texture(baseMap, detail == 1 ? vUv - slide : vUv) * base;
  vec4 more = detail > 0 ? texture(detailMap, vUv) : vec4(0.0);
  if (detail == 1) t = eye(t, more);
  float alpha = solid ? 1.0 : t.a;
  if (cutoff > 0.0) { if (t.a < cutoff) discard; alpha = 1.0; }
  if (depthPass) { colour=vec4(0.0); return; }
  vec3 n = normalize(gl_FrontFacing || line ? vNormal : -vNormal);
  if (bump > 0.0 && !line) {
    // The texture's own directions, from how it lies on the surface here.
    vec3 px = dFdx(vPosition), py = dFdy(vPosition);
    vec2 ux = dFdx(vUv), uy = dFdy(vUv);
    vec3 a = cross(py, n), b = cross(n, px);
    vec3 along = a * ux.x + b * uy.x, across = a * ux.y + b * uy.y;
    float size = max(dot(along, along), dot(across, across));
    if (size > 0.0) {
      vec3 m = texture(normalMap, vUv).xyz * 2.0 - 1.0;
      n = normalize(mat3(along * inversesqrt(size), across * inversesqrt(size), n) * vec3(m.xy * bump, m.z));
    }
  }
  float lit = clamp((dot(n, toLight) - edge.x) / max(edge.y - edge.x, 1e-4), 0.0, 1.0);
  vec3 c = mix(texture(shadeMap, vUv).rgb * shade, t.rgb, lit) * light;
  float key = visibility(n);
  // A hand before her face would leave a hard spot on her nose, as no drawn face has it. Her fringe still shades her forehead.
  if (face.w != 0.0) key = mix(key, 1.0, 0.85 * (1.0 - smoothstep(0.45, 0.95, (vRest.y - face.z) / face.y)));
  vec3 fillDir = normalize(vec3(0.8,0.15,0.5));
  vec3 backDir = normalize(vec3(0.45,0.65,-0.65));
  c *= 0.68 + 0.28 * key;
  c += t.rgb * light * (0.085*max(dot(n,fillDir),0.0) + 0.14*max(dot(n,backDir),0.0));
  float roughness = detail==1 ? 0.32 : (detail==2 ? mix(0.78,0.4,clamp(more.b+0.5*more.g,0.0,1.0)) : 0.68);
  c += light * key * min(0.18,ggx(n,normalize(-vPosition),roughness));
  if (shiny) {
    vec3 v = normalize(-vPosition);
    vec3 x = normalize(vec3(v.z, 0.0, -v.x)), y = cross(v, x);
    c += texture(matcap, vec2(dot(x, n), -dot(y, n)) * 0.495 + 0.5).rgb * light;
  }
  // Softly, over the whole body: a surface as a viewer sees it from the front keeps its brightness.
  c *= 1.0 + fall * (dot(n, toLight) - 0.75);
  if (detail == 2) {
    // Metal answers the light sharply in its own colour, satin softly; plain cloth does not.
    float near = max(dot(n, normalize(toLight + normalize(-vPosition))), 0.0);
    c += light * t.rgb * (more.b * 1.1 * pow(near, 28.0) + more.g * 0.28 * pow(near, 9.0));
  }
  // Light from behind lies only on the edge that is turned to it.
  c += t.rgb * rim * smoothstep(0.45, 0.85, 1.0 - abs(n.z)) * smoothstep(0.0, 0.6, dot(n.xy, normalize(toLight.xy)));
  c += texture(glowMap, vUv).rgb * glow;
  if (face.w != 0.0 && !line) {
    vec2 q = vec2((vRest.x - face.x) * face.w, vRest.y - face.z) / face.y;
    c *= mix(vec3(1.0), vec3(1.0, 0.54, 0.57), blush(q));
    if (mien.y > 0.0) { vec2 w = tear(q); c = mix(c, vec3(0.62, 0.80, 0.95) * light, w.x) + w.y; }
  }
  if (line) c = lineColour.rgb * mix(vec3(1.0), c, lineColour.a);
  if (checker && !line) c = mix(vec3(0.08),vec3(0.85),mod(dot(floor(vUv*24.0),vec2(1)),2.0));
  if (wire) c = vec3(0.02,0.72,0.48);
  alpha *= smoothstep(fade.x, fade.y, gl_FragCoord.y);
  colour = vec4(encode(c) * alpha, alpha);
}
"""
}
