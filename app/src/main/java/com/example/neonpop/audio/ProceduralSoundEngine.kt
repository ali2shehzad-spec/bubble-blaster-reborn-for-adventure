package com.example.neonpop.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Procedural Synthesizer Audio Engine for Android.
 * Generates crisp arcade sound effects and an 8-bar melodic synthwave soundtrack
 * entirely in real-time using AudioTrack PCM synthesis.
 *
 * Designed for reliability and continuous playback across Home & Gameplay:
 * 1. Background music uses ONE synchronized streaming AudioTrack with low memory footprint.
 * 2. Sound effects are rate-limited to protect AudioFlinger track limits.
 * 3. Graceful fallback on headless/JVM test environments without killing future audio retries.
 */
class ProceduralSoundEngine {

    @Volatile
    var sfxEnabled: Boolean = true

    @Volatile
    var musicEnabled: Boolean = true
        set(value) {
            field = value
            if (value) {
                startDynamicMusic()
            } else {
                stopDynamicMusic()
            }
        }

    @Volatile
    var masterVolume: Float = 0.8f
        set(value) {
            field = value
            if (musicEnabled && value > 0.02f) {
                if (musicJob?.isActive == true) {
                    updateMusicVolume()
                } else {
                    startDynamicMusic()
                }
            } else if (value <= 0.02f) {
                stopDynamicMusic()
            }
        }

    private val sampleRate = 22050
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val musicLock = Any()
    private var musicJob: Job? = null
    @Volatile
    private var musicAudioTrack: AudioTrack? = null
    @Volatile
    private var isFeverActive = false

    @Volatile
    private var isAdAudioPaused = false

    @Volatile
    private var isOfflineAudioPaused = false

    // Concurrent SFX track limit (max 2 concurrent tracks to protect AudioFlinger)
    private val maxConcurrentSfxTracks = 2
    private val activeSfxCount = AtomicInteger(0)

    // Musical pentatonic scale frequencies for combos
    private val pentatonic = floatArrayOf(
        261.63f, // C4
        293.66f, // D4
        329.63f, // E4
        392.00f, // G4
        440.00f, // A4
        523.25f, // C5
        587.33f, // D5
        659.25f, // E5
        783.99f, // G5
        880.00f, // A5
        1046.50f // C6
    )

    // ==========================================
    // SOUND EFFECTS ENGINE
    // ==========================================

