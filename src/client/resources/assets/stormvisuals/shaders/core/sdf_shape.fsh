#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec2 vLocalPos;
flat in int vShapeIndex;
flat in float vGlobalAlpha;

out vec4 fragColor;

const float PI = 3.14159265359;
const float TWO_PI = 6.28318530718;

vec4 fetchSlot(int slot) {
    return texelFetch(Sampler0, ivec2(slot, vShapeIndex), 0);
}

// ---------- SDF Primitives (exact pixel space, Y-down screen coordinates) ----------

float sdRoundedRect(vec2 p, vec2 halfSize, vec4 radii) {
    // radii: x = TL, y = TR, z = BR, w = BL (Y-down: y < 0 is TOP, y >= 0 is BOTTOM)
    vec2 topOrBottom = (p.y < 0.0) ? radii.xy : radii.wz; // .x = left, .y = right
    float r = (p.x < 0.0) ? topOrBottom.x : topOrBottom.y;
    r = clamp(r, 0.0, min(halfSize.x, halfSize.y));
    vec2 q = abs(p) - halfSize + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float sdCircle(vec2 p, vec2 halfSize) {
    return length(p) - min(halfSize.x, halfSize.y);
}

float sdEllipse(vec2 p, vec2 ab) {
    ab = max(ab, vec2(0.001));
    if (abs(ab.x - ab.y) < 0.001) {
        return length(p) - ab.x;
    }
    vec2 pa = abs(p);
    float k0 = length(pa / ab);
    float k1 = length(pa / (ab * ab));
    if (k0 < 0.0001) {
        return -min(ab.x, ab.y);
    }
    return k0 * (k0 - 1.0) / k1;
}

float sdSegment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    float denom = max(dot(ba, ba), 1e-6);
    float h = clamp(dot(pa, ba) / denom, 0.0, 1.0);
    return length(pa - ba * h);
}

float sdTriangle(vec2 p, vec2 p0, vec2 p1, vec2 p2, float cornerRadius) {
    vec2 e0 = p1 - p0, e1 = p2 - p1, e2 = p0 - p2;
    vec2 v0 = p - p0, v1 = p - p1, v2 = p - p2;
    vec2 pq0 = v0 - e0 * clamp(dot(v0, e0) / max(dot(e0, e0), 1e-6), 0.0, 1.0);
    vec2 pq1 = v1 - e1 * clamp(dot(v1, e1) / max(dot(e1, e1), 1e-6), 0.0, 1.0);
    vec2 pq2 = v2 - e2 * clamp(dot(v2, e2) / max(dot(e2, e2), 1e-6), 0.0, 1.0);
    float s = sign(e0.x * e2.y - e0.y * e2.x);
    if (s == 0.0) s = 1.0;
    vec2 d = min(
        min(vec2(dot(pq0, pq0), s * (v0.x * e0.y - v0.y * e0.x)),
            vec2(dot(pq1, pq1), s * (v1.x * e1.y - v1.y * e1.x))),
        vec2(dot(pq2, pq2), s * (v2.x * e2.y - v2.y * e2.x))
    );
    return -sqrt(d.x) * sign(d.y) - cornerRadius;
}

vec2 rotate2d(vec2 p, float angle) {
    float c = cos(angle);
    float s = sin(angle);
    return vec2(c * p.x - s * p.y, s * p.x + c * p.y);
}

float sdRegularPolygon(vec2 p, float radius, float sides, float rotation, float cornerRadius) {
    float n = max(floor(sides + 0.5), 3.0);
    float rEff = max(radius - cornerRadius, 0.5);
    vec2 rp = rotate2d(p, -rotation);
    float an = PI / n;
    float a = mod(atan(rp.y, rp.x) + an, 2.0 * an) - an;
    vec2 q = length(rp) * vec2(cos(a), abs(sin(a)));
    vec2 edgeDir = vec2(cos(an), sin(an));
    // Apothem line at x = rEff * cos(an), y in [0, rEff * sin(an)]
    float apothem = rEff * cos(an);
    float halfEdge = rEff * sin(an);
    vec2 d = vec2(q.x - apothem, max(q.y - halfEdge, 0.0));
    float dist = (d.x > 0.0 || d.y > 0.0) ? length(max(d, 0.0)) : d.x;
    return dist - cornerRadius;
}

