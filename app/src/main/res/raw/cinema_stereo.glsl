#version 300 es
precision highp float;
in vec2 uv;
out vec4 pixel;
uniform highp sampler2D imageTex, depthTex;
uniform float shift, plane, foregroundGain;
uniform int quality;

float depthAt(vec2 p) {
    return textureLod(depthTex, p, 0.).r;
}

float offset(float z, float stepX) {
    // Only expand the near half of the depth map. Keep the screen plane independent.
    float nearDepth = max(0., 2. * z - 1.);
    float boosted = z + .5 * foregroundGain * nearDepth * nearDepth;
    // Keep ordinary disparity linear, then compress the near range without flattening it.
    float disparity = (boosted - plane) * abs(stepX);
    float excess = max(0., disparity - .015);
    float limited = clamp(disparity, -.02, .015) + excess / (1. + excess / .065);
    return sign(stepX) * limited;
}

// Search the epipolar line for sources that project back to this output pixel.
// When several surfaces overlap, keep the closest one.
float sourceX(vec2 p, float stepX) {
    float center = depthAt(p);
    if (quality == 0) return p.x + offset(center, stepX);
    int steps = quality == 1 ? 4 : 8;
    float tolerance = .65 / float(textureSize(depthTex, 0).x);
    float best = -1.;
    float source = p.x;
    float farDepth = center;
    float background = p.x;
    for (int i = 0; i <= steps; ++i) {
        float guess = float(i) / float(steps);
        float probe = p.x + offset(guess, stepX);
        float d = depthAt(vec2(probe, p.y));
        float x = p.x + offset(d, stepX);
        float actual = depthAt(vec2(x, p.y));
        float error = abs(x - offset(actual, stepX) - p.x);
        if (error <= tolerance && actual > best) {
            best = actual;
            source = x;
        }
        // Prefer visible background over stretching the foreground into a gap.
        if (d < farDepth || (d == farDepth && abs(probe - x) < abs(background - x))) {
            farDepth = d;
            background = probe;
        }
    }
    return best < 0. ? background : source;
}

void main() {
    vec2 p = vec2(fract(uv.x * 2.), uv.y);
    float eye = uv.x < .5 ? -1. : 1.;
    float margin = max(.035, 1.5 * abs(offset(1., shift)));
    float edge = smoothstep(0., margin, min(p.x, 1. - p.x));
    p.x = sourceX(p, eye * shift) * edge + p.x * (1. - edge);
    pixel = vec4(textureLod(imageTex, p, 0.).rgb, 1.);
}
