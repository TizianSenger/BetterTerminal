/*
 * Rechenschritte neuronaler Netze fuer die Grafikkarte. Bilder liegen in Scheiben: je vier Kanaele eine Ebene aus
 * float4, Ebene nach Ebene. x und y sind der Bildpunkt, z die Scheibe.
 */

__kernel void convolve(__global const float4* in, __global const float4* weights, __global const float4* bias, __global float4* out,
                       int iw, int ih, int is, int ow, int oh, int kw, int kh, int sx, int sy, int px, int py, int dx, int dy) {
    int x = get_global_id(0);
    int y = get_global_id(1);
    int z = get_global_id(2);
    float4 sum = bias[z];
    __global const float4* w = weights + z * is * kh * kw * 4;
    for (int s = 0; s < is; s++) {
        __global const float4* plane = in + s * ih * iw;
        for (int ky = 0; ky < kh; ky++) {
            int yy = y * sy - py + ky * dy;
            for (int kx = 0; kx < kw; kx++, w += 4) {
                int xx = x * sx - px + kx * dx;
                if (yy < 0 || yy >= ih || xx < 0 || xx >= iw) continue;
                float4 v = plane[yy * iw + xx];
                sum += v.x * w[0] + v.y * w[1] + v.z * w[2] + v.w * w[3];
            }
        }
    }
    out[(z * oh + y) * ow + x] = sum;
}

/* Alles Folgende rechnet Punkt fuer Punkt; wo er liegt, ist dabei egal. */
#define INDEX ((get_global_id(2) * get_global_size(1) + get_global_id(1)) * get_global_size(0) + get_global_id(0))

__kernel void leaky(__global const float4* in, __global float4* out, float slope) {
    size_t i = INDEX;
    out[i] = select(in[i], in[i] * slope, isless(in[i], (float4)(0)));
}

__kernel void prelu(__global const float4* in, __global const float4* slopes, __global float4* out, int plane) {
    size_t i = INDEX;
    out[i] = select(in[i], in[i] * slopes[i / plane], isless(in[i], (float4)(0)));
}

__kernel void shift(__global const float4* in, __global const float4* factors, __global const float4* offsets, __global float4* out, int plane) {
    size_t i = INDEX;
    out[i] = in[i] * factors[i / plane] + offsets[i / plane];
}

__kernel void add(__global const float4* a, __global const float4* b, __global float4* out, float factor) {
    size_t i = INDEX;
    out[i] = a[i] * factor + b[i];
}

__kernel void scale(__global const float4* in, __global float4* out, float factor) {
    size_t i = INDEX;
    out[i] = in[i] * factor;
}

__kernel void copy(__global const float4* in, __global float4* out, int offset) {
    size_t i = INDEX;
    out[offset + i] = in[i];
}

__kernel void enlarge(__global const float4* in, __global float4* out, int iw, int ih, int factor) {
    out[INDEX] = in[(get_global_id(2) * ih + get_global_id(1) / factor) * iw + get_global_id(0) / factor];
}