float sdStar(vec2 p, float outerRadius, float points, float innerRatio, float rotation, float cornerRadius) {
    float n = max(floor(points + 0.5), 3.0);
    float rOuter = max(outerRadius - cornerRadius, 1.0);
    float rInner = rOuter * clamp(innerRatio, 0.12, 0.98);
    vec2 rp = rotate2d(p, -rotation);
    float an = PI / n;
    float a = mod(atan(rp.y, rp.x) + an, 2.0 * an) - an;
    vec2 q = length(rp) * vec2(cos(a), abs(sin(a)));

    // Segment from outer tip A = (rOuter, 0) to inner valley B = rInner * (cos(an), sin(an))
    vec2 A = vec2(rOuter, 0.0);
    vec2 B = vec2(cos(an), sin(an)) * rInner;
    vec2 ba = B - A;
    vec2 qa = q - A;
    float t = clamp(dot(qa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);
    vec2 diff = qa - ba * t;
    // Outward normal for segment A->B in first quadrant points to (+x, +y): cross(ba, qa) < 0 is outside
    float crossVal = ba.x * qa.y - ba.y * qa.x;
    float sgn = (crossVal < 0.0) ? 1.0 : -1.0;
    return length(diff) * sgn - cornerRadius;
}

float sdArc(vec2 p, float outerRadius, float startAngle, float sweepAngle, float thickness, float capRoundness) {
    float absSweep = abs(sweepAngle);
    float tb = max(thickness * 0.5, 0.5);
    float midR = max(outerRadius - tb, 0.5);

    if (absSweep >= TWO_PI - 0.001) {
        return abs(length(p) - midR) - tb;
    }

    float centerAngle = startAngle + sweepAngle * 0.5;
    vec2 rp = rotate2d(p, -centerAngle);
    rp.y = abs(rp.y);

    float halfAp = clamp(absSweep * 0.5, 0.001, PI);
    vec2 sc = vec2(cos(halfAp), sin(halfAp));

    // Distance to arc centerline
    float k = (sc.x * rp.y > sc.y * rp.x) ? length(rp - sc * midR) : abs(length(rp) - midR);
    if (capRoundness > 0.5) {
        return k - tb;
    }
    // Flat cap variant
    float ringD = abs(length(p) - midR) - tb;
    float angD = (atan(rp.y, rp.x) - halfAp) * midR;
    return max(ringD, angD);
}

float sdSquircle(vec2 p, vec2 halfSize, float power) {
    vec2 ab = max(halfSize, vec2(1.0));
    float n = clamp(power, 1.2, 16.0);
    vec2 q = abs(p) / ab;
    vec2 qn = pow(max(q, vec2(1e-6)), vec2(n));
    float f = pow(qn.x + qn.y, 1.0 / n) - 1.0;
    // Analytical gradient magnitude in pixel space for accurate AA & border width
    vec2 grad = pow(max(q, vec2(1e-6)), vec2(n - 1.0)) * pow(max(qn.x + qn.y, 1e-6), (1.0 / n) - 1.0) / ab;
    float gradLen = max(length(grad), 1e-5);
    return f / gradLen;
}

float sdCustomPolygon(vec2 p, vec4 p0, vec4 p1, vec4 p2, vec4 p3) {
    vec2 v[8];
    v[0] = p0.xy;
    v[1] = p0.zw;
    v[2] = p1.xy;
    v[3] = p1.zw;
    v[4] = p2.xy;
    v[5] = p2.zw;
    v[6] = p3.xy;
    v[7] = vec2(0.0);

    int count = clamp(int(round(p3.z)), 3, 7);
    float cornerRadius = max(p3.w, 0.0);

    float d = dot(p - v[0], p - v[0]);
    float s = 1.0;
    for (int i = 0; i < 7; i++) {
        if (i >= count) break;
        int j = (i == 0) ? (count - 1) : (i - 1);
        vec2 vi = v[i];
        vec2 vj = v[j];
        vec2 e = vj - vi;
        vec2 w = p - vi;
        vec2 b = w - e * clamp(dot(w, e) / max(dot(e, e), 1e-6), 0.0, 1.0);
        d = min(d, dot(b, b));

        bvec3 cond = bvec3(p.y >= vi.y, p.y < vj.y, e.x * w.y > e.y * w.x);
        if (all(cond) || all(not(cond))) {
            s = -s;
        }
    }
    return s * sqrt(d) - cornerRadius;
}

float evalShapeSdf(vec2 p, vec2 halfSize, int shapeType, vec4 radii, vec4 p0, vec4 p1, vec4 p2, vec4 p3) {
    if (shapeType == 0) {
        return sdRoundedRect(p, halfSize, radii);
    } else if (shapeType == 1) {
        return sdCircle(p, halfSize);
    } else if (shapeType == 2) {
        return sdEllipse(p, halfSize);
    } else if (shapeType == 3) {
        return sdTriangle(p, p0.xy, p0.zw, p1.xy, max(p1.z, radii.x));
    } else if (shapeType == 4) {
        return sdRegularPolygon(p, min(halfSize.x, halfSize.y), p0.x, p0.y, radii.x);
    } else if (shapeType == 5) {
        return sdStar(p, min(halfSize.x, halfSize.y), p0.x, p0.z, p0.y, radii.x);
    } else if (shapeType == 6) {
        return sdArc(p, min(halfSize.x, halfSize.y), p0.x, p0.y, p0.z, p0.w);
    } else if (shapeType == 7) {
        return sdSegment(p, p0.xy, p0.zw) - max(p1.x, 0.5);
    } else if (shapeType == 8) {
        return sdSquircle(p, halfSize, p0.x);
    } else {
        return sdCustomPolygon(p, p0, p1, p2, p3);
    }
}

// ---------- Multi-Corner & Multi-Mode Gradient Evaluation ----------

vec4 evalGradient(vec2 uv, vec4 cTL, vec4 cTR, vec4 cBR, vec4 cBL, int mode, float angle, vec2 center, float scale) {
    vec2 centered = (uv - center) / max(scale, 0.05);

    if (mode == 0) {
        // 4-Corner Bilinear Gradient (with optional rotation around center!)
        vec2 ruv = rotate2d(centered, -angle) + center;
        vec2 t = clamp(ruv, 0.0, 1.0);
        vec4 topMix = mix(cTL, cTR, t.x);
        vec4 botMix = mix(cBL, cBR, t.x);
        return mix(topMix, botMix, t.y);
    } else if (mode == 1) {
        // Angled Linear 4-Stop Gradient along angle
        vec2 dir = vec2(cos(angle), sin(angle));
        float proj = clamp(dot(centered, dir) + 0.5, 0.0, 1.0);
        if (proj < 0.333333) {
            return mix(cTL, cTR, proj * 3.0);
        } else if (proj < 0.666667) {
            return mix(cTR, cBR, (proj - 0.333333) * 3.0);
        } else {
            return mix(cBR, cBL, (proj - 0.666667) * 3.0);
        }
    } else if (mode == 2) {
        // Radial Gradient: cTL at center -> outer ring blends cTR/cBR/cBL by angle
        float dist = clamp(length(centered) * 2.0, 0.0, 1.0);
        float ang = fract((atan(centered.y, centered.x) - angle) / TWO_PI);
        vec4 outerCol;
        if (ang < 0.333333) {
            outerCol = mix(cTR, cBR, ang * 3.0);
        } else if (ang < 0.666667) {
            outerCol = mix(cBR, cBL, (ang - 0.333333) * 3.0);
        } else {
            outerCol = mix(cBL, cTR, (ang - 0.666667) * 3.0);
        }
        return mix(cTL, outerCol, smoothstep(0.0, 1.0, dist));
    } else {
        // Conic / Angular Sweep Gradient: seamless 360-degree sweep TL -> TR -> BR -> BL -> TL
        float ang = fract((atan(centered.y, centered.x) - angle) / TWO_PI);
        float seg = ang * 4.0;
        if (seg < 1.0) {
            return mix(cTL, cTR, seg);
        } else if (seg < 2.0) {
            return mix(cTR, cBR, seg - 1.0);
        } else if (seg < 3.0) {
            return mix(cBR, cBL, seg - 2.0);
        } else {
            return mix(cBL, cTL, seg - 3.0);
        }
    }
}

// Porter-Duff "src OVER dst" in straight-alpha space
vec4 alphaOver(vec4 src, vec4 dst) {
    float outA = src.a + dst.a * (1.0 - src.a);
    if (outA <= 1e-5) {
        return vec4(0.0);
    }
    vec3 outRgb = (src.rgb * src.a + dst.rgb * dst.a * (1.0 - src.a)) / outA;
    return vec4(outRgb, outA);
}

void main() {
    vec4 meta      = fetchSlot(0);
    vec4 radii     = fetchSlot(1);
    vec4 cTL       = fetchSlot(2);
    vec4 cTR       = fetchSlot(3);
    vec4 cBR       = fetchSlot(4);
    vec4 cBL       = fetchSlot(5);
    vec4 bTL       = fetchSlot(6);
    vec4 bTR       = fetchSlot(7);
    vec4 bBR       = fetchSlot(8);
    vec4 bBL       = fetchSlot(9);
    vec4 borderFx  = fetchSlot(10);
    vec4 shadowCol = fetchSlot(11);
    vec4 shadowGrd = fetchSlot(12);
    vec4 gradExtra = fetchSlot(13);
    vec4 p0        = fetchSlot(14);
    vec4 p1        = fetchSlot(15);
    vec4 p2        = fetchSlot(16);
    vec4 p3        = fetchSlot(17);

    vec2 size = max(meta.xy, vec2(1.0));
    vec2 halfSize = size * 0.5;
    int shapeType = int(round(meta.z));
    float customAa = meta.w;

    float borderWidth    = borderFx.x;
    float borderAlign    = borderFx.y;
    float shadowSoftness = borderFx.z;
    float shadowSpread   = borderFx.w;

    vec2 shadowOffset = shadowGrd.xy;
    int gradMode      = int(round(shadowGrd.z));
    float gradAngle   = shadowGrd.w;

    vec2 gradCenter  = gradExtra.xy;
    float gradScale  = gradExtra.z;
    float sheenAmt   = gradExtra.w;

    // Local coordinates centered at (0, 0)
    vec2 p = vLocalPos - halfSize;
    vec2 uv = vLocalPos / size;

    float d = evalShapeSdf(p, halfSize, shapeType, radii, p0, p1, p2, p3);
    float aa = (customAa > 0.0) ? customAa : max(fwidth(d) * 0.65, 0.35);

    vec4 accum = vec4(0.0);

    // 1. Soft Drop Shadow / Outer Glow
    if (shadowSoftness > 0.0 && shadowCol.a > 0.001) {
        float ds = evalShapeSdf(p - shadowOffset, halfSize, shapeType, radii, p0, p1, p2, p3) - shadowSpread;
        float t = 1.0 - smoothstep(-shadowSoftness * 0.35, shadowSoftness, ds);
        float falloff = t * t * (3.0 - 2.0 * t);
        vec4 sLayer = vec4(shadowCol.rgb, shadowCol.a * falloff);
        accum = alphaOver(sLayer, accum);
    }

    // 2. Main Shape Fill
    float fillMask = 1.0 - smoothstep(-aa, aa, d);
    if (fillMask > 0.001) {
        vec4 fillCol = evalGradient(uv, cTL, cTR, cBR, cBL, gradMode, gradAngle, gradCenter, gradScale);
        if (sheenAmt > 0.001) {
            float topRim = smoothstep(0.55, 0.0, uv.y) * sheenAmt * 0.22;
            float edgeGlow = smoothstep(-6.0, 0.0, d) * sheenAmt * 0.14;
            fillCol.rgb = clamp(fillCol.rgb + vec3(topRim + edgeGlow), 0.0, 1.0);
        }
        vec4 fLayer = vec4(fillCol.rgb, fillCol.a * fillMask);
        accum = alphaOver(fLayer, accum);
    }

    // 3. Border / Outline
    if (borderWidth > 0.001) {
        float bMin, bMax;
        if (borderAlign < -0.5) {
            // Inner border
            bMin = -borderWidth;
            bMax = 0.0;
        } else if (borderAlign > 0.5) {
            // Outer border
            bMin = 0.0;
            bMax = borderWidth;
        } else {
            // Centered border
            bMin = -borderWidth * 0.5;
            bMax = borderWidth * 0.5;
        }
        float outerMask = 1.0 - smoothstep(-aa, aa, d - bMax);
        float innerMask = 1.0 - smoothstep(-aa, aa, d - bMin);
        float borderMask = clamp(outerMask - innerMask, 0.0, 1.0);
        if (borderMask > 0.001) {
            vec4 borderCol = evalGradient(uv, bTL, bTR, bBR, bBL, gradMode, gradAngle, gradCenter, gradScale);
            vec4 bLayer = vec4(borderCol.rgb, borderCol.a * borderMask);
            accum = alphaOver(bLayer, accum);
        }
    }

    accum.a *= vGlobalAlpha;
    vec4 finalColor = accum * ColorModulator;
    if (finalColor.a <= 0.001) {
        discard;
    }
    fragColor = finalColor;
}
