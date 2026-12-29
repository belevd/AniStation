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
 *
 * Performance note (Yandex TV Station / Mali-G52):
 * Every mode uses at most 9 L1-cache-coherent texture fetches per pixel with zero trig (`sin`/`cos`)
 * and zero per-frame Java allocations so 24fps/30fps 720p -> 1080p playback stays butter-smooth.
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
        //
        // v2 tuning (based on live Yandex TV Station testing):
        // - Max 9 L1-cached coherent texture taps per pixel in all modes (zero sin/cos random taps).
        // - Hardware-accelerated 5-tap Catmull-Rom cubic upsampling for 720p -> 1080p before line/edge work.
        // - Luma-only sharpening & strict [minLuma, maxLuma] anti-ringing clamp to eliminate halos & color fringes.
        // - Edge-preserving cel-shading bilateral cleanup reusing the existing 9 samples (0 extra fetches).
        // - Calibrated intensity curve: 50% = balanced daily viewing, 100% = clean crisp ceiling without artifacts.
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

            // Applies a luminance delta while preserving original RGB hue/saturation cleanly
            // (eliminates chromatic ringing and garish color fringes at high intensity).
            vec3 applyLumaDelta(vec3 c, float delta) {
                return clamp(c + vec3(delta), 0.0, 1.0);
            }

            // Luma-only AMD FidelityFX CAS with strict [minL, maxL] anti-ringing clamp (zero white halos).
            vec3 applyLumaCas(vec3 c, float lC, float lN, float lS, float lW, float lE, float strength) {
                float mnL = min(lC, min(min(lN, lS), min(lW, lE)));
                float mxL = max(lC, max(max(lN, lS), max(lW, lE)));

                float rcpMx = 1.0 / max(mxL, 0.0001);
                float amp = clamp(min(mnL, 1.0 - mxL) * rcpMx, 0.0, 1.0);
                amp = sqrt(amp);

                // Calibrated peak: gentle at 10%, crisp at 50%, clean maximum at 100% (no overcooked look)
                float peak = -1.0 / mix(10.0, 5.2, clamp(strength, 0.0, 1.0));
                float w = amp * peak;
                float rcpW = 1.0 / (1.0 + 4.0 * w);

                float casL = ((lN + lS + lW + lE) * w + lC) * rcpW;
                // Strict anti-ringing clamp prevents bright/dark halos around anime ink lines
                casL = clamp(casL, mnL, mxL);
                return applyLumaDelta(c, casL - lC);
            }

            // Fast edge-preserving bilateral cleanup on 8 already-fetched neighbors (0 extra texture reads!).
            // Smooths H.264 mosquito noise, 8-bit sky banding, and flat-area blockiness while leaving edges untouched.
            vec3 celBilateralClean(
                vec3 c,
                vec3 n, vec3 s, vec3 w, vec3 e,
                vec3 nw, vec3 ne, vec3 sw, vec3 se,
                float threshold,
                float maxBlend
            ) {
                float invT = 1.0 / max(threshold, 0.001);
                vec3 acc = c * 2.0;
                float wSum = 2.0;

                float wn  = clamp(1.0 - dot(abs(n  - c), vec3(0.45)) * invT, 0.0, 1.0);
                float ws  = clamp(1.0 - dot(abs(s  - c), vec3(0.45)) * invT, 0.0, 1.0);
                float ww  = clamp(1.0 - dot(abs(w  - c), vec3(0.45)) * invT, 0.0, 1.0);
                float we  = clamp(1.0 - dot(abs(e  - c), vec3(0.45)) * invT, 0.0, 1.0);
                float wnw = clamp(1.0 - dot(abs(nw - c), vec3(0.45)) * invT, 0.0, 1.0) * 0.7;
                float wne = clamp(1.0 - dot(abs(ne - c), vec3(0.45)) * invT, 0.0, 1.0) * 0.7;
                float wsw = clamp(1.0 - dot(abs(sw - c), vec3(0.45)) * invT, 0.0, 1.0) * 0.7;
                float wse = clamp(1.0 - dot(abs(se - c), vec3(0.45)) * invT, 0.0, 1.0) * 0.7;

                acc += n * wn + s * ws + w * ww + e * we + nw * wnw + ne * wne + sw * wsw + se * wse;
                wSum += wn + ws + ww + we + wnw + wne + wsw + wse;

                vec3 cleaned = acc / wSum;
                // Only apply smoothing where most neighbors agree (true flat cel fill, never thin details)
                float flatness = smoothstep(3.2, 6.2, wSum);
                return mix(c, cleaned, flatness * maxBlend);
            }

            // Subtle perceptual depth polish for washed-out compressed 720p streams:
            // gentle midtone S-curve + tiny saturation lift, strictly bounded so colors stay faithful.
            vec3 subtleDepthPolish(vec3 c, float amount) {
                float l = luma(c);
                // Smooth S-curve delta: slightly deepens shadows & brightens highlights without clipping
                float sCurve = l * l * (3.0 - 2.0 * l);
                vec3 contrasted = applyLumaDelta(c, (sCurve - l) * (0.14 * amount));
                // Gentle vibrance (boosts muted colors slightly more than already vivid ones)
                float l2 = luma(contrasted);
                float maxC = max(contrasted.r, max(contrasted.g, contrasted.b));
                float minC = min(contrasted.r, min(contrasted.g, contrasted.b));
                float sat = maxC - minC;
                float vibBoost = (1.0 - sat) * (0.09 * amount);
                return clamp(mix(vec3(l2), contrasted, 1.0 + vibBoost), 0.0, 1.0);
            }

            void main() {
                vec2 uv = vTexSamplingCoord;

                // Mode 0: exact passthrough (used for OFF, auto-skipped 1080p/4K, and A/B compare)
                if (uMode < 0.5) {
                    gl_FragColor = vec4(texture2D(uTexSampler, uv).rgb, 1.0);
                    return;
                }

                // Calibrated intensity curve (smooth tactile response from 10% to 100%)
                float k = clamp(uIntensity, 0.1, 1.0);
                vec2 dx = vec2(uTexelSize.x, 0.0);
                vec2 dy = vec2(0.0, uTexelSize.y);

                // =========================================================================
                // Mode 1: CAS + Deband (Native resolution, 9 coherent taps, zero trig)
                // Cleanest everyday sharpness + gradient/mosquito cleanup with minimal GPU cost.
                // =========================================================================
                if (uMode < 1.5) {
                    vec3 c  = texture2D(uTexSampler, uv).rgb;
                    vec3 n  = texture2D(uTexSampler, clamp(uv - dy, 0.0, 1.0)).rgb;
                    vec3 s  = texture2D(uTexSampler, clamp(uv + dy, 0.0, 1.0)).rgb;
                    vec3 w  = texture2D(uTexSampler, clamp(uv - dx, 0.0, 1.0)).rgb;
                    vec3 e  = texture2D(uTexSampler, clamp(uv + dx, 0.0, 1.0)).rgb;
                    vec3 nw = texture2D(uTexSampler, clamp(uv - dx - dy, 0.0, 1.0)).rgb;
                    vec3 ne = texture2D(uTexSampler, clamp(uv + dx - dy, 0.0, 1.0)).rgb;
                    vec3 sw = texture2D(uTexSampler, clamp(uv - dx + dy, 0.0, 1.0)).rgb;
                    vec3 se = texture2D(uTexSampler, clamp(uv + dx + dy, 0.0, 1.0)).rgb;

                    vec3 cleaned = celBilateralClean(c, n, s, w, e, nw, ne, sw, se, mix(0.030, 0.055, k), mix(0.35, 0.72, k));
                    vec3 sharpened = applyLumaCas(cleaned, luma(cleaned), luma(n), luma(s), luma(w), luma(e), k * 0.90);
                    vec3 polished = subtleDepthPolish(sharpened, k * 0.45);
                    gl_FragColor = vec4(polished, 1.0);
                    return;
                }

                // =========================================================================
                // Modes 2 & 3 share a true 5-Tap Hardware-Accelerated Catmull-Rom cubic
                // upsample when upscaling sub-1080p -> 1080p, plus 4 symmetric diagonal taps
                // (= 9 coherent L1-cached fetches total -> locked 24fps on Mali-G52!).
                // =========================================================================
                vec3 c;
                vec3 n;
                vec3 s;
                vec3 w;
                vec3 e;

                if (uIsUpscaling > 0.5) {
                    // Exact 5-tap Catmull-Rom using hardware GL_LINEAR center interpolation
                    vec2 texPos = uv * uInputSize - 0.5;
                    vec2 tc = floor(texPos) + 0.5;
                    vec2 f = texPos - floor(texPos);
                    vec2 f2 = f * f;
                    vec2 f3 = f2 * f;

                    vec2 w0 = f2 - 0.5 * (f3 + f);
                    vec2 w1 = 1.5 * f3 - 2.5 * f2 + 1.0;
                    vec2 w3 = 0.5 * (f3 - f2);
                    vec2 w2 = 1.0 - w0 - w1 - w3;

                    vec2 w12 = w1 + w2;
                    vec2 offset12 = w2 / max(w12, vec2(0.0001));

                    vec2 tc0  = clamp((tc - 1.0) * uTexelSize, 0.0, 1.0);
                    vec2 tc3  = clamp((tc + 2.0) * uTexelSize, 0.0, 1.0);
                    vec2 tc12 = clamp((tc + offset12) * uTexelSize, 0.0, 1.0);

                    vec3 sCenter = texture2D(uTexSampler, tc12).rgb;
                    n = texture2D(uTexSampler, vec2(tc12.x, tc0.y)).rgb;
                    s = texture2D(uTexSampler, vec2(tc12.x, tc3.y)).rgb;
                    w = texture2D(uTexSampler, vec2(tc0.x,  tc12.y)).rgb;
                    e = texture2D(uTexSampler, vec2(tc3.x,  tc12.y)).rgb;

                    float wtTop    = w12.x * w0.y;
                    float wtLeft   = w0.x  * w12.y;
                    float wtCenter = w12.x * w12.y;
                    float wtRight  = w3.x  * w12.y;
                    float wtBottom = w12.x * w3.y;
                    float wtSum    = wtTop + wtLeft + wtCenter + wtRight + wtBottom;

                    vec3 cubic = (n * wtTop + w * wtLeft + sCenter * wtCenter + e * wtRight + s * wtBottom) / wtSum;
                    // Anti-ringing clamp to local 5-tap bounding box: crisp cubic edges with 0% white halos
                    vec3 mn5 = min(sCenter, min(min(n, s), min(w, e)));
                    vec3 mx5 = max(sCenter, max(max(n, s), max(w, e)));
                    c = clamp(cubic, mn5, mx5);
                } else {
                    c = texture2D(uTexSampler, uv).rgb;
                    n = texture2D(uTexSampler, clamp(uv - dy, 0.0, 1.0)).rgb;
                    s = texture2D(uTexSampler, clamp(uv + dy, 0.0, 1.0)).rgb;
                    w = texture2D(uTexSampler, clamp(uv - dx, 0.0, 1.0)).rgb;
                    e = texture2D(uTexSampler, clamp(uv + dx, 0.0, 1.0)).rgb;
                }

                // 4 symmetric diagonal taps (total = 9 coherent L1-cached fetches!)
                vec3 nw = texture2D(uTexSampler, clamp(uv - dx - dy, 0.0, 1.0)).rgb;
                vec3 ne = texture2D(uTexSampler, clamp(uv + dx - dy, 0.0, 1.0)).rgb;
                vec3 sw = texture2D(uTexSampler, clamp(uv - dx + dy, 0.0, 1.0)).rgb;
                vec3 se = texture2D(uTexSampler, clamp(uv + dx + dy, 0.0, 1.0)).rgb;

                float lN  = luma(n);
                float lS  = luma(s);
                float lW  = luma(w);
                float lE  = luma(e);
                float lNW = luma(nw);
                float lNE = luma(ne);
                float lSW = luma(sw);
                float lSE = luma(se);

                // =========================================================================
                // Mode 2: Anime4K Fast v2 (9 coherent taps — zero stutter on Mali-G52!)
                // Catmull-Rom 1080p + cel-fill noise cleanup + crisp dark-ink line restoration
                // + anti-halo luma CAS + subtle depth polish.
                // =========================================================================
                if (uMode < 2.5) {
                    // 1) Smooth H.264 mosquito noise & macroblocking on flat cel-shaded skin/sky
                    vec3 base = celBilateralClean(c, n, s, w, e, nw, ne, sw, se, mix(0.038, 0.072, k), mix(0.45, 0.85, k));
                    float lC = luma(base);

                    // 2) Fast Sobel gradient (L1 norm — no sqrt) to isolate anime ink lines
                    float gx = abs((lNE + 2.0 * lE + lSE) - (lNW + 2.0 * lW + lSW));
                    float gy = abs((lSW + 2.0 * lS + lSE) - (lNW + 2.0 * lN + lNE));
                    float grad = clamp((gx + gy) * 0.45, 0.0, 1.0);

                    float lMinAll = min(lC, min(min(min(lN, lS), min(lW, lE)), min(min(lNW, lNE), min(lSW, lSE))));
                    float lMaxAll = max(lC, max(max(max(lN, lS), max(lW, lE)), max(max(lNW, lNE), max(lSW, lSE))));
                    float lMean = (lN + lS + lW + lE + 0.5 * (lNW + lNE + lSW + lSE)) / 6.0;

                    // Dark ink mask: targets blurry gray/dark anime outlines without touching bright skin/backgrounds
                    float darkLineMask = smoothstep(0.08, 0.34, grad)
                        * smoothstep(0.015, 0.16, lMean - lC)
                        * (1.0 - smoothstep(0.20, 0.62, lC));

                    // Tighten & subtly deepen dark anime outlines purely in luminance (clean Blu-ray ink look)
                    float targetDarkL = mix(lC, lMinAll, darkLineMask * (0.48 * k));
                    targetDarkL *= (1.0 - darkLineMask * (0.14 * k));
                    vec3 lined = applyLumaDelta(base, targetDarkL - lC);

                    // 3) Clean luma-only CAS with strict anti-ringing clamp
                    float lLined = luma(lined);
                    vec3 crisp = applyLumaCas(lined, lLined, lN, lS, lW, lE, k * 0.78);
                    float lCrisp = clamp(luma(crisp), lMinAll, lMaxAll);
                    crisp = applyLumaDelta(crisp, lCrisp - luma(crisp));

                    // 4) Subtle depth & color polish for compressed 720p streams
                    vec3 finalColor = subtleDepthPolish(crisp, k * 0.65);
                    gl_FragColor = vec4(finalColor, 1.0);
                    return;
                }

                // =========================================================================
                // Mode 3: FSR Upscale v2 (9 coherent taps — Catmull-Rom + Directional AA + Luma RCAS)
                // Best for detailed backgrounds, movies, and 3D CGI anime.
                // =========================================================================
                float dirH  = abs(lW  - lE);
                float dirV  = abs(lN  - lS);
                float dirD1 = abs(lNW - lSE);
                float dirD2 = abs(lNE - lSW);

                // Blend gently along the dominant edge to suppress diagonal stair-stepping
                float wH  = 1.0 / (0.045 + dirH);
                float wV  = 1.0 / (0.045 + dirV);
                float wD1 = 0.75 / (0.045 + dirD1);
                float wD2 = 0.75 / (0.045 + dirD2);
                float wSum = wH + wV + wD1 + wD2;

                vec3 edgeAligned = (
                    (w + e) * 0.5 * wH +
                    (n + s) * 0.5 * wV +
                    (nw + se) * 0.5 * wD1 +
                    (ne + sw) * 0.5 * wD2
                ) / wSum;

                float aniso = clamp(abs(dirH - dirV) / (dirH + dirV + 0.002), 0.0, 1.0);
                float diagAniso = clamp(abs(dirD1 - dirD2) / (dirD1 + dirD2 + 0.002), 0.0, 1.0);
                float edgeStrength = max(aniso, diagAniso);
                vec3 easu = mix(c, edgeAligned, edgeStrength * (0.22 * k));

                // Light flat-area cleanup + strict anti-ringing Luma RCAS + subtle depth polish
                vec3 cleaned = celBilateralClean(easu, n, s, w, e, nw, ne, sw, se, mix(0.025, 0.048, k), mix(0.25, 0.52, k));
                vec3 rcas = applyLumaCas(cleaned, luma(cleaned), lN, lS, lW, lE, k * 0.85);
                vec3 finalFsr = subtleDepthPolish(rcas, k * 0.55);

                gl_FragColor = vec4(finalFsr, 1.0);
            }
        """
    }
}
