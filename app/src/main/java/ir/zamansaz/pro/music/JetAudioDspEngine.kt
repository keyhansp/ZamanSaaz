package ir.zamansaz.pro.music

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Build
import kotlin.math.abs

/**
 * Hardware-accelerated jetAudio-class Audio DSP Engine:
 * - True 20-Band Graphic Equalizer (via DynamicsProcessing on Android 9+, fallback Equalizer on Android 8)
 * - X-Bass (BassBoost)
 * - X-Wide 3D Stereo (Virtualizer)
 * - Crystalizer (High-frequency harmonic brilliance shelf via Post-EQ)
 * - AGC / Auto Gain & Limiter (Multiband Compressor + LoudnessEnhancer)
 * - 7-Room Reverb (PresetReverb)
 * - True L/R Stereo Balance (channel gain dB)
 */
class JetAudioDspEngine {
    private var sessionId: Int = 0
    private var dynamics: DynamicsProcessing? = null
    private var legacyEq: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var reverb: PresetReverb? = null
    private var loudness: LoudnessEnhancer? = null

    private var masterEnabled: Boolean = true
    private var bandGainsDb: FloatArray = FloatArray(20) { 0f }
    private var xBassStrength: Int = 0          // 0..1000
    private var xWideStrength: Int = 0          // 0..1000
    private var crystalizerPercent: Int = 0     // 0..100
    private var agcEnabled: Boolean = false
    private var loudnessMb: Int = 0             // 0..1200 mB
    private var reverbRoom: ReverbRoom = ReverbRoom.NONE
    private var stereoBalance: Float = 0f       // -1f (Left) .. 0f (Center) .. +1f (Right)

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == sessionId) return
        release()
        sessionId = audioSessionId

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true, 20,   // Pre-EQ: 20 bands!
                    true, 4,    // Multiband Compressor (AGC)
                    true, 6,    // Post-EQ: Crystalizer brilliance
                    true        // Limiter (zero clipping)
                ).build()
                dynamics = DynamicsProcessing(0, audioSessionId, cfg).apply {
                    for (b in 0 until 20) {
                        val eqBand = DynamicsProcessing.EqBand(true, JetAudioPresets.frequenciesHz[b].toFloat(), 0f)
                        setPreEqBandAllChannelsTo(b, eqBand)
                    }
                    val postFreqs = floatArrayOf(120f, 500f, 2000f, 5000f, 10000f, 15000f)
                    for (b in postFreqs.indices) {
                        setPostEqBandAllChannelsTo(b, DynamicsProcessing.EqBand(true, postFreqs[b], 0f))
                    }
                    enabled = masterEnabled
                }
            } catch (_: Exception) {
                dynamics = null
            }
        }

        if (dynamics == null) {
            try {
                legacyEq = Equalizer(0, audioSessionId).apply { enabled = masterEnabled }
            } catch (_: Exception) {
                legacyEq = null
            }
        }

        try {
            bassBoost = BassBoost(0, audioSessionId).apply { enabled = masterEnabled && xBassStrength > 0 }
        } catch (_: Exception) {
            bassBoost = null
        }

        try {
            virtualizer = Virtualizer(0, audioSessionId).apply { enabled = masterEnabled && xWideStrength > 0 }
        } catch (_: Exception) {
            virtualizer = null
        }

        try {
            reverb = PresetReverb(0, audioSessionId).apply { enabled = masterEnabled && reverbRoom != ReverbRoom.NONE }
        } catch (_: Exception) {
            reverb = null
        }

        try {
            loudness = LoudnessEnhancer(audioSessionId).apply { enabled = masterEnabled && (loudnessMb > 0 || agcEnabled) }
        } catch (_: Exception) {
            loudness = null
        }

        applyAll()
    }

    fun setMasterEnabled(enabled: Boolean) {
        masterEnabled = enabled
        applyAll()
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..19) return
        bandGainsDb[bandIndex] = gainDb.coerceIn(-12f, 12f)
        applyEqualizer()
    }

    fun setAllBandGains(gains: List<Float>) {
        for (i in 0 until minOf(20, gains.size)) {
            bandGainsDb[i] = gains[i].coerceIn(-12f, 12f)
        }
        applyEqualizer()
    }

    fun setXBass(strength: Int) {
        xBassStrength = strength.coerceIn(0, 1000)
        try {
            bassBoost?.let {
                it.enabled = masterEnabled && xBassStrength > 0
                if (it.strengthSupported) it.setStrength(xBassStrength.toShort())
            }
        } catch (_: Exception) {
        }
    }

    fun setXWide(strength: Int) {
        xWideStrength = strength.coerceIn(0, 1000)
        try {
            virtualizer?.let {
                it.enabled = masterEnabled && xWideStrength > 0
                if (it.strengthSupported) it.setStrength(xWideStrength.toShort())
            }
        } catch (_: Exception) {
        }
    }

    fun setCrystalizer(percent: Int) {
        crystalizerPercent = percent.coerceIn(0, 100)
        applyCrystalizerAndAgc()
    }

    fun setAgcEnabled(enabled: Boolean) {
        agcEnabled = enabled
        applyCrystalizerAndAgc()
    }

    fun setLoudnessBoost(milliBels: Int) {
        loudnessMb = milliBels.coerceIn(0, 1200)
        applyCrystalizerAndAgc()
    }

    fun setReverb(room: ReverbRoom) {
        reverbRoom = room
        try {
            reverb?.let {
                it.enabled = masterEnabled && room != ReverbRoom.NONE
                it.preset = room.code
            }
        } catch (_: Exception) {
        }
    }

    fun setStereoBalance(balance: Float) {
        stereoBalance = balance.coerceIn(-1f, 1f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dynamics?.let { dp ->
                    val leftDb = if (stereoBalance > 0f) -24f * stereoBalance else 0f
                    val rightDb = if (stereoBalance < 0f) -24f * abs(stereoBalance) else 0f
                    dp.setInputGainbyChannelIndex(0, if (masterEnabled) leftDb else 0f)
                    dp.setInputGainbyChannelIndex(1, if (masterEnabled) rightDb else 0f)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun applyAll() {
        applyEqualizer()
        setXBass(xBassStrength)
        setXWide(xWideStrength)
        setReverb(reverbRoom)
        applyCrystalizerAndAgc()
        setStereoBalance(stereoBalance)
    }

    private fun applyEqualizer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dynamics?.let { dp ->
                    dp.enabled = masterEnabled
                    for (b in 0 until 20) {
                        val gain = if (masterEnabled) bandGainsDb[b] else 0f
                        dp.setPreEqBandAllChannelsTo(
                            b,
                            DynamicsProcessing.EqBand(true, JetAudioPresets.frequenciesHz[b].toFloat(), gain)
                        )
                    }
                    return
                }
            } catch (_: Exception) {
            }
        }
        try {
            legacyEq?.let { eq ->
                eq.enabled = masterEnabled
                val count = eq.numberOfBands.toInt().coerceAtLeast(1)
                val range = eq.bandLevelRange
                val minMb = range[0].toInt()
                val maxMb = range[1].toInt()
                for (b in 0 until count) {
                    val mappedIdx = (b * 19) / (count - 1).coerceAtLeast(1)
                    val targetMb = (bandGainsDb[mappedIdx] * 100f).toInt().coerceIn(minMb, maxMb)
                    eq.setBandLevel(b.toShort(), targetMb.toShort())
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun applyCrystalizerAndAgc() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dynamics?.let { dp ->
                    val ratio = crystalizerPercent / 100f
                    val postFreqs = floatArrayOf(120f, 500f, 2000f, 5000f, 10000f, 15000f)
                    val postBoosts = floatArrayOf(1.2f * ratio, 0f, 1.0f * ratio, 2.8f * ratio, 4.5f * ratio, 5.5f * ratio)
                    for (i in postFreqs.indices) {
                        dp.setPostEqBandAllChannelsTo(
                            i,
                            DynamicsProcessing.EqBand(true, postFreqs[i], if (masterEnabled) postBoosts[i] else 0f)
                        )
                    }
                    val limiter = DynamicsProcessing.Limiter(
                        true,
                        masterEnabled,
                        0,
                        1f,
                        60f,
                        if (agcEnabled) 6f else 2f,
                        -1.0f,
                        if (agcEnabled) 3.0f else 0f
                    )
                    dp.setLimiterAllChannelsTo(limiter)
                }
            } catch (_: Exception) {
            }
        }

        try {
            loudness?.let { le ->
                val target = loudnessMb + if (agcEnabled) 300 else 0
                le.enabled = masterEnabled && target > 0
                le.setTargetGain(target.coerceAtMost(1500))
            }
        } catch (_: Exception) {
        }
    }

    fun release() {
        try { dynamics?.release() } catch (_: Exception) {}
        try { legacyEq?.release() } catch (_: Exception) {}
        try { bassBoost?.release() } catch (_: Exception) {}
        try { virtualizer?.release() } catch (_: Exception) {}
        try { reverb?.release() } catch (_: Exception) {}
        try { loudness?.release() } catch (_: Exception) {}
        dynamics = null
        legacyEq = null
        bassBoost = null
        virtualizer = null
        reverb = null
        loudness = null
        sessionId = 0
    }
}
