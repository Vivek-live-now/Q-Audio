package com.qaudio.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.qaudio.nativebridge.NativeAudioEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Snapshot of true real-time PCM scopes computed from consecutive stereo samples
 * currently streaming through the speaker. Zero disk seeking, zero stride lag!
 */
class LiveScopeSnapshot(
    val sampleRate: Int,
    val waveRaw: FloatArray,            // 256 consecutive samples (peak-active channel)
    val waveChannel: String,            // "L" / "R"
    val vectorL: FloatArray,            // 640 consecutive L samples for true Lissajous curve
    val vectorR: FloatArray,            // 640 consecutive R samples
    val rtaDb: FloatArray,              // 1025 real FFT magnitude bins in dBFS (0 .. Nyquist)
    val nebulaRows: Int,                // 48 log-freq rows
    val nebulaCols: Int,                // 81 pan columns (center = 40)
    val nebulaGrid: FloatArray,         // Normalized [0..1] persistence-smoothed Gaussian density
    val correlation: Float,
    val midSideDb: Float,
    val balanceDb: Float,
    val livePeakDb: Float,
    val frameCounter: Long
)

/**
 * Real-time FFmpeg -> AudioTrack stereo float player with a lock-free PCM ring buffer
 * driving genuine 15/30/60/90/120 FPS Vectorscope, Nebula, Rainbow RTA & Wave Scope.
 */
class LiveAudioEngine(private val scope: CoroutineScope) {
    private val ringSize = 16384
    private val ringMask = ringSize - 1
    private val ringL = FloatArray(ringSize)
    private val ringR = FloatArray(ringSize)
    @Volatile private var writePos = 0L

    private var pfd: ParcelFileDescriptor? = null
    private var sampleRate = 48000
    private var channels = 2
    private var durationMs = 0L
    @Volatile private var baseOffsetFrames = 0L
    @Volatile private var playedFramesOffset = 0L
    @Volatile private var seekTargetMs = -1L
    @Volatile private var active = false
    @Volatile private var paused = false
    @Volatile private var ready = false

    private var streamJob: Job? = null
    private var renderJob: Job? = null
    private var frameSeq = 0L

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _liveSnapshot = MutableStateFlow<LiveScopeSnapshot?>(null)
    val liveSnapshot: StateFlow<LiveScopeSnapshot?> = _liveSnapshot.asStateFlow()

    // Reusable 2048-pt FFT buffers (zero per-frame GC allocation -> silky 60/120 FPS!)
    private val fftSize = 2048
    private val halfBins = fftSize / 2
    private val hann = FloatArray(fftSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)
    private val rtaSmoothed = FloatArray(halfBins + 1) { -120f }

    // Reusable MiRA Nebula persistence buffer (48 log rows x 81 pan columns)
    private val nebRows = 48
    private val nebCols = 81
    private val nebPersist = FloatArray(nebRows * nebCols)
    private val nebRowPL = DoubleArray(nebRows)
    private val nebRowPR = DoubleArray(nebRows)
    private var nebBinToRow = IntArray(halfBins + 1)
    private var nebCachedSr = 0

    // Reusable wave & vectorscope output slices
    private val waveLen = 256
    private val vecLen = 640

    private val lock = Any()

    @Volatile var targetFps: Int = 60

    fun load(context: Context, uri: Uri): Boolean {
        release()
        return try {
            val descriptor = context.applicationContext.contentResolver.openFileDescriptor(uri, "r") ?: return false
            val info = descriptor.use { d -> NativeAudioEngine.liveOpenFd(d.fd) }
            if (info.size < 3 || info[0] <= 0L) {
                return false
            }
            sampleRate = info[0].toInt().coerceIn(8000, 192000)
            channels = info[1].toInt().coerceIn(1, 8)
            durationMs = info[2].coerceAtLeast(0L)
            rebuildNebulaMap(sampleRate)
            resetBuffers()
            ready = true
            true
        } catch (_: Throwable) {
            release()
            false
        }
    }

    fun isReady(): Boolean = ready

    private fun resetBuffers() {
        writePos = 0L
        baseOffsetFrames = 0L
        playedFramesOffset = 0L
        ringL.fill(0f)
        ringR.fill(0f)
        rtaSmoothed.fill(-120f)
        nebPersist.fill(0f)
        _progress.value = 0f
    }

    private fun rebuildNebulaMap(sr: Int) {
        if (sr == nebCachedSr) return
        nebCachedSr = sr
        val nyquist = sr * 0.5
        val fMin = 20.0
        val logRatio = ln((nyquist.coerceAtLeast(fMin * 2.0)) / fMin)
        nebBinToRow = IntArray(halfBins + 1) { k ->
            if (k == 0) 0
            else {
                val freq = (k.toDouble() / halfBins) * nyquist
                if (freq < fMin) 0
                else ((ln(freq / fMin) / logRatio) * (nebRows - 1)).toInt().coerceIn(0, nebRows - 1)
            }
        }
    }

