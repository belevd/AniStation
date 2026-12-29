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
 * Media3 [GlEffect] running a single ultra-lightweight native-resolution image enhancement shader.
 *
 * Reads [configRef] atomically on every rendered frame so intensity, quality-gate threshold,
 * and A/B "Original vs Enhanced" comparison update instantaneously without reloading the stream.
 *
 * Performance note (Yandex TV Station / Mali-G52):
 * Always renders at native source resolution using only 5 L1-cache-coherent texture fetches
 * (center + 4 cardinals) with zero trig and zero per-frame Java allocations.
 */
@UnstableApi
class AnimeUpscalerGlEffect(
    private val configRef: AtomicReference<VideoEnhanceConfig>,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        AnimeUpscalerGlShaderProgram(configRef, useHdr)

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        // Keep the program attached when enabled so live intensity, threshold, and A/B compare
        // changes apply immediately without reloading the stream.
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
    private val texelSizeUniform = FloatArray(2)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        this.inputWidth = inputWidth.coerceAtLeast(1)
        this.inputHeight = inputHeight.coerceAtLeast(1)
        texelSizeUniform[0] = 1.0f / this.inputWidth.toFloat()
        texelSizeUniform[1] = 1.0f / this.inputHeight.toFloat()
        // Always stay at native resolution — TV hardware PQ scaler handles final 4K display scaling.
        return Size(this.inputWidth, this.inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val config = configRef.get()
        val effectiveMode = config.effectiveShaderModeIdFor(inputWidth, inputHeight)
        val intensity = config.normalizedIntensity

        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex = */ 0)
            glProgram.setFloatsUniform("uTexelSize", texelSizeUniform)
            glProgram.setFloatUniform("uEnabled", if (effectiveMode > 0) 1.0f else 0.0f)
            glProgram.setFloatUniform("uIntensity", intensity)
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
        // GLSL ES 1.00 — 5 coherent L1-cached texture fetches at native resolution.
        // Combines edge-preserving flat-area noise cleanup + Luma-only AMD CAS + subtle clarity polish.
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
            uniform float uEnabled;
            uniform float uIntensity;

            varying vec2 vTexSamplingCoord;

            float luma(vec3 c) {
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            vec3 applyLumaDelta(vec3 c, float delta) {
                return clamp(c + vec3(delta), 0.0, 1.0);
            }

            void main() {
                vec2 uv = vTexSamplingCoord;
                vec3 c = texture2D(uTexSampler, uv).rgb;

                // Passthrough when disabled, auto-skipped (1080p/4K), or in A/B original comparison
                if (uEnabled < 0.5) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                }

                float k = clamp(uIntensity, 0.1, 1.0);
                vec2 dx = vec2(uTexelSize.x, 0.0);
                vec2 dy = vec2(0.0, uTexelSize.y);

                vec3 n = texture2D(uTexSampler, clamp(uv - dy, 0.0, 1.0)).rgb;
                vec3 s = texture2D(uTexSampler, clamp(uv + dy, 0.0, 1.0)).rgb;
                vec3 w = texture2D(uTexSampler, clamp(uv - dx, 0.0, 1.0)).rgb;
                vec3 e = texture2D(uTexSampler, clamp(uv + dx, 0.0, 1.0)).rgb;

                // 1) Lightweight 5-tap flat-area noise/banding smoothing (never blurs edges)
                float invT = 1.0 / mix(0.028, 0.052, k);
                float wn = clamp(1.0 - dot(abs(n - c), vec3(0.45)) * invT, 0.0, 1.0);
                float ws = clamp(1.0 - dot(abs(s - c), vec3(0.45)) * invT, 0.0, 1.0);
                float ww = clamp(1.0 - dot(abs(w - c), vec3(0.45)) * invT, 0.0, 1.0);
                float we = clamp(1.0 - dot(abs(e - c), vec3(0.45)) * invT, 0.0, 1.0);
                float wSum = 2.0 + wn + ws + ww + we;
                vec3 smoothFill = (c * 2.0 + n * wn + s * ws + w * ww + e * we) / wSum;
                float flatness = smoothstep(3.2, 5.2, wSum);
                vec3 cleaned = mix(c, smoothFill, flatness * mix(0.30, 0.65, k));

                // 2) Luma-only AMD FidelityFX CAS with tight anti-ringing clamp (clean, zero color fringes)
                float lC = luma(cleaned);
                float lN = luma(n);
                float lS = luma(s);
                float lW = luma(w);
                float lE = luma(e);

                float mnL = min(lC, min(min(lN, lS), min(lW, lE)));
                float mxL = max(lC, max(max(lN, lS), max(lW, lE)));
                float amp = sqrt(clamp(min(mnL, 1.0 - mxL) / max(mxL, 0.0001), 0.0, 1.0));
                float peak = -1.0 / mix(9.5, 4.8, k);
                float cw = amp * peak;
                float casL = ((lN + lS + lW + lE) * cw + lC) / (1.0 + 4.0 * cw);
                casL = clamp(casL, mnL * 0.99, min(1.0, mxL * 1.01));
                vec3 sharpened = applyLumaDelta(cleaned, casL - lC);

                // 3) Subtle midtone clarity polish for compressed low-res streams
                float l2 = luma(sharpened);
                float sCurve = l2 * l2 * (3.0 - 2.0 * l2);
                vec3 polished = applyLumaDelta(sharpened, (sCurve - l2) * (0.10 * k));

                gl_FragColor = vec4(polished, 1.0);
            }
        """
    }
}
