package com.anistation.tv.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.util.concurrent.atomic.AtomicReference

/**
 * Media3 [GlEffect] running single-pass anime video enhancement & upscaling shaders on the TV GPU.
 *
 * Reads [configRef] atomically on every rendered frame so intensity, mode, quality-gate threshold,
 * and A/B "Original vs Enhanced" comparison update instantaneously without reloading the stream.
 */
@UnstableApi
class AnimeUpscalerGlEffect(
    private val configRef: AtomicReference<VideoEnhanceConfig>,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        AnimeUpscalerGlShaderProgram(configRef, useHdr)

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        // Keep the program attached when the effect is installed so live toggling of intensity,
        // threshold (<= 720p vs <= 1080p), and A/B compare works seamlessly without stream reload.
        return false
    }
}

@UnstableApi
private class AnimeUpscalerGlShaderProgram(
    private val configRef: AtomicReference<VideoEnhanceConfig>,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

    private val glProgram: GlProgram = try {
        GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
            setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
            setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
        }
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    private var inputWidth: Int = 1
    private var inputHeight: Int = 1
    private var outputWidth: Int = 1
    private var outputHeight: Int = 1
    private val texelSizeUniform = FloatArray(2)
    private val inputSizeUniform = FloatArray(2)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        this.inputWidth = inputWidth.coerceAtLeast(1)
        this.inputHeight = inputHeight.coerceAtLeast(1)
        texelSizeUniform[0] = 1.0f / this.inputWidth.toFloat()
        texelSizeUniform[1] = 1.0f / this.inputHeight.toFloat()
        inputSizeUniform[0] = this.inputWidth.toFloat()
        inputSizeUniform[1] = this.inputHeight.toFloat()
        val config = configRef.get()
        val (outW, outH) = VideoEnhanceLogic.computeOutputDimensions(
            inputWidth = this.inputWidth,
            inputHeight = this.inputHeight,
            config = config,
        )
        this.outputWidth = outW
        this.outputHeight = outH
        return Size(outW, outH)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val config = configRef.get()
        val effectiveMode = config.effectiveShaderModeIdFor(inputWidth, inputHeight)
        val intensity = config.normalizedIntensity
        val isUpscaling = if (outputWidth > inputWidth || outputHeight > inputHeight) 1.0f else 0.0f

        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex = */ 0)
            glProgram.setFloatsUniform("uTexelSize", texelSizeUniform)
            glProgram.setFloatsUniform("uInputSize", inputSizeUniform)
            glProgram.setFloatUniform("uMode", effectiveMode.toFloat())
            glProgram.setFloatUniform("uIntensity", intensity)
            glProgram.setFloatUniform("uIsUpscaling", isUpscaling)
            glProgram.bindAttributesAndUniforms()

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first = */ 0, /* count = */ 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        // GLSL ES 1.00 — 100% compatible with both OpenGL ES 2.0 (Media3 SDR) and ES 3.0 contexts
        // on Yandex TV Station (MediaTek / Mali-G52) and Android TV devices.
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            uniform mat4 uTransformationMatrix;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = uTransformationMatrix * aFramePosition;
                vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision highp float;

            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform vec2 uInputSize;
            uniform float uMode;
            uniform float uIntensity;
            uniform float uIsUpscaling;

            varying vec2 vTexSamplingCoord;

            float luma(vec3 c) {
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            float max3(float a, float b, float c) {
                return max(a, max(b, c));
            }

            float min3(float a, float b, float c) {
                return min(a, min(b, c));
            }

            // Interleaved gradient noise for lightweight spatial debanding without shimmer
            float ign(vec2 p) {
                return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
            }

            // Lightweight anime gradient debanding: smooths 8-bit H.264 banding in flat sky/shadows
            // while strictly leaving sharp edges and dark lineart untouched.
            vec3 applyDeband(vec3 center, vec2 uv, float strength) {
                float noise = ign(uv * uInputSize);
                float radius = mix(1.5, 3.2, strength);
                float angle = noise * 6.2831853;
                vec2 d1 = vec2(cos(angle), sin(angle)) * radius * uTexelSize;
                vec2 d2 = vec2(-d1.y, d1.x);

                vec3 s1 = texture2D(uTexSampler, clamp(uv + d1, 0.0, 1.0)).rgb;
                vec3 s2 = texture2D(uTexSampler, clamp(uv - d1, 0.0, 1.0)).rgb;
                vec3 s3 = texture2D(uTexSampler, clamp(uv + d2, 0.0, 1.0)).rgb;
                vec3 s4 = texture2D(uTexSampler, clamp(uv - d2, 0.0, 1.0)).rgb;

                vec3 avg = 0.25 * (s1 + s2 + s3 + s4);
                vec3 diff = abs(center - avg);
                float maxDiff = max3(diff.r, diff.g, diff.b);

                // Threshold keeps flat gradients smooth (~10-16/255) and preserves detail above it
                float threshold = mix(0.024, 0.048, strength);
                float blend = smoothstep(threshold, threshold * 0.25, maxDiff) * mix(0.35, 0.72, strength);
                vec3 dither = vec3((noise - 0.5) / 255.0);
                return clamp(mix(center, avg, blend) + dither, 0.0, 1.0);
            }

            // AMD FidelityFX CAS (Contrast Adaptive Sharpening) with anti-ringing clamp
            vec3 applyCas(vec3 c, vec3 n, vec3 s, vec3 w, vec3 e, float sharpness) {
                vec3 mn = min(c, min(min(n, s), min(w, e)));
                vec3 mx = max(c, max(max(n, s), max(w, e)));

                vec3 rcpMx = vec3(1.0) / max(mx, vec3(0.0001));
                vec3 amp = clamp(min(mn, vec3(1.0) - mx) * rcpMx, 0.0, 1.0);
                amp = sqrt(amp);

                float peak = -1.0 / mix(8.5, 4.4, clamp(sharpness, 0.0, 1.0));
                vec3 weight = amp * peak;
                vec3 rcpWeight = vec3(1.0) / (vec3(1.0) + 4.0 * weight);

                vec3 outColor = ((n + s + w + e) * weight + c) * rcpWeight;
                return clamp(outColor, mn * 0.96, min(vec3(1.0), mx * 1.04));
            }

            // Edge-clamped Catmull-Rom / Lanczos-like single-pass upsample for sub-1080p frames
            vec3 sampleSharperUpscale(vec2 uv, vec3 c, vec3 n, vec3 s, vec3 w, vec3 e, float amount) {
                vec2 f = fract(uv * uInputSize - 0.5);
                vec2 edgeBias = abs(f - 0.5);
                float subpixel = clamp((edgeBias.x + edgeBias.y) * 0.75, 0.0, 1.0);

                // Negative-lobe contrast recovery clamped to local neighborhood to avoid ringing
                vec3 blur = 0.25 * (n + s + w + e);
                vec3 mn = min(c, min(min(n, s), min(w, e)));
                vec3 mx = max(c, max(max(n, s), max(w, e)));
                vec3 crisp = c + (c - blur) * (0.45 * amount * (0.6 + 0.4 * subpixel));
                return clamp(crisp, mn, mx);
            }

            void main() {
                vec2 uv = vTexSamplingCoord;
                vec3 c = texture2D(uTexSampler, uv).rgb;

                // Mode 0: exact passthrough (used for OFF, auto-skipped 1080p/4K, and A/B compare)
                if (uMode < 0.5) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                }

                vec2 dx = vec2(uTexelSize.x, 0.0);
                vec2 dy = vec2(0.0, uTexelSize.y);

                vec3 n = texture2D(uTexSampler, clamp(uv - dy, 0.0, 1.0)).rgb;
                vec3 s = texture2D(uTexSampler, clamp(uv + dy, 0.0, 1.0)).rgb;
                vec3 w = texture2D(uTexSampler, clamp(uv - dx, 0.0, 1.0)).rgb;
                vec3 e = texture2D(uTexSampler, clamp(uv + dx, 0.0, 1.0)).rgb;

                // Mode 1: CAS + Deband (lightweight sharpness + gradient cleanup)
                if (uMode < 1.5) {
                    vec3 debanded = applyDeband(c, uv, uIntensity * 0.75);
                    vec3 sharpened = applyCas(debanded, n, s, w, e, uIntensity);
                    gl_FragColor = vec4(sharpened, 1.0);
                    return;
                }

                // Sample 4 corners for 3x3 anime lineart & directional FSR analysis
                vec3 nw = texture2D(uTexSampler, clamp(uv - dx - dy, 0.0, 1.0)).rgb;
                vec3 ne = texture2D(uTexSampler, clamp(uv + dx - dy, 0.0, 1.0)).rgb;
                vec3 sw = texture2D(uTexSampler, clamp(uv - dx + dy, 0.0, 1.0)).rgb;
                vec3 se = texture2D(uTexSampler, clamp(uv + dx + dy, 0.0, 1.0)).rgb;

                // Mode 2: Anime4K Fast (line restoration / thinning + dark ink boost + deband + CAS)
                if (uMode < 2.5) {
                    vec3 base = (uIsUpscaling > 0.5)
                        ? sampleSharperUpscale(uv, c, n, s, w, e, uIntensity)
                        : c;
                    base = applyDeband(base, uv, uIntensity * 0.6);

                    float lC  = luma(base);
                    float lN  = luma(n);
                    float lS  = luma(s);
                    float lW  = luma(w);
                    float lE  = luma(e);
                    float lNW = luma(nw);
                    float lNE = luma(ne);
                    float lSW = luma(sw);
                    float lSE = luma(se);

                    // Sobel gradient magnitude for anime ink edges
                    float gx = (lNE + 2.0 * lE + lSE) - (lNW + 2.0 * lW + lSW);
                    float gy = (lSW + 2.0 * lS + lSE) - (lNW + 2.0 * lN + lNE);
                    float grad = clamp(sqrt(gx * gx + gy * gy), 0.0, 1.0);

                    // Local 3x3 extrema for Anime4K line thinning & darkening
                    vec3 minCross = min(base, min(min(n, s), min(w, e)));
                    vec3 maxCross = max(base, max(max(n, s), max(w, e)));
                    vec3 minAll = min(minCross, min(min(nw, ne), min(sw, se)));
                    vec3 maxAll = max(maxCross, max(max(nw, ne), max(sw, se)));

                    float lAvg = (lN + lS + lW + lE + 0.5 * (lNW + lNE + lSW + lSE)) / 6.0;
                    float darkLineMask = smoothstep(0.08, 0.35, grad) * smoothstep(0.01, 0.14, lAvg - lC);
                    float brightEdgeMask = smoothstep(0.10, 0.42, grad) * smoothstep(0.01, 0.14, lC - lAvg);

                    // Thin blurry halos around dark anime outlines by pushing edge pixels toward clean extrema
                    vec3 thinned = mix(base, minAll, darkLineMask * 0.32 * uIntensity);
                    thinned = mix(thinned, maxAll, brightEdgeMask * 0.18 * uIntensity);

                    // Subtle dark ink darkening (keeps faces/sky untouched, makes outlines crisp)
                    float inkDarken = 1.0 - (darkLineMask * 0.14 * uIntensity);
                    thinned *= inkDarken;

                    // Final highlight-clamped CAS pass
                    vec3 finalColor = applyCas(thinned, n, s, w, e, uIntensity * 0.85);
                    finalColor = clamp(finalColor, minAll * 0.92, maxAll);
                    gl_FragColor = vec4(finalColor, 1.0);
                    return;
                }

                // Mode 3: FSR-inspired Edge-Adaptive Spatial Upsampling + RCAS
                float lN = luma(n);
                float lS = luma(s);
                float lW = luma(w);
                float lE = luma(e);
                float lNW = luma(nw);
                float lNE = luma(ne);
                float lSW = luma(sw);
                float lSE = luma(se);

                // Estimate dominant edge direction (horizontal vs vertical vs diagonal)
                float dirH = abs(lW - lE);
                float dirV = abs(lN - lS);
                float dirD1 = abs(lNW - lSE);
                float dirD2 = abs(lNE - lSW);

                // Weight sampling along the edge (perpendicular to gradient) to suppress stair-stepping
                float wH = 1.0 / (0.04 + dirH);
                float wV = 1.0 / (0.04 + dirV);
                float wD1 = 0.7 / (0.04 + dirD1);
                float wD2 = 0.7 / (0.04 + dirD2);
                float wSum = wH + wV + wD1 + wD2;

                vec3 edgeSmooth = (
                    (w + e) * 0.5 * wH +
                    (n + s) * 0.5 * wV +
                    (nw + se) * 0.5 * wD1 +
                    (ne + sw) * 0.5 * wD2
                ) / wSum;

                float aniso = clamp(abs(dirH - dirV) / (dirH + dirV + 0.001), 0.0, 1.0);
                vec3 easu = mix(c, edgeSmooth, aniso * 0.24 * uIntensity);

                if (uIsUpscaling > 0.5) {
                    easu = sampleSharperUpscale(uv, easu, n, s, w, e, uIntensity * 0.9);
                }

                // RCAS with strict local min/max anti-ringing clamp
                vec3 rcas = applyCas(easu, n, s, w, e, uIntensity * 1.05);
                vec3 localMin = min(c, min(min(n, s), min(w, e)));
                vec3 localMax = max(c, max(max(n, s), max(w, e)));
                vec3 clamped = clamp(rcas, localMin * 0.96, min(vec3(1.0), localMax * 1.04));

                gl_FragColor = vec4(clamped, 1.0);
            }
        """
    }
}