    private fun playSfxPcm(samples: ShortArray, volumeMult: Float = 1.0f) {
        if (!sfxEnabled) return
        val finalVol = (masterVolume * volumeMult).coerceIn(0f, 1f)
        if (finalVol <= 0.01f) return
        if (activeSfxCount.get() >= maxConcurrentSfxTracks) return

        scope.launch {
            if (activeSfxCount.incrementAndGet() > maxConcurrentSfxTracks) {
                activeSfxCount.decrementAndGet()
                return@launch
            }
            var track: AudioTrack? = null
            try {
                val adjustedSamples = ShortArray(samples.size)
                for (i in samples.indices) {
                    adjustedSamples[i] = (samples[i] * finalVol).toInt().coerceIn(-32767, 32767).toShort()
                }

                val minBuffer = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuffer <= 0) {
                    return@launch
                }
                val bufferSize = maxOf(adjustedSamples.size * 2, minBuffer)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.write(adjustedSamples, 0, adjustedSamples.size)
                    track.play()
                    val durationMs = (adjustedSamples.size * 1000L) / sampleRate + 25L
                    delay(durationMs)
                }
            } catch (_: Throwable) {
                // Ignore cleanly on headless/audio-disabled environments
            } finally {
                try {
                    track?.stop()
                } catch (_: Throwable) {}
                try {
                    track?.release()
                } catch (_: Throwable) {}
                activeSfxCount.decrementAndGet()
            }
        }
    }

    /**
     * Bubbly pop with pitch variation based on combo count.
     */
    fun playPop(pitchStep: Int = 0) {
        val duration = 0.08f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        val pitchMultiplier = (1.0f + (pitchStep.coerceIn(0, 15) * 0.07f))
        val startFreq = 580.0f * pitchMultiplier
        val endFreq = 210.0f * pitchMultiplier

        var phase = 0.0
        var phaseHarmonic = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val freq = startFreq + (endFreq - startFreq) * t
            val envelope = (1.0f - t) * (1.0f - t)
            phase += 2.0 * PI * freq / sampleRate
            phaseHarmonic += 2.0 * PI * (freq * 1.5f) / sampleRate
            val sample = (sin(phase) * 0.8 + sin(phaseHarmonic) * 0.25) * envelope
            samples[i] = (sample * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.95f)
    }

    /**
     * Launch whoosh & pneumatic pop.
     */
    fun playLaunch() {
        val duration = 0.11f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val freq = 200.0f + 720.0f * (t * t)
            val envelope = sin(t * PI.toFloat()) * (1.0f - t * 0.2f)
            phase += 2.0 * PI * freq / sampleRate
            val sample = sin(phase) * envelope
            samples[i] = (sample * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.78f)
    }

    /**
     * Rubbery neon wall bounce ping.
     */
    fun playBounce() {
        val duration = 0.065f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val freq = 820.0f - 240.0f * t
            val envelope = exp(-t * 14.0f)
            phase += 2.0 * PI * freq / sampleRate
            val sample = (sin(phase) + 0.35 * sin(phase * 2.2)) * envelope * 0.75
            samples[i] = (sample * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.7f)
    }

    /**
     * Combo chord arpeggio based on combo count.
     */
    fun playCombo(comboCount: Int) {
        val noteIndex = (comboCount - 1).coerceIn(0, pentatonic.size - 1)
        val baseFreq = pentatonic[noteIndex]
        val duration = 0.24f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)

        var p1 = 0.0
        var p2 = 0.0
        var p3 = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val envelope = exp(-t * 5.2f) * (1.0f - t * 0.3f)
            p1 += 2.0 * PI * baseFreq / sampleRate
            p2 += 2.0 * PI * (baseFreq * 1.5) / sampleRate
            p3 += 2.0 * PI * (baseFreq * 2.0) / sampleRate
            val s = (sin(p1) * 0.55 + sin(p2) * 0.32 + sin(p3) * 0.22) * envelope
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 1.0f)
    }

    /**
     * Deep bomb explosion with sub-bass rumble.
     */
    fun playExplosion() {
        val duration = 0.35f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var phase = 0.0
        val random = java.util.Random()
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val freq = 135.0f * exp(-t * 4.5f) + 38.0f
            phase += 2.0 * PI * freq / sampleRate
            val sine = sin(phase) * 0.65
            val noise = (random.nextFloat() * 2f - 1f) * 0.45f
            val envelope = exp(-t * 5.8f)
            val s = (sine + noise) * envelope
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 1.0f)
    }

    /**
     * High tech laser/lightning zap.
     */
    fun playLaser() {
        val duration = 0.22f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val freq = 2100.0f * exp(-t * 9.0f) + 110.0f
            phase += 2.0 * PI * freq / sampleRate
            val mod = sin(phase * 0.45) * 0.3
            val envelope = (1.0f - t)
            val s = (sin(phase) + mod) * envelope * 0.85
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.9f)
    }

    /**
     * Prismatic shimmering rainbow glissando.
     */
    fun playRainbow() {
        playCombo(6)
    }

    /**
     * Crystalline freeze bell chime.
     */
    fun playFreeze() {
        val duration = 0.22f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var p1 = 0.0
        var p2 = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val envelope = exp(-t * 7.5f)
            p1 += 2.0 * PI * 1480.0 / sampleRate
            p2 += 2.0 * PI * 2220.0 / sampleRate
            val s = (sin(p1) * 0.6 + sin(p2) * 0.4) * envelope
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.82f)
    }

    /**
     * Double-clink metallic coin reward sound.
     */
    fun playCoin() {
        val duration = 0.18f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var p1 = 0.0
        var p2 = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val envelope = exp(-t * 8.5f)
            p1 += 2.0 * PI * 987.77 / sampleRate
            p2 += 2.0 * PI * 1318.51 / sampleRate
            val s = (sin(p1) * 0.55 + sin(p2) * 0.45) * envelope
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.85f)
    }

    /**
     * Star rescue celestial chime.
     */
    fun playStarChime() {
        playCombo(8)
    }

    /**
     * Quick two-tone blip when swapping bubbles.
     */
    fun playBubbleSwap() {
        playPop(4)
    }

    /**
     * Power-up charge whoosh for booster selection.
     */
    fun playBoosterSelect() {
        val duration = 0.16f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val freq = 320.0f + 680.0f * (t * t)
            val envelope = sin(t * PI.toFloat()) * 0.85f
            phase += 2.0 * PI * freq / sampleRate
            val s = (sin(phase) + 0.2 * sin(phase * 2.0)) * envelope
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.85f)
    }

    /**
     * Triumphant fanfare for Fever mode.
     */
    fun playFeverFanfare() {
        playCombo(10)
    }

    /**
     * Celebratory victory fanfare.
     */
    fun playLevelComplete() {
        scope.launch {
            val chords = listOf(
                Pair(523.25f, 659.25f), // C5 + E5
                Pair(659.25f, 783.99f), // E5 + G5
                Pair(783.99f, 1046.50f) // G5 + C6
            )
            for (chord in chords) {
                playTwoTone(chord.first, chord.second, 0.18f)
                delay(120)
            }
        }
    }

    /**
     * Melancholic descending jingle for Level Failed.
     */
    fun playGameOver() {
        scope.launch {
            val notes = listOf(440.00f, 392.00f, 349.23f, 293.66f)
            for (note in notes) {
                playTwoTone(note, note * 0.5f, 0.18f)
                delay(130)
            }
        }
    }

    /**
     * UI button tap.
     */
    fun playUiTap() {
        val duration = 0.035f
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val freq = 650.0f - 150.0f * t
            val envelope = 1.0f - t
            phase += 2.0 * PI * freq / sampleRate
            val s = sin(phase) * envelope * 0.5
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.55f)
    }

    private fun playTwoTone(f1: Float, f2: Float, duration: Float) {
        val numSamples = (duration * sampleRate).toInt()
        val samples = ShortArray(numSamples)
        var p1 = 0.0
        var p2 = 0.0
        for (i in 0 until numSamples) {
            val t = i.toFloat() / numSamples
            val envelope = exp(-t * 4.5f)
            p1 += 2.0 * PI * f1 / sampleRate
            p2 += 2.0 * PI * f2 / sampleRate
            val s = (sin(p1) * 0.55 + sin(p2) * 0.45) * envelope * 0.85
            samples[i] = (s * 32767).toInt().toShort()
        }
        playSfxPcm(samples, 0.9f)
    }

    // ==========================================
    // CONTINUOUS 8-BAR MELODIC ARCADE MUSIC ENGINE
    // Uses ONE synchronized streaming AudioTrack
    // ==========================================

    // 8 bars of warm chord triads (C, G, Am, Em, F, C, F, G)
    private val barChords = arrayOf(
        floatArrayOf(261.63f, 329.63f, 392.00f), // C major
        floatArrayOf(246.94f, 293.66f, 392.00f), // G/B
        floatArrayOf(220.00f, 261.63f, 329.63f), // A minor
        floatArrayOf(196.00f, 246.94f, 329.63f), // E minor
        floatArrayOf(174.61f, 220.00f, 261.63f), // F major
        floatArrayOf(261.63f, 329.63f, 392.00f), // C major
        floatArrayOf(220.00f, 261.63f, 349.23f), // F/A
        floatArrayOf(246.94f, 293.66f, 392.00f)  // G major
    )

    private val barBass = floatArrayOf(
        130.81f, // C3
        98.00f,  // G2
        110.00f, // A2
        82.41f,  // E2
        87.31f,  // F2
        130.81f, // C3
        87.31f,  // F2
        98.00f   // G2
    )

    // 64-step (8 bars x 8 eighth-notes) upbeat bubble-adventure melody (0f = rest)
    private val leadMelody = floatArrayOf(
        // Bar 0 (C)
        523.25f, 0f, 659.25f, 783.99f, 659.25f, 523.25f, 587.33f, 659.25f,
        // Bar 1 (G)
        587.33f, 0f, 783.99f, 659.25f, 587.33f, 493.88f, 587.33f, 0f,
        // Bar 2 (Am)
        523.25f, 659.25f, 880.00f, 0f, 783.99f, 659.25f, 523.25f, 659.25f,
        // Bar 3 (Em)
        493.88f, 0f, 659.25f, 587.33f, 493.88f, 392.00f, 493.88f, 0f,
        // Bar 4 (F)
        523.25f, 0f, 698.46f, 880.00f, 783.99f, 698.46f, 659.25f, 523.25f,
        // Bar 5 (C)
        659.25f, 0f, 783.99f, 1046.50f, 880.00f, 783.99f, 659.25f, 523.25f,
        // Bar 6 (F)
        698.46f, 0f, 880.00f, 783.99f, 698.46f, 659.25f, 587.33f, 523.25f,
        // Bar 7 (G turnaround)
        587.33f, 659.25f, 783.99f, 0f, 880.00f, 783.99f, 659.25f, 587.33f
    )

    fun setFeverMusic(active: Boolean) {
        isFeverActive = active
    }

    fun setAdAudioPaused(paused: Boolean) {
        isAdAudioPaused = paused
        if (paused) {
            stopDynamicMusic()
        } else if (musicEnabled && !isOfflineAudioPaused && masterVolume > 0.02f) {
            startDynamicMusic()
        }
    }

    fun setOfflineAudioPaused(paused: Boolean) {
        isOfflineAudioPaused = paused
        if (paused) {
            stopDynamicMusic()
        } else if (musicEnabled && !isAdAudioPaused && masterVolume > 0.02f) {
            startDynamicMusic()
        }
    }

    private fun updateMusicVolume() {
        try {
            val vol = if (musicEnabled && !isAdAudioPaused && !isOfflineAudioPaused) (masterVolume * 0.65f).coerceIn(0f, 1f) else 0f
            musicAudioTrack?.let { track ->
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.setVolume(vol)
                }
            }
        } catch (_: Throwable) {}
    }

    fun startDynamicMusic() {
        if (!musicEnabled || isAdAudioPaused || isOfflineAudioPaused || masterVolume <= 0.02f) return

        synchronized(musicLock) {
            if (musicJob?.isActive == true) {
                updateMusicVolume()
                return
            }

            musicJob = scope.launch {
                var track: AudioTrack? = null
                try {
                    val minBuffer = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    if (minBuffer <= 0) return@launch

                    val bufferBytes = maxOf(minBuffer * 2, 8192)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()

                    if (track.state != AudioTrack.STATE_INITIALIZED) {
                        try { track.release() } catch (_: Throwable) {}
                        return@launch
                    }

                    musicAudioTrack = track
                    val vol = (masterVolume * 0.65f).coerceIn(0f, 1f)
                    track.setVolume(vol)
                    track.play()

                    // Stream 50ms chunks continuously with seamless phase continuity
                    val chunkFrames = 1102
                    val chunk = ShortArray(chunkFrames)
                    val random = java.util.Random(42L)

                    var pLead = 0.0
                    var pPad1 = 0.0
                    var pPad2 = 0.0
                    var pPad3 = 0.0
                    var pBass = 0.0
                    var stepIndex = 0
                    var sampleInStep = 0

                    while (isActive && musicEnabled && masterVolume > 0.02f) {
                        val samplesPerStep = if (isFeverActive) 4700 else 5700

                        for (i in 0 until chunkFrames) {
                            if (sampleInStep >= samplesPerStep) {
                                sampleInStep = 0
                                stepIndex = (stepIndex + 1) % leadMelody.size
                            }

                            val barIndex = (stepIndex / 8).coerceIn(0, barChords.size - 1)
                            val stepInBar = stepIndex % 8
                            val tStep = sampleInStep.toFloat() / samplesPerStep

                            val chord = barChords[barIndex]
                            val bassRoot = barBass[barIndex]
                            val leadFreq = leadMelody[stepIndex]

                            // 1. Warm Arcade Chord Pad
                            pPad1 += 2.0 * PI * chord[0] / sampleRate
                            pPad2 += 2.0 * PI * chord[1] / sampleRate
                            pPad3 += 2.0 * PI * chord[2] / sampleRate
                            val padSample = (sin(pPad1) + sin(pPad2) * 0.85 + sin(pPad3) * 0.75) * 0.11

                            // 2. Cheerful Glass-Synth Lead Melody
                            val leadSample = if (leadFreq > 0f) {
                                pLead += 2.0 * PI * leadFreq / sampleRate
                                val leadEnv = exp(-tStep * 4.2f) * (1.0f - tStep * 0.15f)
                                (sin(pLead) * 0.75 + sin(pLead * 2.0) * 0.25) * leadEnv * 0.40
                            } else {
                                0.0
                            }

                            // 3. Bouncy Octave Bass Groove
                            val bassFreq = if (stepInBar % 2 == 0) bassRoot else bassRoot * 2.0f
                            pBass += 2.0 * PI * bassFreq / sampleRate
                            val bassEnv = exp(-tStep * 3.0f) * 0.85f + 0.15f
                            val bassSample = (sin(pBass) * 0.8 + sin(pBass * 2.0) * 0.2) * bassEnv * 0.30

                            // 4. Crisp Light Arcade Percussion
                            val kick = if ((stepInBar == 0 || stepInBar == 4) && tStep < 0.30f) {
                                val kFreq = 115.0f * exp(-tStep * 13.0f) + 42.0f
                                sin(2.0 * PI * kFreq * tStep) * (1.0f - tStep * 3.2f) * 0.24
                            } else 0.0

                            val hat = if ((stepInBar % 2 == 1) && tStep < 0.12f) {
                                (random.nextFloat() * 2f - 1f) * (1.0f - tStep * 8.0f) * 0.06
                            } else 0.0

                            val mixed = (padSample + leadSample + bassSample + kick + hat).coerceIn(-0.98, 0.98)
                            chunk[i] = (mixed * 32767).toInt().toShort()
                            sampleInStep++
                        }

                        val written = track.write(chunk, 0, chunk.size)
                        if (written < 0) {
                            break
                        }
                    }
                } catch (_: Throwable) {
                    // Fail safely in headless environments
                } finally {
                    synchronized(musicLock) {
                        if (musicAudioTrack === track) {
                            musicAudioTrack = null
                        }
                    }
                    try { track?.stop() } catch (_: Throwable) {}
                    try { track?.release() } catch (_: Throwable) {}
                }
            }
        }
    }

    fun stopDynamicMusic() {
        synchronized(musicLock) {
            musicJob?.cancel()
            musicJob = null
            val track = musicAudioTrack
            musicAudioTrack = null
            try {
                track?.pause()
                track?.flush()
                track?.stop()
            } catch (_: Throwable) {}
            try {
                track?.release()
            } catch (_: Throwable) {}
        }
    }

    fun release() {
        stopDynamicMusic()
    }
}
