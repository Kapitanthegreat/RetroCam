#extension GL_OES_EGL_image_external : require
precision mediump float;

varying vec2 vTextureCoord;
uniform samplerExternalOES sTexture;
uniform float uTime;
uniform int uPreset;

vec3 rgb2yiq(vec3 c) {
    return vec3(
        0.299 * c.r + 0.587 * c.g + 0.114 * c.b,
        0.596 * c.r - 0.274 * c.g - 0.322 * c.b,
        0.211 * c.r - 0.523 * c.g + 0.312 * c.b
    );
}

vec3 yiq2rgb(vec3 c) {
    return vec3(
        c.x + 0.956 * c.y + 0.621 * c.z,
        c.x - 0.272 * c.y - 0.647 * c.z,
        c.x - 1.106 * c.y + 1.703 * c.z
    );
}

float rand(vec2 co) {
    return fract(sin(dot(co.xy, vec2(12.9898, 78.233))) * 43758.5453);
}

vec3 sCurve(vec3 x, float strength) {
    return mix(x, x * x * (3.0 - 2.0 * x), strength);
}

vec3 bloomSample(vec2 uv, float radius, float threshold) {
    vec3 sum = vec3(0.0);
    sum += max(vec3(0.0), texture2D(sTexture, clamp(uv + vec2( radius,  0.0), 0.0, 1.0)).rgb - threshold);
    sum += max(vec3(0.0), texture2D(sTexture, clamp(uv + vec2(-radius,  0.0), 0.0, 1.0)).rgb - threshold);
    sum += max(vec3(0.0), texture2D(sTexture, clamp(uv + vec2( 0.0,  radius), 0.0, 1.0)).rgb - threshold);
    sum += max(vec3(0.0), texture2D(sTexture, clamp(uv + vec2( 0.0, -radius), 0.0, 1.0)).rgb - threshold);
    return sum * 0.25;
}

float bayer(vec2 p) {
    int x = int(mod(p.x, 4.0));
    int y = int(mod(p.y, 4.0));
    int idx = x + y * 4;
    if (idx == 0) return 0.0625;  if (idx == 1) return 0.5625;
    if (idx == 2) return 0.1875;  if (idx == 3) return 0.6875;
    if (idx == 4) return 0.8125;  if (idx == 5) return 0.3125;
    if (idx == 6) return 0.9375;  if (idx == 7) return 0.4375;
    if (idx == 8) return 0.2500;  if (idx == 9) return 0.7500;
    if (idx == 10) return 0.1250; if (idx == 11) return 0.6250;
    if (idx == 12) return 1.0000; if (idx == 13) return 0.5000;
    if (idx == 14) return 0.8750; return 0.3750;
}

