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
out vec3 vNormal;
out vec3 vPosition;
out vec2 vUv;
mat4 bone(uint i) { int y = int(i); return mat4(texelFetch(bones, ivec2(0, y), 0), texelFetch(bones, ivec2(1, y), 0), texelFetch(bones, ivec2(2, y), 0), texelFetch(bones, ivec2(3, y), 0)); }
void main() {
  mat4 m = place;
  if (skinned) {
    vec4 w = weights / max(weights.x + weights.y + weights.z + weights.w, 1e-5);
    m = bone(joints.x) * w.x + bone(joints.y) * w.y + bone(joints.z) * w.z + bone(joints.w) * w.w;
  }
  vec4 p = m * vec4(position, 1.0);
  vec3 n = normalize(mat3(m) * normal);
  if (outline > 0.0) { vec4 t = textureLod(widthMap, uv, 0.0); p.xyz += n * outline * (widthChannel == 1 ? t.g : t.r); }
  vNormal = mat3(view) * n;
  vPosition = (view * p).xyz;
  vUv = uv;
  gl_Position = camera * view * p;
}
"""
    const val FRAGMENT = """#version 300 es
precision highp float;
in vec3 vNormal;
in vec3 vPosition;
in vec2 vUv;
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
uniform vec2 fade;
out vec4 colour;
vec3 encode(vec3 c) { c = clamp(c, 0.0, 1.0); return mix(c * 12.92, 1.055 * pow(max(c, vec3(1e-5)), vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
void main() {
  vec4 t = texture(baseMap, vUv) * base;
  float alpha = solid ? 1.0 : t.a;
  if (cutoff > 0.0) { if (t.a < cutoff) discard; alpha = 1.0; }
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
  if (shiny) {
    vec3 v = normalize(-vPosition);
    vec3 x = normalize(vec3(v.z, 0.0, -v.x)), y = cross(v, x);
    c += texture(matcap, vec2(dot(x, n), -dot(y, n)) * 0.495 + 0.5).rgb * light;
  }
  // Softly, over the whole body: a surface as a viewer sees it from the front keeps its brightness.
  c *= 1.0 + fall * (dot(n, toLight) - 0.75);
  // Light from behind lies only on the edge that is turned to it.
  c += t.rgb * rim * smoothstep(0.45, 0.85, 1.0 - abs(n.z)) * smoothstep(0.0, 0.6, dot(n.xy, normalize(toLight.xy)));
  c += texture(glowMap, vUv).rgb * glow;
  if (line) c = lineColour.rgb * mix(vec3(1.0), c, lineColour.a);
  alpha *= smoothstep(fade.x, fade.y, gl_FragCoord.y);
  colour = vec4(encode(c) * alpha, alpha);
}
"""
}
