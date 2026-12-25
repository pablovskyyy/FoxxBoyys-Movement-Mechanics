#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 OutSize;
uniform float Frame;
uniform float Wartime;
uniform float Hero;
uniform float Flip;
uniform float Paper;
uniform float Menu;

in vec2 texCoord;
out vec4 fragColor;

// How saturated a colour must be to count
const float MIN_YELLOW = 0.45;
const float MIN_BLUE = 0.3;

bool isBlue(vec3 v) {
    return v.b > 0.2 && v.b - max(v.r, v.g) > 0.05 && (v.b - min(v.r, v.g)) / v.b > MIN_BLUE;
}

bool isYellow(vec3 v) {
    float top = max(v.r, v.g);
    return top > 0.45 && abs(v.r - v.g) < 0.35 * top && (min(v.r, v.g) - v.b) / top > MIN_YELLOW;
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

// Big-budget grade: saturated, punchy, teal shadows, orange highlights and a soft glow
vec3 blockbuster() {
    vec3 c = texture(DiffuseSampler, texCoord).rgb;
    vec3 glow = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.785398;
        vec3 near = texture(DiffuseSampler, texCoord + vec2(cos(a), sin(a)) * 5.0 / OutSize).rgb;
        glow += max(near - 0.65, 0.0);
    }
    c += glow * 0.25;
    float grey = dot(c, vec3(0.299, 0.587, 0.114));
    c = mix(vec3(grey), c, 1.35);
    c = (c - 0.5) * 1.2 + 0.5;
    c += mix(vec3(-0.03, 0.02, 0.05), vec3(0.06, 0.01, -0.05), smoothstep(0.15, 0.8, grey));
    c *= 1.0 - smoothstep(0.35, 0.8, length(texCoord - 0.5)) * 0.4;
    return clamp(c, 0.0, 1.0);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
            mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float lum(vec2 uv) {
    return dot(texture(DiffuseSampler, uv).rgb, vec3(0.299, 0.587, 0.114));
}

// Pencil on paper: wobbly outlines, grey or blue pencil fill, scratched-in shading
vec3 sketch() {
    vec2 px = gl_FragCoord.xy;
    float boil = mod(Frame, 7.0) * 13.0;
    // Only the outlines wobble, so text keeps its shape
    vec2 wobble = (vec2(noise(px / 14.0 + boil), noise(px / 14.0 - boil)) - 0.5) * 6.0;
    vec2 uv = texCoord + wobble / OutSize;
    vec2 o = 1.0 / OutSize;
    float gx = lum(uv + vec2(o.x, o.y)) + 2.0 * lum(uv + vec2(o.x, 0.0)) + lum(uv + vec2(o.x, -o.y))
            - lum(uv + vec2(-o.x, o.y)) - 2.0 * lum(uv - vec2(o.x, 0.0)) - lum(uv - o);
    float gy = lum(uv + vec2(-o.x, o.y)) + 2.0 * lum(uv + vec2(0.0, o.y)) + lum(uv + o)
            - lum(uv - o) - 2.0 * lum(uv - vec2(0.0, o.y)) - lum(uv + vec2(o.x, -o.y));
    float edge = smoothstep(0.25, 0.6, length(vec2(gx, gy)));

    vec3 c = texture(DiffuseSampler, texCoord).rgb;
    float shade = dot(c, vec3(0.299, 0.587, 0.114));
    float sheet = 0.98 + (noise(px / 3.0 + boil) - 0.5) * 0.03 + (noise(px / 90.0 + boil) - 0.5) * 0.04;
    vec3 white = vec3(sheet, sheet * 0.995, sheet * 0.97);
    vec3 black = mix(vec3(0.13, 0.13, 0.15), vec3(0.22, 0.22, 0.24), Menu);
    // Lift the mid tones and add contrast, so most things come out white
    float level = clamp((pow(shade, 0.75) - 0.45) * 1.35 + 0.5, 0.0, 1.0);
    // Menus keep the plain brightness and their own cut-off points
    level = mix(level, shade, Menu);
    vec3 cuts = mix(vec3(0.03, 0.12, 0.26), vec3(0.09, 0.26, 0.55), Menu);

    // Blue counts as dark in brightness, so keep graphite off it and leave paper for the blue pencil
    if (isBlue(c)) {
        level = 1.0;
    }

    float rough = noise(px / 8.0 + boil) * 12.0;
    vec3 fill = white;
    if (level < cuts.x) {
        fill = black;
    } else if (level < cuts.y) {
        // Dark grey: two uneven, patchy layers of strokes
        float a = step(0.4, fract((px.x + px.y + rough * 2.0) / 6.0));
        float b = step(0.6, fract((px.x - px.y + rough * 3.0) / 8.0));
        float patchy = noise(px / 11.0 + boil);
        fill = vec3(mix(0.50, 0.58, Menu) - 0.16 * a - 0.12 * b + (patchy - 0.5) * 0.3 + (noise(px / 2.0 + boil) - 0.5) * 0.14);
    } else if (level < cuts.z) {
        float a = step(0.6, fract((px.x + px.y + rough) / 7.0));
        fill = vec3(0.84 - 0.14 * a);
    }

    // Outlines belong to the pencil layer, so the colour layers go on top of both
    edge *= 1.0 - smoothstep(0.82, 0.95, shade);
    fill = mix(fill, black, edge * 0.8);

    bool green = c.g > 0.35 && c.r < 0.6 && c.b < 0.45;

    // Highlighter: a pale see-through wash, so the pencil shows through
    // Its own slightly offset layer
    vec3 h = texture(DiffuseSampler, texCoord + vec2(-3.0, 2.0) / OutSize).rgb;
    if ((h.g > 0.35 && h.r < 0.6 && h.b < 0.45) || (isYellow(h))) {
        float streak = (noise(vec2(px.x / 30.0, px.y / 2.0)) - 0.5) * 0.1;
        float strength = 0.38 + streak;
        // Stronger lines of random width and length in random spots
        vec2 cell = floor(px / vec2(48.0, 22.0));
        vec2 at = mod(px, vec2(48.0, 22.0));
        at.y += (noise(px / 9.0 + boil) - 0.5) * 6.0;
        float width = 2.0 + 7.0 * hash(cell + 3.1);
        float start = hash(cell + 7.7) * (22.0 - width);
        if (hash(cell) > 0.55 && at.y >= start && at.y < start + width
                && at.x > hash(cell + 1.3) * 16.0 && at.x < 48.0 - hash(cell + 5.9) * 16.0) {
            strength += 0.35;
        }
        vec3 ink = vec3(1.0, 0.93, 0.1);
        // Tints the paper, and leaves a yellow film on the dark pencil
        fill = fill * mix(vec3(1.0), ink, strength) + (1.0 - fill) * ink * strength * 0.5;
    }

    // Sometimes the highlighter spills past the edges of yellow things
    if (!(isYellow(h)) && noise(px / 35.0 + 9.0) > 0.55) {
        float reach = 4.0 + 10.0 * noise(px / 13.0);
        for (int i = 0; i < 8; i++) {
            float ang = float(i) * 0.785398;
            vec3 g = texture(DiffuseSampler, texCoord + (vec2(-3.0, 2.0) + vec2(cos(ang), sin(ang)) * reach) / OutSize).rgb;
            if (isYellow(g)) {
                vec3 ink = vec3(1.0, 0.93, 0.1);
                fill = fill * mix(vec3(1.0), ink, 0.38) + (1.0 - fill) * ink * 0.19;
                break;
            }
        }
    }

    // Blue pencil: its own layer, slightly out of line with the graphite one
    vec3 b = texture(DiffuseSampler, texCoord + vec2(3.0, -2.0) / OutSize).rgb;
    bool blue = isBlue(b);
    if (blue || green) {
        float depth = blue ? (b.b - max(b.r, b.g)) / max(b.b, 0.001) + (1.0 - b.b) * 0.3 : 0.4;
        float gap = mix(11.0, 5.0, smoothstep(0.15, 0.75, depth));
        float t = px.x + px.y * 0.4 + noise(px / 9.0 - boil) * 11.0;
        float line = step(1.0 - 2.7 / gap, fract(t / gap));
        if (depth > 0.65) {
            line = max(line, step(1.0 - 2.2 / gap, fract((px.x * 0.4 - px.y) / gap)));
        }
        fill *= mix(vec3(1.0), vec3(0.34, 0.50, 0.90), line);
    }

    return fill;
}

void main() {
    if (Flip > 0.5) {
        fragColor = vec4(texture(DiffuseSampler, vec2(texCoord.x, 1.0 - texCoord.y)).rgb, 1.0);
        return;
    }
    if (Paper > 0.5) {
        fragColor = vec4(sketch(), 1.0);
        return;
    }
    if (Hero > 0.5) {
        fragColor = vec4(blockbuster(), 1.0);
        return;
    }
    // The picture jitters a little in the projector
    vec2 weave = (vec2(hash(vec2(Frame, 1.0)), hash(vec2(Frame, 2.0))) - 0.5) * mix(2.0, 0.7, Wartime) / OutSize;
    vec3 c = texture(DiffuseSampler, texCoord + weave).rgb;

    float grey = dot(c, vec3(0.299, 0.587, 0.114));
    grey = clamp((grey - 0.5) * 1.15 + 0.52, 0.0, 1.0);
    vec3 color = mix(vec3(0.10, 0.06, 0.03), vec3(1.0, 0.90, 0.70), grey);
    // Wartime newsreels: punchy, cool black and white
    float hard = smoothstep(0.04, 0.92, grey);
    color = mix(color, mix(vec3(0.02, 0.025, 0.03), vec3(0.93, 0.95, 0.96), hard), Wartime);
    // Less damage on the newer film
    float wear = mix(1.0, 0.5, Wartime);

    // Grain
    vec2 cell = floor(gl_FragCoord.xy / 2.0);
    color += (hash(cell + Frame * 17.0) - 0.5) * 0.14 * mix(1.0, 0.8, Wartime);

    // Vertical scratches that come and go
    for (int i = 0; i < 3; i++) {
        float id = floor(Frame / 6.0) + float(i) * 31.0;
        if (hash(vec2(id, 3.0)) > 0.5) {
            float x = hash(vec2(id, 4.0)) + (hash(vec2(Frame, float(i))) - 0.5) * 0.004;
            float line = 1.0 - smoothstep(0.0, 1.5, abs(texCoord.x - x) * OutSize.x);
            color += line * wear * Wartime * (hash(vec2(id, 5.0)) > 0.3 ? 0.35 : -0.35);
        }
    }

    // Dust and blotches
    float aspect = OutSize.x / OutSize.y;
    for (int i = 0; i < 6; i++) {
        vec2 seed = vec2(Frame, float(i) * 7.0);
        if (hash(seed) > mix(0.6, 0.85, Wartime)) {
            vec2 at = vec2(hash(seed + 1.0), hash(seed + 2.0));
            vec2 d = (texCoord - at) * vec2(aspect, 1.0);
            float size = 0.002 + 0.008 * pow(hash(seed + 3.0), 3.0);
            float ragged = 0.7 + 0.6 * hash(floor(d * 300.0) + seed);
            color *= 1.0 - 0.8 * (1.0 - smoothstep(size * 0.5, size, length(d) * ragged));
        }
    }

    // Flicker and dark corners
    color *= 1.0 + (0.1 * hash(vec2(Frame, 9.0)) - 0.07) * wear;
    vec2 q = texCoord - 0.5;
    color *= 1.0 - smoothstep(0.25, 0.75, length(q)) * mix(0.75, 0.6, Wartime);

    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