void main() {
    vec2 uv = vTextureCoord;
    vec3 color;

    if (uPreset == 0) {
        // 0: SLR INSTANT (Soft creamy skin tones, hazy halation, warm lift)
        vec3 base = texture2D(sTexture, uv).rgb;
        color = base + bloomSample(uv, 0.008, 0.55) * 0.38;
        color = sCurve(color, 0.35);
        color = color * vec3(1.06, 1.01, 0.93) + vec3(0.035, 0.038, 0.055);
        color += (rand(uv) - 0.5) * 0.025;

    } else if (uPreset == 1) {
        // 1: DCR / VHS-C (True NTSC YIQ Chroma Subsampling + Head Switching)
        float headSwitch = smoothstep(0.96, 0.995, uv.y) * 0.028;
        float wobble = sin(uv.y * 55.0 + uTime * 9.0) * 0.0014;
        float tear = step(0.99, sin(uv.y * 3.0 + uTime * 1.1)) * (rand(vec2(uTime, uv.y)) - 0.5) * 0.022;
        vec2 sUV = vec2(clamp(uv.x + wobble + headSwitch + tear, 0.0, 1.0), uv.y);

        float luma = rgb2yiq(texture2D(sTexture, sUV).rgb).x;
        float lumaL = rgb2yiq(texture2D(sTexture, sUV - vec2(0.004, 0.0)).rgb).x;
        float lumaR = rgb2yiq(texture2D(sTexture, sUV + vec2(0.004, 0.0)).rgb).x;
        float y = clamp(luma + (luma - 0.5 * (lumaL + lumaR)) * 0.65, 0.0, 1.0);

        vec2 iqSum = vec2(0.0);
        for (int k = -4; k <= 4; k++) {
            vec2 cUV = vec2(clamp(sUV.x + float(k) * 0.0034 + 0.0028, 0.0, 1.0), sUV.y);
            iqSum += rgb2yiq(texture2D(sTexture, cUV).rgb).yz;
        }
        vec2 iq = (iqSum / 9.0) * 0.86;
        iq.x += (rand(vec2(floor(uv.y * 240.0), floor(uTime * 12.0))) - 0.5) * 0.038;

        color = yiq2rgb(vec3(y, iq.x, iq.y));
        color *= mix(0.93, 1.0, mod(floor(uv.y * 480.0), 2.0));
        color = color * 0.89 + 0.038;

    } else if (uPreset == 2) {
        // 2: 4008N '04 (Nokia/Flip Phone VGA + 8x8 JPEG Macroblocking)
        vec2 blockRes = vec2(240.0, 320.0);
        vec2 pixUV = floor(uv * blockRes) / blockRes;
        vec2 chromaBlock = floor(uv * (blockRes / 4.0)) / (blockRes / 4.0);
        float y = rgb2yiq(texture2D(sTexture, pixUV).rgb).x;
        vec2 iq = rgb2yiq(texture2D(sTexture, chromaBlock).rgb).yz;
        y = clamp((y - 0.06) * 1.30, 0.0, 1.0);
        float yL = rgb2yiq(texture2D(sTexture, pixUV - vec2(1.0 / blockRes.x, 0.0)).rgb).x;
        y = clamp(y + (y - yL) * 0.48, 0.0, 1.0);
        color = yiq2rgb(vec3(y, iq.x * 0.80, iq.y * 0.82));
        color = floor(color * 16.0) / 16.0;
        color *= vec3(0.90, 1.03, 0.92);

    } else if (uPreset == 3) {
        // 3: SUPER 8MM (Amber Halation, Gate Weave, Heavy Organic Grain)
        float weaveX = (rand(vec2(floor(uTime * 18.0), 0.1)) - 0.5) * 0.004;
        float weaveY = (rand(vec2(floor(uTime * 18.0), 0.9)) - 0.5) * 0.004;
        vec2 fUV = clamp(uv + vec2(weaveX, weaveY), 0.0, 1.0);
        color = texture2D(sTexture, fUV).rgb + bloomSample(fUV, 0.007, 0.65) * vec3(0.45, 0.22, 0.05);
        color *= 1.0 + (rand(vec2(floor(uTime * 18.0), 2.0)) - 0.5) * 0.07;
        color = mix(color * vec3(0.92, 0.88, 0.78), color * vec3(1.16, 1.02, 0.72), color);
        color += (rand(fUV * (floor(uTime * 18.0) + 1.0)) - 0.5) * 0.075;
        color *= mix(0.22, 1.0, smoothstep(0.90, 0.34, distance(uv, vec2(0.5))));

    } else if (uPreset == 4) {
        // 4: CLASSIC M (Leica Rangefinder Warm Micro-Contrast)
        color = texture2D(sTexture, uv).rgb;
        color = sCurve(color, 0.55);
        color *= vec3(1.07, 1.02, 0.91);
        color *= mix(0.68, 1.0, smoothstep(0.95, 0.38, distance(uv, vec2(0.5))));
        color += (rand(uv) - 0.5) * 0.025;

    } else if (uPreset == 5) {
        // 5: FX400 (Fuji Superia 400 - Emerald Shadows & Airy Highlights)
        color = texture2D(sTexture, uv).rgb;
        color = sCurve(color, 0.30);
        color = clamp(color * vec3(0.98, 1.03, 1.01) + vec3(0.015, 0.048, 0.042), 0.0, 1.0);
        color += (rand(uv) - 0.5) * 0.032;

    } else if (uPreset == 6) {
        // 6: TOY F (Disposable Camera + Flash Center Falloff)
        color = texture2D(sTexture, uv).rgb;
        float flash = smoothstep(0.88, 0.14, distance(uv, vec2(0.5)));
        color *= mix(0.58, 1.22, flash);
        color = clamp(color * vec3(1.06, 1.02, 0.89) + vec3(0.02, 0.052, 0.03), 0.0, 1.0);
        color += (rand(uv) - 0.5) * 0.042;

    } else if (uPreset == 7) {
        // 7: DIGI CCD '03 (Highlight Bloom + Cool Magenta-Blue Cast)
        color = texture2D(sTexture, uv).rgb + bloomSample(uv, 0.006, 0.72) * 0.42;
        float y = rgb2yiq(color).x;
        color *= vec3(1.01, 0.95, 1.09);
        color = sCurve(color, 0.45);
        color = mix(vec3(y), color, 1.12);

    } else if (uPreset == 8) {
        // 8: PIX '98 (Game Boy 128x112 4-Shade Bayer Dither)
        vec2 gbRes = vec2(128.0, 112.0);
        vec2 pixUV = floor(uv * gbRes) / gbRes;
        float gray = rgb2yiq(texture2D(sTexture, pixUV).rgb).x;
        float level = clamp(gray + (bayer(floor(uv * gbRes)) - 0.5) * 0.30, 0.0, 1.0);
        if (level < 0.25)      color = vec3(0.06, 0.22, 0.06);
        else if (level < 0.5)  color = vec3(0.19, 0.38, 0.19);
        else if (level < 0.75) color = vec3(0.55, 0.67, 0.06);
        else                   color = vec3(0.61, 0.74, 0.06);

    } else if (uPreset == 9) {
        // 9: 88B NOIR (Kodak Tri-X 400 Silver Halide B&W)
        float gray = rgb2yiq(texture2D(sTexture, uv).rgb).x;
        gray = sCurve(vec3(gray), 0.68).x;
        gray += (rand(uv * (floor(uTime * 24.0) + 1.0)) - 0.5) * 0.068;
        color = vec3(gray * mix(0.42, 1.0, smoothstep(0.92, 0.30, distance(uv, vec2(0.5)))));

    } else if (uPreset == 10) {
        // 10: KODACHROME '64 (Rich Slide Reds, Deep Contrast, Golden Warmth)
        color = sCurve(texture2D(sTexture, uv).rgb, 0.62);
        color *= vec3(1.10, 1.00, 0.86);
        float y = rgb2yiq(color).x;
        color = mix(vec3(y), color, 1.24);
        color += (rand(uv) - 0.5) * 0.022;

    } else if (uPreset == 11) {
        // 11: CINESTILL 800T (Tungsten Teal Shadows + Iconic Red Halation)
        vec3 base = texture2D(sTexture, uv).rgb;
        vec3 redHalo = bloomSample(uv, 0.011, 0.72) * vec3(0.95, 0.12, 0.04);
        color = base + redHalo * 0.65;
        color = mix(color * vec3(0.84, 1.02, 1.12), color * vec3(1.10, 1.00, 0.94), color);
        color = sCurve(color, 0.40);
        color += (rand(uv) - 0.5) * 0.038;

    } else if (uPreset == 12) {
        // 12: POLAROID SX-70 (Muted Pastel Fade, Teal Shadows, Creamy Cast)
        color = texture2D(sTexture, uv).rgb;
        color = color * vec3(0.96, 0.98, 0.90) + vec3(0.055, 0.06, 0.048);
        color = pow(clamp(color, 0.0, 1.0), vec3(0.88, 0.92, 1.04));
        color += (rand(uv) - 0.5) * 0.028;

    } else if (uPreset == 13) {
        // 13: PORTRA 400 (Natural Golden Skin Tones, Pastel Highlights)
        color = texture2D(sTexture, uv).rgb;
        color = sCurve(color, 0.25);
        color = color * vec3(1.04, 1.02, 0.96) + vec3(0.022, 0.018, 0.015);
        color += (rand(uv) - 0.5) * 0.02;

    } else if (uPreset == 14) {
        // 14: VELVIA 50 (Ultra-Vivid Slide Film Greens & Magentas)
        color = sCurve(texture2D(sTexture, uv).rgb, 0.70);
        float y = rgb2yiq(color).x;
        color = mix(vec3(y), color, 1.38);
        color *= vec3(1.04, 1.02, 1.06);

    } else {
        // 15: MINI DV '99 (Camcorder Chromatic Aberration + Hard Digital Sharpness)
        float shift = 0.0032;
        color.r = texture2D(sTexture, clamp(uv + vec2(shift, 0.0), 0.0, 1.0)).r;
        color.g = texture2D(sTexture, uv).g;
        color.b = texture2D(sTexture, clamp(uv - vec2(shift, 0.0), 0.0, 1.0)).b;
        color = sCurve(color, 0.48);
        color *= mix(0.95, 1.0, mod(floor(uv.y * 520.0), 2.0));
        color += (rand(uv * uTime) - 0.5) * 0.032;
    }

    gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
