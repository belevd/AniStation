package com.anistation.tv.player

import android.media.audiofx.LoudnessEnhancer

/**
 * Abstraction around [LoudnessEnhancer] so playback audio boost can be safely unit-tested
 * and guarded against devices where AudioEffect creation fails or is unsupported.
 */
interface AudioEnhancerHandle {
    fun setTargetGain(gainMillibels: Int)
    fun setEnabled(enabled: Boolean)
    fun release()
}

private class PlatformLoudnessEnhancerHandle(audioSessionId: Int) : AudioEnhancerHandle {
    private val enhancer = LoudnessEnhancer(audioSessionId)

    override fun setTargetGain(gainMillibels: Int) {
        enhancer.setTargetGain(gainMillibels)
    }

    override fun setEnabled(enabled: Boolean) {
        enhancer.enabled = enabled
    }

    override fun release() {
        enhancer.release()
    }
}

/**
 * Manages the lifecycle of [LoudnessEnhancer] bound to Media3 ExoPlayer's `audioSessionId`.
 * Never throws on unsupported devices or invalid audio sessions.
 */
class AudioBoostController(
    private val enhancerFactory: (audioSessionId: Int) -> AudioEnhancerHandle = { sessionId ->
        PlatformLoudnessEnhancerHandle(sessionId)
    },
) {
    private var activeSessionId: Int = 0
    private var activeEnhancer: AudioEnhancerHandle? = null

    val isEffectActive: Boolean
        get() = activeEnhancer != null

    /**
     * Applies [preset] to [audioSessionId]. Returns `true` if applied cleanly (or boost is OFF /
     * session is not yet assigned), and `false` if the platform threw while enabling the effect.
     */
    fun apply(audioSessionId: Int, preset: AudioBoostPreset): Boolean {
        if (preset == AudioBoostPreset.OFF) {
            release()
            return true
        }
        if (audioSessionId <= 0) {
            release()
            return true
        }

        if (activeEnhancer != null && activeSessionId == audioSessionId) {
            val updated = runCatching {
                activeEnhancer?.setTargetGain(preset.targetGainMillibels)
                activeEnhancer?.setEnabled(true)
            }
            if (updated.isSuccess) {
                return true
            }
            release()
        } else {
            release()
        }

        var created: AudioEnhancerHandle? = null
        return try {
            created = enhancerFactory(audioSessionId)
            created.setTargetGain(preset.targetGainMillibels)
            created.setEnabled(true)
            activeEnhancer = created
            activeSessionId = audioSessionId
            true
        } catch (_: Throwable) {
            runCatching { created?.release() }
            activeEnhancer = null
            activeSessionId = 0
            false
        }
    }

    fun release() {
        val current = activeEnhancer
        activeEnhancer = null
        activeSessionId = 0
        if (current != null) {
            runCatching { current.setEnabled(false) }
            runCatching { current.release() }
        }
    }
}