    fun play() {
        if (!ready) return
        if (active && paused) {
            paused = false
            _isPlaying.value = true
            startRenderLoop()
            return
        }
        if (active) return
        active = true
        paused = false
        _isPlaying.value = true
        startStreamLoop()
        startRenderLoop()
    }

    fun pause() {
        if (!active) return
        paused = true
        _isPlaying.value = false
        renderJob?.cancel()
        renderJob = null
    }

    fun stop() {
        active = false
        paused = false
        _isPlaying.value = false
        renderJob?.cancel()
        renderJob = null
        streamJob?.cancel()
        streamJob = null
        if (ready) {
            synchronized(lock) {
                NativeAudioEngine.liveSeekMs(0L)
            }
        }
        resetBuffers()
        _liveSnapshot.value = null
    }

    fun seekFraction(fraction: Float) {
        if (!ready || durationMs <= 0L) return
        val clamped = fraction.coerceIn(0f, 1f)
        val targetMs = (durationMs * clamped).toLong().coerceIn(0L, durationMs)
        _progress.value = clamped
        seekTargetMs = targetMs
    }

    fun togglePlayPause(): Boolean {
        return if (_isPlaying.value) {
            pause()
            false
        } else {
            play()
            true
        }
    }

    private fun startStreamLoop() {
        streamJob?.cancel()
        streamJob = scope.launch(Dispatchers.IO) {
            val minBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_FLOAT
            ).coerceAtLeast(8192)
            val chunkFrames = 1024
            val pcm = FloatArray(chunkFrames * 2)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBytes * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            try {
                track.play()
                while (isActive && active) {
                    val reqSeek = seekTargetMs
                    if (reqSeek >= 0L) {
                        seekTargetMs = -1L
                        synchronized(lock) {
                            NativeAudioEngine.liveSeekMs(reqSeek)
                        }
                        runCatching {
                            track.pause()
                            track.flush()
                            track.play()
                        }
                        baseOffsetFrames = (reqSeek * sampleRate) / 1000L
                        playedFramesOffset = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        ringL.fill(0f)
                        ringR.fill(0f)
                        writePos = 0L
                        if (durationMs > 0L) {
                            _progress.value = (reqSeek.toFloat() / durationMs).coerceIn(0f, 1f)
                        }
                    }

                    if (paused) {
                        runCatching { track.pause() }
                        delay(20L)
                        continue
                    } else if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching { track.play() }
                    }

                    val framesRead = synchronized(lock) {
                        NativeAudioEngine.liveReadPcm(pcm, chunkFrames)
                    }
                    if (framesRead <= 0) {
                        // Track finished
                        active = false
                        paused = false
                        _isPlaying.value = false
                        _progress.value = 0f
                        synchronized(lock) { NativeAudioEngine.liveSeekMs(0L) }
                        resetBuffers()
                        _liveSnapshot.value = null
                        break
                    }

                    // Safety clamp for float speaker headroom
                    for (i in 0 until framesRead * 2) {
                        val s = pcm[i]
                        if (s > 1f) pcm[i] = 1f else if (s < -1f) pcm[i] = -1f
                    }
                    track.write(pcm, 0, framesRead * 2, AudioTrack.WRITE_BLOCKING)

                    var wp = writePos
                    for (i in 0 until framesRead) {
                        val idx = (wp and ringMask.toLong()).toInt()
                        ringL[idx] = pcm[i * 2]
                        ringR[idx] = pcm[i * 2 + 1]
                        wp++
                    }
                    writePos = wp

                    if (durationMs > 0L) {
                        val head = (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - playedFramesOffset
                        val curFrames = (baseOffsetFrames + head.coerceAtLeast(0L)).coerceAtLeast(0L)
                        val curMs = (curFrames * 1000L) / sampleRate
                        _progress.value = (curMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    }
                }
            } catch (_: Throwable) {
                active = false
                _isPlaying.value = false
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    private fun startRenderLoop() {
        renderJob?.cancel()
        renderJob = scope.launch(Dispatchers.Default) {
            while (isActive && active && !paused) {
                val wp = writePos
                if (wp >= fftSize) {
                    _liveSnapshot.value = computeSnapshot(wp)
                }
                val fps = targetFps.coerceIn(15, 120)
                delay((1000L / fps).coerceAtLeast(8L))
            }
        }
    }

    private fun computeSnapshot(endPos: Long): LiveScopeSnapshot {
        // 1) Packed complex FFT(L + i*R) on the latest 2048 consecutive stereo samples
        val startFft = endPos - fftSize
        var sumLL = 0.0
        var sumRR = 0.0
        var sumLR = 0.0
        var sumMid = 0.0
        var sumSide = 0.0
        var peakL = 0f
        var peakR = 0f
        val invSqrt2 = 0.7071067811865475

        for (i in 0 until fftSize) {
            val idx = ((startFft + i) and ringMask.toLong()).toInt()
            val l = ringL[idx]
            val r = ringR[idx]
            val w = hann[i]
            re[i] = l * w
            im[i] = r * w

            if (i >= fftSize - vecLen) {
                val dl = l.toDouble()
                val dr = r.toDouble()
                sumLL += dl * dl
                sumRR += dr * dr
                sumLR += dl * dr
                val m = (dl + dr) * invSqrt2
                val s = (dl - dr) * invSqrt2
                sumMid += m * m
                sumSide += s * s
                val al = abs(l)
                val ar = abs(r)
                if (al > peakL) peakL = al
                if (ar > peakR) peakR = ar
            }
        }

        fftInPlace(re, im)

        // 2) Unpack L & R spectra via Hermitian symmetry -> feeds BOTH Rainbow RTA & MiRA Nebula!
        val invScale = 4.0 / fftSize.toDouble() // compensates Hann coherent gain (0.5) & half-spectrum
        nebRowPL.fill(0.0)
        nebRowPR.fill(0.0)
        val rtaOut = FloatArray(halfBins + 1)

        // Smooth decay rate scaled gently by target FPS so decay feels velvety & blazing at 15..120 FPS
        val fpsScale = (60f / targetFps.coerceIn(15, 120)).coerceIn(0.45f, 3.0f)
        val nebDecay = 0.90.pow(fpsScale.toDouble()).toFloat()
        for (i in nebPersist.indices) {
            nebPersist[i] *= nebDecay
        }

        for (k in 0..halfBins) {
            val kc = if (k == 0) 0 else fftSize - k
            val zr = re[k]
            val zi = im[k]
            val zcr = re[kc]
            val zci = -im[kc] // conj

            val xlr = 0.5 * (zr + zcr) * invScale
            val xli = 0.5 * (zi + zci) * invScale
            val xrr = 0.5 * (zi - zci) * invScale
            val xri = -0.5 * (zr - zcr) * invScale

            val pL = xlr * xlr + xli * xli
            val pR = xrr * xrr + xri * xri
            val avgPow = 0.5 * (pL + pR)
            val db = if (avgPow > 1e-12) (10.0 * log10(avgPow)).toFloat().coerceIn(-120f, 0f) else -120f

            // Fast attack, smooth release for velvety Rainbow RTA motion
            val prev = rtaSmoothed[k]
            val next = if (db >= prev) prev + (db - prev) * 0.72f else prev + (db - prev) * (0.24f * fpsScale).coerceAtMost(0.85f)
            rtaSmoothed[k] = next
            rtaOut[k] = next

            if (k >= 1) {
                val row = nebBinToRow[k]
                nebRowPL[row] += pL
                nebRowPR[row] += pR
            }
        }

        // 3) Build electric MiRA Nebula with +4.0 dB/oct pink tilt & additive harmonic glow
        val fMinTilt = 20.0
        val fMaxTilt = (sampleRate * 0.5).coerceAtLeast(40.0)
        val octSpan = log2(fMaxTilt / fMinTilt)
        var maxTilted = 0.0
        val rowTilted = DoubleArray(nebRows)
        for (r in 0 until nebRows) {
            val tot = nebRowPL[r] + nebRowPR[r]
            if (tot <= 1e-13) continue
            val oct = (r.toDouble() / (nebRows - 1)) * octSpan
            val tVal = tot * 10.0.pow((4.0 * oct) / 10.0)
            rowTilted[r] = tVal
            if (tVal > maxTilted) maxTilted = tVal
        }
        if (maxTilted > 1e-12) {
            val floorDb = -42.0
            val denomC = (nebCols - 1).toFloat()
            val blendGain = (0.58f * fpsScale).coerceIn(0.28f, 0.90f)
            for (r in 0 until nebRows) {
                val tVal = rowTilted[r]
                val tot = nebRowPL[r] + nebRowPR[r]
                if (tVal <= 1e-13 || tot <= 1e-13) continue
                val relDb = 10.0 * log10(tVal / maxTilted)
                val rawEnergy = ((relDb - floorDb) / (-floorDb)).toFloat().coerceIn(0f, 1f)
                if (rawEnergy <= 0.05f) continue
                // Boost mid/high presence so the entire crimson->violet column blazes like MiRA!
                val energy = (rawEnergy.toDouble().pow(0.68).toFloat()).coerceIn(0f, 1f)
                val pan = ((nebRowPR[r] - nebRowPL[r]) / tot).toFloat().coerceIn(-1f, 1f)
                val panNorm = (pan + 1f) * 0.5f
                val sigma = 0.028f + energy * 0.055f
                val invTwoSigSq = 1f / (2f * sigma * sigma)
                val rowBase = r * nebCols
                for (c in 0 until nebCols) {
                    val d = (c.toFloat() / denomC) - panNorm
                    val g = exp((-d * d * invTwoSigSq).toDouble()).toFloat()
                    val v = energy * g
                    // Additive bloom capped at 1.0 builds rich luminous cores without crushing quiet air
                    val cur = nebPersist[rowBase + c]
                    val next = maxOf(cur, (cur + v * blendGain).coerceAtMost(1.0f))
                    if (v > 0.01f) nebPersist[rowBase + c] = next
                }
            }
        }

        // Smooth interpolation of empty low-freq nebula rows (zero black horizontal stripes!)
        val nebOut = nebPersist.copyOf()
        var prevHit = -1
        for (r in 0 until nebRows) {
            var rowMax = 0f
            val base = r * nebCols
            for (c in 0 until nebCols) if (nebOut[base + c] > rowMax) rowMax = nebOut[base + c]
            if (rowMax > 0.02f) {
                if (prevHit >= 0 && r - prevHit > 1) {
                    for (m in (prevHit + 1) until r) {
                        val t = (m - prevHit).toFloat() / (r - prevHit).toFloat()
                        val mBase = m * nebCols
                        val pBase = prevHit * nebCols
                        for (c in 0 until nebCols) {
                            nebOut[mBase + c] = nebOut[pBase + c] * (1f - t) + nebOut[base + c] * t
                        }
                    }
                }
                prevHit = r
            }
        }

        // 4) Extract exact consecutive Vectorscope (L, R) & Wave Scope PCM window
        val vecL = FloatArray(vecLen)
        val vecR = FloatArray(vecLen)
        val startVec = endPos - vecLen
        for (i in 0 until vecLen) {
            val idx = ((startVec + i) and ringMask.toLong()).toInt()
            vecL[i] = ringL[idx]
            vecR[i] = ringR[idx]
        }
        val useR = peakR > peakL
        val waveRaw = FloatArray(waveLen)
        val startWave = endPos - waveLen
        for (i in 0 until waveLen) {
            val idx = ((startWave + i) and ringMask.toLong()).toInt()
            waveRaw[i] = if (useR) ringR[idx] else ringL[idx]
        }

        val denomCorr = sqrt(sumLL * sumRR)
        val corr = if (denomCorr > 1e-10) (sumLR / denomCorr).toFloat().coerceIn(-1f, 1f) else 1f
        val msDb = if (sumSide > 1e-10 && sumMid > 1e-10) (10.0 * log10(sumMid / sumSide)).toFloat() else 0f
        val balDb = if (sumLL > 1e-10 && sumRR > 1e-10) (10.0 * log10(sumRR / sumLL)).toFloat() else 0f
        val maxPk = maxOf(peakL, peakR)
        val livePeakDb = if (maxPk > 1e-6f) 20f * log10(maxPk) else -120f

        return LiveScopeSnapshot(
            sampleRate = sampleRate,
            waveRaw = waveRaw,
            waveChannel = if (useR) "R" else "L",
            vectorL = vecL,
            vectorR = vecR,
            rtaDb = rtaOut,
            nebulaRows = nebRows,
            nebulaCols = nebCols,
            nebulaGrid = nebOut,
            correlation = corr,
            midSideDb = msDb,
            balanceDb = balDb,
            livePeakDb = livePeakDb,
            frameCounter = ++frameSeq
        )
    }

    private fun fftInPlace(real: FloatArray, imag: FloatArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wlenR = cos(ang).toFloat()
            val wlenI = sin(ang).toFloat()
            val half = len shr 1
            var i = 0
            while (i < n) {
                var wR = 1f
                var wI = 0f
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wR - imag[i + k + half] * wI
                    val vI = real[i + k + half] * wI + imag[i + k + half] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWR = wR * wlenR - wI * wlenI
                    wI = wR * wlenI + wI * wlenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }

    fun release() {
        stop()
        synchronized(lock) {
            if (ready) {
                NativeAudioEngine.liveClose()
            }
        }
        runCatching { pfd?.close() }
        pfd = null
        ready = false
        durationMs = 0L
    }
}
